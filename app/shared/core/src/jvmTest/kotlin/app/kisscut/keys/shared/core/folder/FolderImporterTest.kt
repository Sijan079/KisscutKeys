package app.kisscut.keys.shared.core.folder

import app.kisscut.keys.shared.core.ByteSource
import app.kisscut.keys.shared.core.CollectionRepository
import app.kisscut.keys.shared.core.FakeStillConverter
import app.kisscut.keys.shared.core.FakeThumbnailer
import app.kisscut.keys.shared.core.ImportLimits
import app.kisscut.keys.shared.core.ImportResult
import app.kisscut.keys.shared.core.RecordingFileStore
import app.kisscut.keys.shared.core.StickerImporter
import app.kisscut.keys.shared.core.StickerRepository
import app.kisscut.keys.shared.core.TestClock
import app.kisscut.keys.shared.core.TestImages
import app.kisscut.keys.shared.core.inMemoryStickerDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FolderImporterTest {
    private val db = inMemoryStickerDatabase()
    private val files = RecordingFileStore()
    private val stickers = StickerRepository(db, files, TestClock())
    private val collections = CollectionRepository(db, files, TestClock())
    private val importer = StickerImporter(stickers, files, FakeThumbnailer(), FakeStillConverter())
    private val folder = FolderImporter(stickers, collections, importer)

    @AfterTest
    fun close() = db.close()

    /** In-memory folder tree. Paths use "/"; the root is "". */
    private class FakeFolder : FolderSource {
        val files = linkedMapOf<String, ByteArray>()
        val refuseDelete = mutableSetOf<String>()
        val unreadable = mutableSetOf<String>()

        fun add(path: String, bytes: ByteArray) {
            files[path] = bytes
        }

        override suspend fun list(folderId: String): List<FolderEntry> {
            val prefix = if (folderId.isEmpty()) "" else "$folderId/"
            return files.keys.filter { it.startsWith(prefix) }
                .map { it.removePrefix(prefix).substringBefore('/') to it.removePrefix(prefix).contains('/') }
                .distinct()
                .map { (name, isFolder) -> FolderEntry(prefix + name, name, isFolder) }
        }

        override suspend fun read(fileId: String, maxBytes: Int): ByteArray {
            if (fileId in unreadable) throw IOException("gone")
            return files.getValue(fileId)
        }

        override suspend fun delete(fileId: String): Boolean {
            if (fileId in refuseDelete) return false
            return files.remove(fileId) != null
        }
    }

    private fun img(n: Int) = TestImages.png(width = n, height = n)

    private suspend fun scan(f: FakeFolder) = folder.scan(f, "", "Stickers")

    @Test
    fun subfoldersBecomeNestedCollectionsUnderTheFolder() = runTest {
        val f = FakeFolder().apply {
            add("a.png", img(1))
            add("Cats/b.png", img(2))
            add("Cats/Kittens/c.png", img(3))
            add("Memes/d.webp", TestImages.webpLossless())
        }

        val scan = scan(f)
        assertEquals(
            listOf(listOf("Stickers"), listOf("Stickers", "Cats"), listOf("Stickers", "Cats", "Kittens"),
                listOf("Stickers", "Memes")),
            scan.folders.map { it.path },
        )
        assertEquals(4, scan.newCount)

        val result = folder.import(f, scan, deleteOriginals = false)

        assertEquals(FolderImportResult(added = 4, alreadySaved = 0, failed = 0, notDeleted = 0), result)
        val all = collections.observeAll().first()
        val root = all.single { it.name == "Stickers" }
        val cats = all.single { it.name == "Cats" }
        assertEquals(null, root.parentId)
        assertEquals(root.id, cats.parentId)
        assertEquals(cats.id, all.single { it.name == "Kittens" }.parentId)
        assertEquals(1, stickers.observeInCollection(cats.id).first().size)
        assertEquals(4, f.files.size)
    }

    @Test
    fun foldersDeeperThanTheCapGoIntoTheirAncestor() = runTest {
        val f = FakeFolder().apply { add("A/B/C/deep.png", img(1)) }

        val scan = scan(f)

        assertEquals(CollectionRepository.MAX_DEPTH, scan.folders.maxOf { it.depth })
        folder.import(f, scan, deleteOriginals = false)
        val b = collections.observeAll().first().single { it.name == "B" }
        assertEquals(1, stickers.observeInCollection(b.id).first().size)
    }

    @Test
    fun reusesACollectionWithTheSameNameAndParent() = runTest {
        val existing = collections.create("stickers", null)
        val f = FakeFolder().apply { add("a.png", img(1)) }

        folder.import(f, scan(f), deleteOriginals = false)

        assertEquals(listOf(existing.id), collections.observeAll().first().map { it.id })
    }

    @Test
    fun countsSavedAndSkipsWhatItCannotTake() = runTest {
        assertIs<ImportResult.Added>(importer.import(ByteSource { img(1) }, null))
        val f = FakeFolder().apply {
            add("saved.png", img(1))
            add("new.png", img(2))
            add("notes.txt", "hi".encodeToByteArray())
            add("fake.png", "not an image".encodeToByteArray())
            add("huge.png", ByteArray(ImportLimits.MAX_STICKER_BYTES + 1))
            add("lost.png", img(3))
            add(".hidden.png", img(4))
            unreadable += "lost.png"
        }

        val scan = scan(f)

        assertEquals(1, scan.newCount)
        assertEquals(1, scan.savedCount)
        assertEquals(5, scan.files.size) // the .txt and the hidden file are not listed
        assertEquals(3, scan.files.count { it.status == FileStatus.SKIPPED })
    }

    @Test
    fun deletesOnlyOriginalsThatAreInTheLibrary() = runTest {
        assertIs<ImportResult.Added>(importer.import(ByteSource { img(1) }, null))
        val f = FakeFolder().apply {
            add("saved.png", img(1))
            add("new.png", img(2))
            add("fake.png", "not an image".encodeToByteArray())
        }
        val scan = scan(f)
        // Passed the scan, then fails on import: must stay.
        f.add("new2.png", img(3))
        val withLate = scan.copy(files = scan.files + FolderFile("new2.png", listOf("Stickers"), FileStatus.NEW))
        f.unreadable += "new2.png"

        val result = folder.import(f, withLate, deleteOriginals = true)

        assertEquals(FolderImportResult(added = 1, alreadySaved = 1, failed = 1, notDeleted = 0), result)
        assertEquals(setOf("fake.png", "new2.png"), f.files.keys)
    }

    @Test
    fun reportsOriginalsTheFolderWouldNotDelete() = runTest {
        val f = FakeFolder().apply {
            add("a.png", img(1))
            add("b.png", img(2))
            refuseDelete += "b.png"
        }

        val result = folder.import(f, scan(f), deleteOriginals = true)

        assertEquals(1, result.notDeleted)
        assertEquals(setOf("b.png"), f.files.keys)
    }

    @Test
    fun keepsOriginalsWhenNotAsked() = runTest {
        val f = FakeFolder().apply { add("a.png", img(1)) }

        folder.import(f, scan(f), deleteOriginals = false)

        assertTrue("a.png" in f.files)
    }

    @Test
    fun plannedFoldersCountTheirOwnNewStickers() = runTest {
        val f = FakeFolder().apply {
            add("Cats/a.png", img(1))
            add("Cats/b.png", img(2))
        }

        val counts = scan(f).folders.associate { it.name to it.newCount }

        assertEquals(mapOf("Stickers" to 0, "Cats" to 2), counts)
    }
}
