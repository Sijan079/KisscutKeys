package app.kisscut.keys.backup

import app.kisscut.keys.settings.ThemeStore
import app.kisscut.keys.shared.core.pack.AutoBackupPlan
import app.kisscut.keys.shared.core.pack.ExportResult
import app.kisscut.keys.shared.core.pack.PackSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/** No folder picked, or the app lost access to it: the user has to pick one (again). */
class NoBackupFolderException : FileNotFoundException("no backup folder")

/**
 * One automatic backup (docs/IMPORT_EXPORT.md, Automatic backup): the whole library, with the theme, to a new
 * file in the user's folder. Only once that file is complete are the older automatic backups past
 * [AutoBackupPlan.KEEP] deleted; a failed run deletes nothing but its own unfinished file.
 */
class AutoBackupRunner(
    private val backend: PackBackend,
    private val store: AutoBackupStore,
    private val themes: ThemeStore,
    private val folders: BackupFolder,
    private val clock: () -> Long,
    /** Local time's offset from UTC at an instant, for the file name. */
    private val utcOffset: (Long) -> Long,
) {
    /** One run at a time: the background job and "Back up now" share this runner. */
    private val running = Mutex()

    /**
     * Backs up if automatic backup is on and one is due, or always when [force] ("Back up now"). Returns null
     * when nothing was due.
     */
    suspend fun run(force: Boolean, onProgress: Progress = { _, _ -> }): ExportResult? = running.withLock {
        val settings = store.settings.first()
        if (!force && (!settings.enabled || !AutoBackupPlan.isDue(settings.lastAt, clock(), settings.frequency))) {
            return@withLock null
        }
        try {
            val folder = settings.folder
                ?.takeIf { withContext(Dispatchers.IO) { folders.hasAccess(it) } }
                ?: throw NoBackupFolderException()
            // A run that was killed left its unfinished file: it must never count as one of the kept backups.
            val unfinished = settings.pendingName
            if (unfinished != null) withContext(Dispatchers.IO) { runCatching { folders.delete(folder, unfinished) } }
            val (name, startedAt) = freeName(folder)
            store.update { it.copy(pendingName = name) }
            val target = withContext(Dispatchers.IO) { folders.create(folder, name) }
            val theme = themes.theme.first()
            // The backend deletes the unfinished file when writing fails or is cancelled.
            val result = backend.backUp(target, PackSettings(theme = theme.key), onProgress)
            store.update { it.copy(pendingName = null) }
            withContext(Dispatchers.IO) {
                val names = folders.names(folder)
                val old = AutoBackupPlan.toDelete(names - setOfNotNull(unfinished), name) +
                    listOfNotNull(unfinished).filter { it in names }
                for (file in old) {
                    // A file that will not go stays until the next run; the new backup is already safe.
                    runCatching { folders.delete(folder, file) }
                }
            }
            store.update { it.copy(lastAt = startedAt, lastBytes = result.bytes, lastFailed = false) }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.update { it.copy(lastFailed = true) }
            throw e
        }
    }

    /**
     * A file name for now that is not in [folder] yet, and the time it stands for. Waits a second when a backup
     * from this second is already there, so the folder never makes a "(1)" copy that would never be rotated.
     */
    private suspend fun freeName(folder: String): Pair<String, Long> {
        val taken = withContext(Dispatchers.IO) { folders.names(folder).toSet() }
        while (true) {
            val now = clock()
            val name = AutoBackupPlan.fileName(now, utcOffset(now))
            if (name !in taken) return name to now
            delay(1_000)
        }
    }
}
