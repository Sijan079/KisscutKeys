package app.kisscut.keys.settings

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.kisscut.keys.R
import app.kisscut.keys.common.FloatingNav
import app.kisscut.keys.common.TopLevel
import app.kisscut.keys.shared.core.pack.BackupFrequency
import app.kisscut.keys.ui.theme.StickerSizes
import app.kisscut.keys.ui.theme.StickerType
import app.kisscut.keys.ui.theme.StickersTheme

object SettingsTags {
    const val KEYBOARD = "settings:keyboard"
    const val OPEN_KEYBOARD = "settings:open:keyboard"
    const val OPEN_BACKUP = "settings:open:backup"
    const val OPEN_ABOUT = "settings:open:about"
    const val PAGE_KEYBOARD = "settings:page:keyboard"
    const val PAGE_BACKUP = "settings:page:backup"
    const val PAGE_ABOUT = "settings:page:about"
    const val BACK = "settings:back"
    const val AUTO_BACKUP = "settings:auto-backup"
    fun frequency(frequency: BackupFrequency) = "settings:backup-frequency:" + frequency.key
    const val BACKUP_FOLDER = "settings:backup-folder"
    const val LAST_BACKUP = "settings:last-backup"
    const val BACK_UP_NOW = "settings:back-up-now"
    const val SHARE = "settings:share"
    const val IMPORT = "settings:import"
    const val STORAGE = "settings:storage"
    const val VERSION = "settings:version"
    fun theme(mode: ThemeMode) = "settings:theme:" + mode.key
    const val KEY_SOUND = "settings:kb-sound"
    const val VIBRATION = "settings:kb-vibration"
    const val NUMBER_ROW = "settings:kb-number-row"
    const val TOOLBAR = "settings:kb-toolbar"
    const val AUTOCORRECT = "settings:kb-autocorrect"
    const val SUGGESTIONS = "settings:kb-suggestions"
    const val LEARN_WORDS = "settings:kb-learn-words"
    const val CLEAR_LEARNED = "settings:kb-clear-learned"
    const val CLEAR_LEARNED_CONFIRM = "settings:kb-clear-learned:confirm"
    const val SWIPE = "settings:kb-swipe"
    const val CLIPBOARD_HISTORY = "settings:kb-clipboard-history"
    const val PASSWORD_SUGGESTIONS = "settings:kb-password-suggestions"
    fun trail(thickness: TrailThickness) = "settings:kb-trail:" + thickness.key
    const val LICENSES = "settings:licenses"
    fun height(height: KeyboardHeight) = "settings:kb-height:" + height.key
}

/** The Settings pages: the main one, and the three it opens. */
enum class SettingsPage { MAIN, KEYBOARD, BACKUP, ABOUT }

/** What the Settings rows do; the activity wires them to the file pickers and the backup dialogs. */
data class SettingsActions(
    val onTheme: (ThemeMode) -> Unit = {},
    val onKeyboard: (KeyboardSettings) -> Unit = {},
    val onKeyboardSetup: () -> Unit = {},
    val onClearLearned: () -> Unit = {},
    val onConfirmClearLearned: () -> Unit = {},
    val onDismissClearLearned: () -> Unit = {},
    /** On: the activity opens the folder picker first when no folder is usable. */
    val onAutoBackup: (Boolean) -> Unit = {},
    val onBackupFrequency: (BackupFrequency) -> Unit = {},
    val onPickBackupFolder: () -> Unit = {},
    val onBackUpNow: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onLicenses: () -> Unit = {},
    /** Opens a page under the main one. */
    val onOpen: (SettingsPage) -> Unit = {},
    /** Leaves a page under the main one. */
    val onBack: () -> Unit = {},
)

/** Draws [page] of Settings. */
@Composable
fun SettingsPages(
    page: SettingsPage,
    state: SettingsUiState,
    actions: SettingsActions,
    onNavigate: (TopLevel) -> Unit,
    version: String = "",
) = when (page) {
    SettingsPage.MAIN -> SettingsScreen(state, actions, onNavigate)
    SettingsPage.KEYBOARD -> KeyboardSettingsScreen(state, actions)
    SettingsPage.BACKUP -> BackupSettingsScreen(state, actions)
    SettingsPage.ABOUT -> AboutSettingsScreen(actions, version)
}

/**
 * Settings (docs/UI_SPEC.md, Settings board): keyboard card, theme, then rows to the Keyboard, Backup and sharing,
 * and About pages, and storage.
 */
@Composable
fun SettingsScreen(state: SettingsUiState, actions: SettingsActions, onNavigate: (TopLevel) -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("settings")) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = StickerSizes.NavClearance),
        ) {
            Text(
                stringResource(R.string.settings_title),
                style = StickerType.Title,
                color = MaterialTheme.colorScheme.onBackground,
            )
            KeyboardCard(actions.onKeyboardSetup)

            SectionTitle(stringResource(R.string.settings_theme))
            ThemeSegments(state.theme, actions.onTheme)

            Group {
                ActionRow(Icons.Outlined.Keyboard, R.string.settings_keyboard, SettingsTags.OPEN_KEYBOARD, {
                    actions.onOpen(SettingsPage.KEYBOARD)
                })
                HorizontalDivider(color = StickersTheme.colors.line)
                ActionRow(
                    Icons.Outlined.Upload,
                    R.string.settings_backup,
                    SettingsTags.OPEN_BACKUP,
                    { actions.onOpen(SettingsPage.BACKUP) },
                    value = stringResource(
                        when {
                            !state.autoBackup.enabled -> R.string.settings_backup_off
                            state.autoBackup.frequency == BackupFrequency.WEEKLY -> R.string.settings_backup_weekly
                            else -> R.string.settings_backup_daily
                        },
                    ),
                )
                HorizontalDivider(color = StickersTheme.colors.line)
                ActionRow(Icons.Outlined.Info, R.string.settings_about, SettingsTags.OPEN_ABOUT, {
                    actions.onOpen(SettingsPage.ABOUT)
                })
            }

            SectionTitle(stringResource(R.string.settings_storage))
            Group { StorageRow(state) }
        }
        FloatingNav(TopLevel.SETTINGS, onNavigate, onAdd = null)
    }
}

/** Keyboard status card (Settings board): lime tint, opens Keyboard setup. */
@Composable
private fun KeyboardCard(onClick: () -> Unit) {
    val colors = StickersTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = colors.limeTint,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(SettingsTags.KEYBOARD),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Icon(Icons.Outlined.Keyboard, contentDescription = null, tint = colors.accentText)
            Text(
                stringResource(R.string.settings_keyboard_title),
                style = StickerType.Heading,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = colors.muted)
        }
    }
}

/** System, Dark, Light; the selected segment uses the inverted fill. */
@Composable
private fun ThemeSegments(selected: ThemeMode, onPick: (ThemeMode) -> Unit) = Segments(
    options = listOf(
        ThemeMode.SYSTEM to R.string.theme_system,
        ThemeMode.DARK to R.string.theme_dark,
        ThemeMode.LIGHT to R.string.theme_light,
    ),
    selected = selected,
    tag = SettingsTags::theme,
    onPick = onPick,
)

@Composable
private fun StorageRow(state: SettingsUiState) {
    val context = LocalContext.current
    val count = state.stickerCount
    val bytes = state.storageBytes
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(SettingsTags.STORAGE),
    ) {
        IconTile(Icons.Outlined.SdStorage)
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.settings_storage_title),
                style = StickerType.Body,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (count != null && bytes != null) {
                Text(
                    stringResource(
                        R.string.settings_storage_value,
                        pluralStringResource(R.plurals.settings_storage_stickers, count, count),
                        Formatter.formatShortFileSize(context, bytes),
                    ),
                    style = StickerType.Label,
                    color = StickersTheme.colors.muted,
                )
            }
        }
    }
}
