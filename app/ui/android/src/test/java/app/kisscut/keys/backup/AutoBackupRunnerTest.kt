package app.kisscut.keys.backup

import app.kisscut.keys.settings.ThemeMode
import app.kisscut.keys.settings.ThemeStore
import app.kisscut.keys.shared.core.pack.BackupFrequency
import app.kisscut.keys.shared.core.pack.ExportResult
import app.kisscut.keys.shared.core.pack.ImportSummary
import app.kisscut.keys.shared.core.pack.PackSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoBackupRunnerTest {
    private val hour = 60L * 60 * 1000

    /** 2026-12-20 03:10 UTC. */
    private var now = 1_797_736_200_000L

    private class MemoryStore(initial: AutoBackupSettings) : AutoBackupStore {
        override val settings = MutableStateFlow(initial)
        override suspend fun update(change: (AutoBackupSettings) -> AutoBackupSettings) {
            settings.value = change(settings.value)
        }
    }

    private class Themes : ThemeStore {
        override val theme = MutableStateFlow(ThemeMode.DARK)
        override suspend fun setTheme(mode: ThemeMode) = Unit
    }

    /** A folder as a set of file names; "created" files exist from [create] on, like the real one. */
    private class FakeFolder(vararg files: String) : BackupFolder {
        val files = files.toMutableSet()
        var access = true
        override fun hasAccess(folder: String) = access
        override fun names(folder: String) = files.toList()
        override fun create(folder: String, name: String): String {
            files += name
            return "doc:$name"
        }
        override fun delete(folder: String, name: String) {
            files -= name
        }
    }

    private class Backend(private val folder: FakeFolder) : PackBackend {
        var written: String? = null
        var settings: PackSettings? = null
        var fail = false
        override suspend fun backUp(uri: String, settings: PackSettings, onProgress: Progress): ExportResult {
            if (fail) {
                folder.files -= uri.removePrefix("doc:") // the real backend deletes its unfinished file
                throw IOException("disk full")
            }
            written = uri
            this.settings = settings
            return ExportResult(stickers = 3, collections = 1, bytes = 2_000)
        }
        override suspend fun exportForShare(collectionId: Long, name: String, onProgress: Progress) = error("unused")
        override suspend fun import(uri: String, onProgress: Progress): ImportSummary = error("unused")
    }

    private val on = AutoBackupSettings(enabled = true, folder = "tree:backups")

    private fun runner(store: AutoBackupStore, folder: FakeFolder, backend: Backend) =
        AutoBackupRunner(backend, store, Themes(), folder, clock = { now }, utcOffset = { 0 })

    @Test
    fun writesANewBackupWithTheThemeAndKeepsTheNewestTwo() = runTest {
        val folder = FakeFolder(
            "kisscut-auto-2026-12-18-030000.stickerpack",
            "kisscut-auto-2026-12-19-030000.stickerpack",
            "kisscut-backup-2026-12-01.stickerpack",
        )
        val backend = Backend(folder)
        val store = MemoryStore(on.copy(lastAt = now - 25 * hour))

        val result = runner(store, folder, backend).run(force = false)

        assertEquals(2_000, result?.bytes)
        assertEquals("doc:kisscut-auto-2026-12-20-031000.stickerpack", backend.written)
        assertEquals("dark", backend.settings?.theme)
        assertEquals(
            setOf(
                "kisscut-auto-2026-12-19-030000.stickerpack",
                "kisscut-auto-2026-12-20-031000.stickerpack",
                "kisscut-backup-2026-12-01.stickerpack", // the user's own backup stays
            ),
            folder.files,
        )
        assertEquals(on.copy(lastAt = now, lastBytes = 2_000), store.settings.value)
    }

    @Test
    fun doesNothingWhenOffOrNotDue() = runTest {
        val folder = FakeFolder()
        val backend = Backend(folder)
        assertNull(runner(MemoryStore(on.copy(enabled = false)), folder, backend).run(force = false))
        assertNull(runner(MemoryStore(on.copy(lastAt = now - 3 * hour)), folder, backend).run(force = false))
        val weekly = on.copy(frequency = BackupFrequency.WEEKLY, lastAt = now - 48 * hour)
        assertNull(runner(MemoryStore(weekly), folder, backend).run(force = false))
        assertNull(backend.written)
        assertTrue(folder.files.isEmpty())
    }

    @Test
    fun backUpNowRunsEvenWhenNotDueOrOff() = runTest {
        val folder = FakeFolder()
        val backend = Backend(folder)
        val store = MemoryStore(on.copy(enabled = false, lastAt = now - hour))
        runner(store, folder, backend).run(force = true)
        assertEquals(setOf("kisscut-auto-2026-12-20-031000.stickerpack"), folder.files)
    }

    @Test
    fun aFailedBackupDeletesNoOldBackupAndIsRemembered() = runTest {
        val old = arrayOf("kisscut-auto-2026-12-18-030000.stickerpack", "kisscut-auto-2026-12-19-030000.stickerpack")
        val folder = FakeFolder(*old)
        val backend = Backend(folder).apply { fail = true }
        val store = MemoryStore(on.copy(lastAt = now - 25 * hour, lastBytes = 1_500))

        assertFailsWith<IOException> { runner(store, folder, backend).run(force = false) }

        assertEquals(old.toSet(), folder.files)
        assertTrue(store.settings.value.lastFailed)
        assertEquals(now - 25 * hour, store.settings.value.lastAt) // still the last good one
    }

    @Test
    fun noFolderOrLostAccessAsksForAFolder() = runTest {
        val folder = FakeFolder()
        val backend = Backend(folder)
        assertFailsWith<NoBackupFolderException> {
            runner(MemoryStore(on.copy(folder = null)), folder, backend).run(force = true)
        }
        folder.access = false
        val store = MemoryStore(on)
        assertFailsWith<NoBackupFolderException> { runner(store, folder, backend).run(force = true) }
        assertTrue(store.settings.value.lastFailed)
        assertNull(backend.written)
    }

    @Test
    fun theNextSuccessClearsTheFailure() = runTest {
        val folder = FakeFolder()
        val store = MemoryStore(on.copy(lastFailed = true))
        runner(store, folder, Backend(folder)).run(force = false)
        assertFalse(store.settings.value.lastFailed)
    }

    @Test
    fun anUnfinishedFileFromAKilledRunIsDeletedAndNeverKept() = runTest {
        val unfinished = "kisscut-auto-2026-12-19-120000.stickerpack" // newest name, but only half written
        val folder = FakeFolder(
            "kisscut-auto-2026-12-18-030000.stickerpack",
            "kisscut-auto-2026-12-19-030000.stickerpack",
            unfinished,
        )
        val store = MemoryStore(on.copy(lastAt = now - 25 * hour, pendingName = unfinished))

        runner(store, folder, Backend(folder)).run(force = false)

        assertEquals(
            setOf("kisscut-auto-2026-12-19-030000.stickerpack", "kisscut-auto-2026-12-20-031000.stickerpack"),
            folder.files,
        )
        assertNull(store.settings.value.pendingName)
    }

    @Test
    fun aFailedRunLeavesItsFileMarkedForTheNextRun() = runTest {
        val folder = FakeFolder()
        val store = MemoryStore(on)
        assertFailsWith<IOException> {
            runner(store, folder, Backend(folder).apply { fail = true }).run(force = true)
        }
        assertEquals("kisscut-auto-2026-12-20-031000.stickerpack", store.settings.value.pendingName)
    }

    @Test
    fun aSecondBackupInTheSameSecondWaitsForANewName() = runTest {
        val base = now
        val folder = FakeFolder("kisscut-auto-2026-12-20-031000.stickerpack")
        val backend = Backend(folder)
        val store = MemoryStore(on)
        AutoBackupRunner(backend, store, Themes(), folder, clock = { base + testScheduler.currentTime }) { 0 }
            .run(force = true)
        assertEquals("doc:kisscut-auto-2026-12-20-031001.stickerpack", backend.written)
        assertEquals(2, folder.files.size) // no "(1)" copy
    }
}
