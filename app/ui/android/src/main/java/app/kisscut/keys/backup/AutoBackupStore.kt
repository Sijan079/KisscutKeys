package app.kisscut.keys.backup

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.kisscut.keys.setup.settingsStore
import app.kisscut.keys.shared.core.pack.BackupFrequency
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Settings, Backup and sharing, Automatic backup (docs/IMPORT_EXPORT.md, Automatic backup). */
data class AutoBackupSettings(
    val enabled: Boolean = false,
    val frequency: BackupFrequency = BackupFrequency.DAILY,
    /** The folder the user picked, as a document tree uri; null until picked. */
    val folder: String? = null,
    /** When the last automatic or "Back up now" backup finished; null if never. */
    val lastAt: Long? = null,
    /** Size of that backup. */
    val lastBytes: Long? = null,
    /** The last try failed (the folder is gone, the disk is full); cleared by the next success. */
    val lastFailed: Boolean = false,
    /**
     * The file a run is writing, until it is complete. Still set at the next run means that run was killed (the
     * phone restarted, the app was updated) and the file is unfinished: it is deleted, never kept as a backup.
     */
    val pendingName: String? = null,
) {
    /**
     * After the user picked [folder]: stored, with the last failure cleared; automatic backup turns on when the
     * picker was opened by its switch ([turnOn]).
     */
    fun withFolder(folder: String, turnOn: Boolean) =
        copy(folder = folder, enabled = enabled || turnOn, lastFailed = false)
}

interface AutoBackupStore {
    val settings: Flow<AutoBackupSettings>
    suspend fun update(change: (AutoBackupSettings) -> AutoBackupSettings)
}

/** The automatic backup settings in the shared DataStore file (docs/DATA_MODEL.md, Settings). */
class DataStoreAutoBackupStore(context: Context) : AutoBackupStore {
    private val store = context.applicationContext.settingsStore

    override val settings: Flow<AutoBackupSettings> = store.data.map(::read)

    override suspend fun update(change: (AutoBackupSettings) -> AutoBackupSettings) {
        store.edit { prefs ->
            val next = change(read(prefs))
            prefs[ENABLED] = next.enabled
            prefs[FREQUENCY] = next.frequency.key
            next.folder?.let { prefs[FOLDER] = it } ?: prefs.remove(FOLDER)
            next.lastAt?.let { prefs[LAST_AT] = it } ?: prefs.remove(LAST_AT)
            next.lastBytes?.let { prefs[LAST_BYTES] = it } ?: prefs.remove(LAST_BYTES)
            prefs[LAST_FAILED] = next.lastFailed
            next.pendingName?.let { prefs[PENDING] = it } ?: prefs.remove(PENDING)
        }
    }

    private fun read(prefs: Preferences) = AutoBackupSettings(
        enabled = prefs[ENABLED] ?: false,
        frequency = BackupFrequency.of(prefs[FREQUENCY]),
        folder = prefs[FOLDER],
        lastAt = prefs[LAST_AT],
        lastBytes = prefs[LAST_BYTES],
        lastFailed = prefs[LAST_FAILED] ?: false,
        pendingName = prefs[PENDING],
    )

    private companion object {
        val ENABLED = booleanPreferencesKey("backup_auto")
        val FREQUENCY = stringPreferencesKey("backup_frequency")
        val FOLDER = stringPreferencesKey("backup_folder")
        val LAST_AT = longPreferencesKey("backup_last_at")
        val LAST_BYTES = longPreferencesKey("backup_last_bytes")
        val LAST_FAILED = booleanPreferencesKey("backup_last_failed")
        val PENDING = stringPreferencesKey("backup_pending")
    }
}
