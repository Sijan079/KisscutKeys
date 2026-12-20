package app.kisscut.keys.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.kisscut.keys.R
import app.kisscut.keys.ui.theme.StickerType
import app.kisscut.keys.ui.theme.StickersTheme

/**
 * Settings, Keyboard (docs/UI_SPEC.md): Typing, Learned words, Top row, Layout and feel. Applied at the next text
 * field, except Clipboard history, which the running keyboard follows at once.
 */
@Composable
fun KeyboardSettingsScreen(state: SettingsUiState, actions: SettingsActions) {
    val settings = state.keyboard
    val onChange = actions.onKeyboard
    SettingsSubpage(R.string.settings_keyboard, SettingsTags.PAGE_KEYBOARD, actions.onBack) {
        SectionTitle(stringResource(R.string.settings_kb_typing))
        Group {
            SwitchRow(R.string.settings_kb_autocorrect, settings.autocorrect, SettingsTags.AUTOCORRECT) {
                onChange(settings.copy(autocorrect = it))
            }
            // Suggestions sits under Autocorrect and only shows while it is off: Autocorrect always shows
            // suggestions. The stored choice comes back when Autocorrect is turned off.
            if (!settings.autocorrect) {
                SwitchRow(
                    R.string.settings_kb_suggestions,
                    settings.suggestions,
                    SettingsTags.SUGGESTIONS,
                    nested = true,
                ) {
                    onChange(settings.copy(suggestions = it))
                }
            }
            HorizontalDivider(color = StickersTheme.colors.line)
            SwitchRow(R.string.settings_kb_swipe, settings.swipe, SettingsTags.SWIPE) {
                onChange(settings.copy(swipe = it))
            }
            // Trail thickness belongs to Swipe typing: indented under it and shown only while it is on.
            if (settings.swipe) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .branch(StickersTheme.colors.muted, turnAt = BRANCH_TITLE_MID)
                        .padding(start = NESTED_INDENT, end = 16.dp, top = 8.dp, bottom = 12.dp),
                ) {
                    Text(
                        stringResource(R.string.settings_kb_trail),
                        style = StickerType.Body,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Segments(
                        options = listOf(
                            TrailThickness.THIN to R.string.settings_kb_trail_thin,
                            TrailThickness.MEDIUM to R.string.settings_kb_trail_medium,
                            TrailThickness.THICK to R.string.settings_kb_trail_thick,
                        ),
                        selected = settings.trail,
                        tag = SettingsTags::trail,
                        onPick = { onChange(settings.copy(trail = it)) },
                    )
                }
            }
        }

        SectionTitle(stringResource(R.string.settings_kb_learned))
        Group {
            SwitchRow(R.string.settings_kb_learn, settings.learnWords, SettingsTags.LEARN_WORDS) {
                onChange(settings.copy(learnWords = it))
            }
            // "Clear learned words" hangs under Learn new words while any are learned.
            if (state.learnedWords > 0) ClearLearnedRow(state.learnedWords, actions.onClearLearned)
        }

        SectionTitle(stringResource(R.string.settings_kb_top_row))
        Group {
            SwitchRow(R.string.settings_kb_toolbar, settings.toolbar, SettingsTags.TOOLBAR) {
                onChange(settings.copy(toolbar = it))
            }
            HorizontalDivider(color = StickersTheme.colors.line)
            SwitchRow(
                R.string.settings_kb_clipboard_history,
                settings.clipboardHistory,
                SettingsTags.CLIPBOARD_HISTORY,
            ) {
                onChange(settings.copy(clipboardHistory = it))
            }
            // Inline suggestions exist only on Android 11+; below, the password manager shows its own popup.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HorizontalDivider(color = StickersTheme.colors.line)
                SwitchRow(
                    R.string.settings_kb_password_suggestions,
                    settings.passwordSuggestions,
                    SettingsTags.PASSWORD_SUGGESTIONS,
                ) {
                    onChange(settings.copy(passwordSuggestions = it))
                }
            }
        }

        SectionTitle(stringResource(R.string.settings_kb_layout))
        Group {
            SwitchRow(R.string.settings_kb_number_row, settings.numberRow, SettingsTags.NUMBER_ROW) {
                onChange(settings.copy(numberRow = it))
            }
            HorizontalDivider(color = StickersTheme.colors.line)
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    stringResource(R.string.settings_kb_height),
                    style = StickerType.Body,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Segments(
                    options = listOf(
                        KeyboardHeight.SMALL to R.string.settings_kb_height_small,
                        KeyboardHeight.NORMAL to R.string.settings_kb_height_normal,
                        KeyboardHeight.LARGE to R.string.settings_kb_height_large,
                    ),
                    selected = settings.height,
                    tag = SettingsTags::height,
                    onPick = { onChange(settings.copy(height = it)) },
                )
            }
            HorizontalDivider(color = StickersTheme.colors.line)
            SwitchRow(R.string.settings_kb_sound, settings.keySound, SettingsTags.KEY_SOUND) {
                onChange(settings.copy(keySound = it))
            }
            HorizontalDivider(color = StickersTheme.colors.line)
            SwitchRow(R.string.settings_kb_vibration, settings.vibration, SettingsTags.VIBRATION) {
                onChange(settings.copy(vibration = it))
            }
        }
    }
    if (state.confirmClearLearned) ClearLearnedDialog(state.learnedWords, actions)
}

@Composable
private fun ClearLearnedDialog(count: Int, actions: SettingsActions) = AlertDialog(
    onDismissRequest = actions.onDismissClearLearned,
    title = { Text(stringResource(R.string.settings_kb_clear_title)) },
    text = { Text(pluralStringResource(R.plurals.settings_kb_clear_body, count, count), style = StickerType.Body) },
    confirmButton = {
        TextButton(
            onClick = actions.onConfirmClearLearned,
            modifier = Modifier.testTag(SettingsTags.CLEAR_LEARNED_CONFIRM),
        ) {
            Text(stringResource(R.string.settings_kb_clear_confirm), color = StickersTheme.colors.danger)
        }
    },
    dismissButton = {
        TextButton(onClick = actions.onDismissClearLearned) { Text(stringResource(R.string.cancel)) }
    },
)

/** "Clear learned words" and how many there are, nested under Learn new words; asks before clearing. */
@Composable
private fun ClearLearnedRow(count: Int, onClick: () -> Unit) {
    Column(
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .branch(StickersTheme.colors.muted)
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = NESTED_INDENT, end = 16.dp, top = 8.dp, bottom = 8.dp)
            .testTag(SettingsTags.CLEAR_LEARNED),
    ) {
        Text(
            stringResource(R.string.settings_kb_clear_learned),
            style = StickerType.Body,
            color = StickersTheme.colors.danger,
        )
        Text(
            pluralStringResource(R.plurals.settings_kb_learned_count, count, count),
            style = StickerType.Label,
            color = StickersTheme.colors.muted,
        )
    }
}
