package app.kisscut.keys.shared.core.folder

import app.kisscut.keys.shared.core.ByteSource
import app.kisscut.keys.shared.core.CollectionRepository
import app.kisscut.keys.shared.core.ImageSniffer
import app.kisscut.keys.shared.core.ImportLimits
import app.kisscut.keys.shared.core.ImportResult
import app.kisscut.keys.shared.core.StickerImporter
import app.kisscut.keys.shared.core.StickerRepository
import app.kisscut.keys.shared.core.sha256Hex
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlin.coroutines.cancellation.CancellationException

/** One item in a folder the user picked: a file or a subfolder. */
data class FolderEntry(val id: String, val name: String, val isFolder: Boolean)

/** A folder the user picked (a document tree on Android). Ids are the source's own. */
interface FolderSource {
    suspend fun list(folderId: String): List<FolderEntry>

    /** Same contract as [ByteSource.readAtMost]. */
    suspend fun read(fileId: String, maxBytes: Int): ByteArray

    /** True when the file is gone. */
    suspend fun delete(fileId: String): Boolean
}

enum class FileStatus {
    /** Not in the library yet. */
    NEW,

    /** Same bytes already saved. */
    SAVED,

    /** Too large, not an image the app takes, or unreadable: never imported, never deleted. */
    SKIPPED,
}

/** An image file found in the folder. [path] is its collection: the picked folder's name first. */
data class FolderFile(val id: String, val path: List<String>, val status: FileStatus)

/** A collection the import makes or reuses, with how many new stickers go straight into it. */
data class PlannedFolder(val path: List<String>, val newCount: Int) {
    val depth: Int get() = path.size
    val name: String get() = path.last()
}

data class FolderScan(val files: List<FolderFile>) {
    val newCount: Int get() = files.count { it.status == FileStatus.NEW }
    val savedCount: Int get() = files.count { it.status == FileStatus.SAVED }

    /**
     * The collections it becomes, parents first and in name order: every folder that holds a new or saved
     * image, and the folders above it.
     */
    val folders: List<PlannedFolder>
        get() {
            val used = files.filter { it.status != FileStatus.SKIPPED }
            val paths = used.flatMap { f -> (1..f.path.size).map { f.path.take(it) } }.toSet()
            val counts = used.filter { it.status == FileStatus.NEW }.groupingBy { it.path }.eachCount()
            return sortTree(paths).map { PlannedFolder(it, counts[it] ?: 0) }
        }
}

data class FolderImportResult(
    val added: Int,
    val alreadySaved: Int,
    val failed: Int,
    /** Originals the folder refused to delete (only counted when deleting was asked for). */
    val notDeleted: Int,
)

/**
 * Imports a picked folder (docs/IMPORT_EXPORT.md, Import a folder). The folder becomes a collection and each
 * subfolder one inside it, reusing a collection with the same name in the same place; folders deeper than
 * [CollectionRepository.MAX_DEPTH] go into their ancestor at that depth. Originals are deleted only when asked,
 * only after every file was tried, and only for files whose sticker is in the library.
 */
class FolderImporter(
    private val stickers: StickerRepository,
    private val collections: CollectionRepository,
    private val importer: StickerImporter,
) {
    /** Finds the images and whether each is new. [onProgress] gets the number of files read so far. */
    suspend fun scan(
        source: FolderSource,
        rootId: String,
        rootName: String,
        onProgress: (Int) -> Unit = {},
    ): FolderScan {
        val found = mutableListOf<FolderFile>()
        val pending = ArrayDeque(listOf(rootId to listOf(rootName)))
        while (pending.isNotEmpty()) {
            val (folderId, path) = pending.removeFirst()
            val entries = source.list(folderId).filterNot { it.name.startsWith(".") }.sortedBy { it.name.lowercase() }
            for (e in entries) {
                currentCoroutineContext().ensureActive()
                if (e.isFolder) {
                    pending += e.id to (path + e.name)
                } else if (e.name.substringAfterLast('.', "").lowercase() in EXTENSIONS) {
                    found += FolderFile(e.id, path.take(CollectionRepository.MAX_DEPTH), statusOf(source, e.id))
                    onProgress(found.size)
                }
            }
        }
        return FolderScan(found)
    }

    /**
     * Imports the new and saved files of [scan]; [onProgress] gets the number done. Deletes their originals
     * afterwards when [deleteOriginals] is set.
     */
    suspend fun import(
        source: FolderSource,
        scan: FolderScan,
        deleteOriginals: Boolean,
        onProgress: (Int) -> Unit = {},
    ): FolderImportResult {
        val ids = collectionIds(scan.folders.map { it.path })
        var added = 0
        var saved = 0
        var failed = 0
        val inLibrary = mutableListOf<String>()
        scan.files.filter { it.status != FileStatus.SKIPPED }.forEachIndexed { i, f ->
            currentCoroutineContext().ensureActive()
            when (importer.import(ByteSource { source.read(f.id, it) }, ids.getValue(f.path))) {
                is ImportResult.Added -> {
                    added++
                    inLibrary += f.id
                }
                is ImportResult.Duplicate -> {
                    saved++
                    inLibrary += f.id
                }
                is ImportResult.Rejected -> failed++
            }
            onProgress(i + 1)
        }
        var notDeleted = 0
        if (deleteOriginals) {
            for (id in inLibrary) {
                val gone = try {
                    source.delete(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                if (!gone) notDeleted++
            }
        }
        return FolderImportResult(added, saved, failed, notDeleted)
    }

    private suspend fun statusOf(source: FolderSource, id: String): FileStatus {
        val bytes = try {
            source.read(id, ImportLimits.MAX_STICKER_BYTES)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return FileStatus.SKIPPED
        }
        if (bytes.size > ImportLimits.MAX_STICKER_BYTES) return FileStatus.SKIPPED
        val info = ImageSniffer.sniff(bytes) ?: return FileStatus.SKIPPED
        val tooBig = info.width > ImportLimits.MAX_DIMENSION || info.height > ImportLimits.MAX_DIMENSION
        if (tooBig) return FileStatus.SKIPPED
        return if (stickers.findByHash(sha256Hex(bytes)) != null) FileStatus.SAVED else FileStatus.NEW
    }

    /** Collection id for each path (parents first): one with the same name and parent, else a new one. */
    private suspend fun collectionIds(paths: List<List<String>>): Map<List<String>, Long> {
        val existing = collections.observeAll().first()
        val ids = mutableMapOf<List<String>, Long>()
        for (path in paths) {
            val parent = if (path.size > 1) ids.getValue(path.dropLast(1)) else null
            val name = path.last()
            val match = existing.firstOrNull { it.parentId == parent && it.name.trim().equals(name.trim(), true) }
            ids[path] = match?.id ?: collections.create(name, parent).id
        }
        return ids
    }

    private companion object {
        val EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif")
    }
}

/** [paths] ordered depth first: each parent right before its children, siblings by name. */
private fun sortTree(paths: Set<List<String>>): List<List<String>> {
    val children = paths.groupBy { it.dropLast(1) }
    val out = mutableListOf<List<String>>()
    fun visit(parent: List<String>) {
        children[parent].orEmpty().sortedBy { it.last().lowercase() }.forEach {
            out += it
            visit(it)
        }
    }
    visit(emptyList())
    return out
}
