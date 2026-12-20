package app.kisscut.keys.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import java.io.FileNotFoundException

/** The folder the automatic backups go to, by its tree uri. Strings, so tests need no Android. */
interface BackupFolder {
    /** The app still may write there (the user can take the grant back, or the folder can go). */
    fun hasAccess(folder: String): Boolean

    /** Names of the files in [folder]. */
    fun names(folder: String): List<String>

    /** Makes an empty `.stickerpack` named [name] in [folder]; returns its document uri. */
    fun create(folder: String, name: String): String

    /** Deletes the file named [name] in [folder], if it is there. */
    fun delete(folder: String, name: String)
}

/** [BackupFolder] over a document tree the user picked (Storage Access Framework); no storage permission. */
class SafBackupFolder(context: Context) : BackupFolder {
    private val resolver = context.applicationContext.contentResolver

    override fun hasAccess(folder: String): Boolean {
        val uri = folder.toUri()
        val granted = resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        return granted && runCatching { children(uri) }.isSuccess
    }

    override fun names(folder: String): List<String> = children(folder.toUri()).map { it.second }

    override fun create(folder: String, name: String): String {
        val tree = folder.toUri()
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return DocumentsContract.createDocument(resolver, parent, PACK_MIME, name)?.toString()
            ?: throw FileNotFoundException(name)
    }

    override fun delete(folder: String, name: String) {
        val tree = folder.toUri()
        for ((id, child) in children(tree)) {
            if (child == name) {
                DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id))
            }
        }
    }

    /** Document id and name of each file in the tree's top folder. */
    private fun children(tree: Uri): List<Pair<String, String>> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        return resolver.query(uri, columns, null, null, null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
        } ?: throw FileNotFoundException(tree.toString())
    }

    /** Keeps the app's read and write access to [folder] across restarts (after the folder picker). */
    fun keepAccess(folder: Uri) {
        resolver.takePersistableUriPermission(
            folder,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }

    /** Gives back access to [folder] when the user picks another one. */
    fun releaseAccess(folder: String) {
        runCatching {
            resolver.releasePersistableUriPermission(
                folder.toUri(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    companion object {
        const val PACK_MIME = "application/octet-stream"

        /** "Documents/Kisscut Backups" from a tree uri: the path after the volume. */
        fun displayName(folder: String): String = runCatching {
            DocumentsContract.getTreeDocumentId(folder.toUri()).substringAfter(':').ifEmpty { "/" }
        }.getOrDefault(folder)
    }
}
