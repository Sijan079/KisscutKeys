package app.kisscut.keys.settings

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.kisscut.keys.R
import app.kisscut.keys.backup.AutoBackupSettings
import app.kisscut.keys.backup.SafBackupFolder
import app.kisscut.keys.common.LimePill
import app.kisscut.keys.shared.core.pack.AutoBackupPlan
import app.kisscut.keys.shared.core.pack.BackupFrequency
import app.kisscut.keys.ui.theme.StickerType
import app.kisscut.keys.ui.theme.StickersTheme

/**
 * Settings, Backup and sharing (docs/UI_SPEC.md): the automatic backup and "Back up now", then sharing a
 * collection and importing a pack.
 */
@Composable
fun BackupSettingsScreen(state: SettingsUiState, actions: SettingsActions) {
    val backup = state.autoBackup
    SettingsSubpage(R.string.settings_backup, SettingsTags.PAGE_BACKUP, actions.onBack) {
        SectionTitle(stringResource(R.string.settings_auto_backup))
        Group {
            SwitchRow(R.string.settings_auto_backup_switch, backup.enabled, SettingsTags.AUTO_BACKUP) {
                actions.onAutoBackup(it)
            }
            if (backup.enabled) {
                HorizontalDivider(color = StickersTheme.colors.line)
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        stringResource(R.string.settings_backup_how_often),
                        style = StickerType.Body,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Segments(
                        options = listOf(
                            BackupFrequency.DAILY to R.string.settings_backup_daily,
                            BackupFrequency.WEEKLY to R.string.settings_backup_weekly,
                        ),
                        selected = backup.frequency,
                        tag = SettingsTags::frequency,
                        onPick = actions.onBackupFrequency,
                    )
                }
            }
            HorizontalDivider(color = StickersTheme.colors.line)
            FolderRow(backup.folder, state.backupFolderOk, actions.onPickBackupFolder)
            HorizontalDivider(color = StickersTheme.colors.line)
            ValueRow(
                R.string.settings_backup_last,
                lastBackup(backup),
                SettingsTags.LAST_BACKUP,
                danger = backup.lastFailed,
            )
            HorizontalDivider(color = StickersTheme.colors.line)
            ValueRow(
                R.string.settings_backup_kept,
                stringResource(R.string.settings_backup_kept_value, AutoBackupPlan.KEEP),
            )
        }
        if (backup.enabled) {
            Text(
                stringResource(R.string.settings_backup_charging),
                style = StickerType.Label,
                color = StickersTheme.colors.muted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        LimePill(
            stringResource(R.string.settings_backup_now),
            actions.onBackUpNow,
            Modifier.fillMaxWidth().testTag(SettingsTags.BACK_UP_NOW),
        )

        SectionTitle(stringResource(R.string.settings_files))
        Group {
            ActionRow(Icons.Outlined.Share, R.string.backup_share, SettingsTags.SHARE, actions.onShare)
            HorizontalDivider(color = StickersTheme.colors.line)
            ActionRow(Icons.Outlined.Download, R.string.backup_import, SettingsTags.IMPORT, actions.onImport)
        }
    }
}

/** The backup folder, or a prompt to pick one; tapping it opens the folder picker. */
@Composable
private fun FolderRow(folder: String?, ok: Boolean, onPick: () -> Unit) {
    val value = when {
        folder == null -> stringResource(R.string.settings_backup_folder_none)
        !ok -> stringResource(R.string.settings_backup_folder_lost)
        else -> SafBackupFolder.displayName(folder)
    }
    val lost = folder != null && !ok
    ValueRow(R.string.settings_backup_folder, value, SettingsTags.BACKUP_FOLDER, danger = lost, onClick = onPick)
}

/** "Today 03:10 · 21 MB", "Not yet", or that the last try failed. */
@Composable
private fun lastBackup(backup: AutoBackupSettings): String {
    val context = LocalContext.current
    val at = backup.lastAt
    return when {
        backup.lastFailed -> stringResource(R.string.settings_backup_last_failed)
        at == null -> stringResource(R.string.settings_backup_last_none)
        else -> {
            val time = DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME)
            val day = if (DateUtils.isToday(at)) {
                stringResource(R.string.settings_backup_today, time)
            } else {
                DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
            }
            val size = backup.lastBytes?.let { Formatter.formatShortFileSize(context, it) }
            if (size == null) day else stringResource(R.string.settings_backup_last_value, day, size)
        }
    }
}
