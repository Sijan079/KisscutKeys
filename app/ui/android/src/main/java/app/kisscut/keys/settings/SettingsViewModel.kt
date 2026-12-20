package app.kisscut.keys.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kisscut.keys.backup.AutoBackupSettings
import app.kisscut.keys.backup.AutoBackupStore
import app.kisscut.keys.shared.core.pack.BackupFrequency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Null until counted. */
    val stickerCount: Int? = null,
    /** Bytes of stored stickers and thumbnails; null until measured. */
    val storageBytes: Long? = null,
    val keyboard: KeyboardSettings = KeyboardSettings(),
    /** How many words the keyboard has learned (docs/KEYBOARD.md, Learned words). */
    val learnedWords: Int = 0,
    /** The "Clear learned words?" dialog is open. */
    val confirmClearLearned: Boolean = false,
    val autoBackup: AutoBackupSettings = AutoBackupSettings(),
    /** The app can still write to the backup folder (false also when none is picked). */
    val backupFolderOk: Boolean = false,
)

/**
 * Settings: theme, keyboard (with clearing the learned words), the automatic backup settings and the storage row.
 * Running a backup, sharing and importing live in [app.kisscut.keys.backup.BackupViewModel].
 */
class SettingsViewModel(
    private val themes: ThemeStore,
    private val keyboard: KeyboardSettingsStore,
    stickerCount: Flow<Int>,
    learnedCount: Flow<Int> = flowOf(0),
    private val forgetLearned: () -> Unit = {},
    private val autoBackup: AutoBackupStore? = null,
    /** Whether the app can still write to a backup folder; runs off the main thread. */
    folderOk: (String) -> Boolean = { false },
    storageBytes: suspend () -> Long,
) : ViewModel() {
    private val confirming = MutableStateFlow(false)

    val state: StateFlow<SettingsUiState> = combine(
        themes.theme,
        keyboard.settings,
        stickerCount.map { it to storageBytes() }, // measured again whenever the library changes
        learnedCount,
        confirming,
    ) { theme, kb, (count, bytes), learned, confirm -> SettingsUiState(theme, count, bytes, kb, learned, confirm) }
        .combine(
            (autoBackup?.settings ?: flowOf(AutoBackupSettings()))
                .map { it to (it.folder?.let(folderOk) ?: false) }
                .flowOn(Dispatchers.IO),
        ) { state, (backup, ok) -> state.copy(autoBackup = backup, backupFolderOk = ok) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    fun askClearLearned() {
        confirming.value = true
    }

    fun dismissClearLearned() {
        confirming.value = false
    }

    /** Forgets every learned word; the running keyboard stops using them at once. */
    fun clearLearned() {
        forgetLearned()
        confirming.value = false
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { themes.setTheme(mode) }
    }

    fun setKeyboard(settings: KeyboardSettings) {
        viewModelScope.launch { keyboard.set(settings) }
    }

    /** Turns automatic backup off. Turning it on goes through the folder picker first when none is usable. */
    fun setAutoBackup(on: Boolean) {
        viewModelScope.launch { autoBackup?.update { it.copy(enabled = on) } }
    }

    fun setBackupFrequency(frequency: BackupFrequency) {
        viewModelScope.launch { autoBackup?.update { it.copy(frequency = frequency) } }
    }
}
