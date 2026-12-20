package app.kisscut.keys.folder

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.kisscut.keys.shared.core.folder.FolderEntry
import app.kisscut.keys.shared.core.folder.FolderSource
import app.kisscut.keys.shared.core.readCapped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/** A folder the user picked to import ([tree] from the system folder picker); no storage permission. */
class SafFolderSource(private val resolver: ContentResolver, private val tree: Uri) : FolderSource {
    /** Document id of the picked folder itself. */
    val rootId: String = DocumentsContract.getTreeDocumentId(tree)

    /** The picked folder's name, as the Files app shows it. */
    suspend fun rootName(): String = withContext(Dispatchers.IO) {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, rootId)
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: rootId.substringAfterLast(':').substringAfterLast('/')
    }

    override suspend fun list(folderId: String): List<FolderEntry> = withContext(Dispatchers.IO) {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        resolver.query(uri, columns, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    add(FolderEntry(c.getString(0), name, c.getString(2) == Document.MIME_TYPE_DIR))
                }
            }
        } ?: throw FileNotFoundException(folderId)
    }

    override suspend fun read(fileId: String, maxBytes: Int): ByteArray = withContext(Dispatchers.IO) {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, fileId)
        val input = resolver.openInputStream(uri) ?: throw FileNotFoundException(fileId)
        input.use { it.readCapped(maxBytes) }
    }

    override suspend fun delete(fileId: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, fileId))
        }.getOrDefault(false)
    }
}
