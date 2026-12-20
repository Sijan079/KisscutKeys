package app.kisscut.keys.folder

import app.kisscut.keys.shared.core.folder.FolderImportResult
import app.kisscut.keys.shared.core.folder.FolderImporter
import app.kisscut.keys.shared.core.folder.FolderScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [FolderImportBackend] for a folder picked with the system folder picker. Work runs off the main thread. */
class AppFolderImportBackend(
    private val source: SafFolderSource,
    private val importer: FolderImporter,
) : FolderImportBackend {
    private var name: String? = null

    override suspend fun folderName(): String = name ?: source.rootName().also { name = it }

    override suspend fun scan(onProgress: (Int) -> Unit): FolderScan = withContext(Dispatchers.IO) {
        importer.scan(source, source.rootId, folderName(), onProgress)
    }

    override suspend fun import(
        scan: FolderScan,
        deleteOriginals: Boolean,
        onProgress: (Int) -> Unit,
    ): FolderImportResult = withContext(Dispatchers.IO) {
        importer.import(source, scan, deleteOriginals, onProgress)
    }
}
