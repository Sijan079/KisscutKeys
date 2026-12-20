package app.kisscut.keys.settings

import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.kisscut.keys.backup.AutoBackupSettings
import app.kisscut.keys.backup.BackupDialogs
import app.kisscut.keys.common.PartTags
import app.kisscut.keys.backup.BackupTags
import app.kisscut.keys.backup.BackupViewModel
import app.kisscut.keys.backup.PackBackend
import app.kisscut.keys.backup.Progress
import app.kisscut.keys.shared.core.RejectReason
import app.kisscut.keys.shared.core.pack.BackupFrequency
import app.kisscut.keys.shared.core.pack.ExportResult
import app.kisscut.keys.shared.core.pack.ImportSummary
import app.kisscut.keys.shared.core.pack.PackException
import app.kisscut.keys.shared.core.pack.PackProblem
import app.kisscut.keys.shared.core.pack.PackSettings
import app.kisscut.keys.ui.theme.StickersTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Settings screen and the backup dialogs on the device (docs/UI_SPEC.md, Settings). */
@RunWith(AndroidJUnit4::class)
class SettingsUiTest {
    @get:Rule
    val rule = createComposeRule()

    private companion object {
        const val FOLDER =
            "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FKisscut%20Backups"
    }

    private class Themes : ThemeStore {
        override val theme = MutableStateFlow(ThemeMode.SYSTEM)
        override suspend fun setTheme(mode: ThemeMode) {
            theme.value = mode
        }
    }

    private class Backend(var failImport: Boolean = false) : PackBackend {
        override suspend fun backUp(uri: String, settings: PackSettings, onProgress: Progress) =
            ExportResult(stickers = 12, collections = 2, bytes = 1)

        override suspend fun exportForShare(collectionId: Long, name: String, onProgress: Progress) = "content://x"

        override suspend fun import(uri: String, onProgress: Progress): ImportSummary {
            if (failImport) throw PackException(PackProblem.TooNew(9))
            return ImportSummary(
                added = 5, duplicates = 2, rejected = mapOf(RejectReason.TOO_LARGE to 1), missing = 0,
                collectionsCreated = 1, collectionsMerged = 1, collectionsFlattened = 0, settings = null,
            )
        }
    }

    @Test
    fun themeSegmentsAndRowsCallTheirActions() {
        var theme by mutableStateOf(ThemeMode.SYSTEM)
        val opened = mutableListOf<SettingsPage>()
        rule.setContent {
            StickersTheme {
                SettingsScreen(
                    SettingsUiState(theme, stickerCount = 38, storageBytes = 9_600_000),
                    SettingsActions(onTheme = { theme = it }, onOpen = { opened += it }),
                    onNavigate = {},
                )
            }
        }
        rule.onNodeWithTag(SettingsTags.theme(ThemeMode.SYSTEM)).assertIsSelected()
        rule.onNodeWithTag(SettingsTags.theme(ThemeMode.LIGHT)).performClick()
        rule.onNodeWithTag(SettingsTags.theme(ThemeMode.LIGHT)).assertIsSelected()
        rule.onNodeWithTag(SettingsTags.theme(ThemeMode.SYSTEM)).assertIsNotSelected()
        assertEquals(ThemeMode.LIGHT, theme)

        for (tag in listOf(SettingsTags.OPEN_KEYBOARD, SettingsTags.OPEN_BACKUP, SettingsTags.OPEN_ABOUT)) {
            rule.onNodeWithTag(tag).performScrollTo().performClick()
        }
        assertEquals(listOf(SettingsPage.KEYBOARD, SettingsPage.BACKUP, SettingsPage.ABOUT), opened)
        // The keyboard switches live on their own page now.
        rule.onNodeWithTag(SettingsTags.AUTOCORRECT).assertDoesNotExist()
        rule.onNodeWithTag(SettingsTags.STORAGE).performScrollTo()
        rule.onNodeWithText("38 stickers", substring = true).assertExists()
        rule.onNodeWithTag(PartTags.NAV_ADD).assertDoesNotExist() // nothing to add from Settings
    }

    @Test
    fun backupPageRowsCallTheirActionsAndBackLeaves() {
        val taps = mutableListOf<String>()
        val on = AutoBackupSettings(enabled = true, folder = FOLDER)
        rule.setContent {
            StickersTheme {
                BackupSettingsScreen(
                    SettingsUiState(autoBackup = on, backupFolderOk = true),
                    SettingsActions(
                        onAutoBackup = { taps += "auto $it" },
                        onBackupFrequency = { taps += it.key },
                        onPickBackupFolder = { taps += "folder" },
                        onBackUpNow = { taps += "now" },
                        onShare = { taps += "share" },
                        onImport = { taps += "import" },
                        onBack = { taps += "back" },
                    ),
                )
            }
        }
        rule.onNodeWithText("Documents/Kisscut Backups").assertExists()
        rule.onNodeWithText("Not yet").assertExists()
        rule.onNodeWithText("Last 2").assertExists()
        rule.onNodeWithTag(SettingsTags.frequency(BackupFrequency.DAILY)).assertIsSelected()
        rule.onNodeWithTag(SettingsTags.frequency(BackupFrequency.WEEKLY)).performClick()
        val tags = listOf(
            SettingsTags.AUTO_BACKUP,
            SettingsTags.BACKUP_FOLDER,
            SettingsTags.BACK_UP_NOW,
            SettingsTags.SHARE,
            SettingsTags.IMPORT,
            SettingsTags.BACK,
        )
        for (tag in tags) rule.onNodeWithTag(tag).performScrollTo().performClick()
        assertEquals(listOf("weekly", "auto false", "folder", "now", "share", "import", "back"), taps)
        rule.onNodeWithTag(PartTags.NAV_SETTINGS).assertDoesNotExist() // pages under Settings have no tab bar
    }

    @Test
    fun backupPageShowsOffALostFolderAndAFailure() {
        var state by mutableStateOf(SettingsUiState())
        rule.setContent { StickersTheme { BackupSettingsScreen(state, SettingsActions()) } }
        // Off: no frequency, and a prompt to pick a folder.
        rule.onNodeWithTag(SettingsTags.AUTO_BACKUP).assertIsOff()
        rule.onNodeWithTag(SettingsTags.frequency(BackupFrequency.DAILY)).assertDoesNotExist()
        rule.onNodeWithText("Choose a folder").assertExists()

        state = SettingsUiState(
            autoBackup = AutoBackupSettings(enabled = true, folder = FOLDER, lastAt = 1L, lastFailed = true),
            backupFolderOk = false,
        )
        rule.onNodeWithText("Choose it again").assertExists()
        rule.onNodeWithText("Last try failed").assertExists()
    }

    @Test
    fun aboutPageShowsTheVersionAndOpensTheLicenses() {
        var licenses = 0
        rule.setContent {
            StickersTheme { AboutSettingsScreen(SettingsActions(onLicenses = { licenses++ }), version = "1.0") }
        }
        rule.onNodeWithText("Version 1.0").assertExists()
        rule.onNodeWithTag(SettingsTags.LICENSES).performClick()
        assertEquals(1, licenses)
    }

    @Test
    fun keyboardSwitchesAndHeightChangeTheSettings() {
        var keyboard by mutableStateOf(KeyboardSettings())
        rule.setContent {
            StickersTheme {
                KeyboardSettingsScreen(
                    SettingsUiState(keyboard = keyboard),
                    SettingsActions(onKeyboard = { keyboard = it }),
                )
            }
        }
        rule.onNodeWithTag(SettingsTags.VIBRATION).performScrollTo().assertIsOn()
        rule.onNodeWithTag(SettingsTags.KEY_SOUND).performScrollTo().assertIsOff().performClick().assertIsOn()
        rule.onNodeWithTag(SettingsTags.NUMBER_ROW).performScrollTo().performClick().assertIsOn()
        rule.onNodeWithTag(SettingsTags.SWIPE).performScrollTo().assertIsOn()
        // Trail thickness sits under Swipe typing and only shows while it is on.
        rule.onNodeWithTag(SettingsTags.trail(TrailThickness.MEDIUM)).performScrollTo().assertIsSelected()
        rule.onNodeWithTag(SettingsTags.trail(TrailThickness.THICK)).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick).assertIsSelected()
        rule.onNodeWithTag(SettingsTags.SWIPE).performScrollTo().performClick().assertIsOff()
        rule.onNodeWithTag(SettingsTags.trail(TrailThickness.THICK)).assertDoesNotExist()
        rule.onNodeWithTag(SettingsTags.SWIPE).performScrollTo().performClick().assertIsOn()
        rule.onNodeWithTag(SettingsTags.TOOLBAR).performScrollTo().assertIsOff().performClick().assertIsOn()
        rule.onNodeWithTag(SettingsTags.height(KeyboardHeight.NORMAL)).performScrollTo().assertIsSelected()
        // Press it directly, not by screen position: the row can sit at the very bottom of a tall list.
        rule.onNodeWithTag(SettingsTags.height(KeyboardHeight.LARGE)).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick).assertIsSelected()
        assertEquals(
            KeyboardSettings(
                keySound = true,
                vibration = true,
                numberRow = true,
                height = KeyboardHeight.LARGE,
                toolbar = true,
                trail = TrailThickness.THICK,
            ),
            keyboard,
        )
    }

    @Test
    fun suggestionsShowOnlyWhileAutocorrectIsOff() {
        var keyboard by mutableStateOf(KeyboardSettings(suggestions = false))
        rule.setContent {
            StickersTheme {
                KeyboardSettingsScreen(
                    SettingsUiState(keyboard = keyboard),
                    SettingsActions(onKeyboard = { keyboard = it }),
                )
            }
        }
        rule.onNodeWithTag(SettingsTags.SUGGESTIONS).performScrollTo().assertIsOff().performClick().assertIsOn()
        rule.onNodeWithTag(SettingsTags.SUGGESTIONS).performClick().assertIsOff()
        // Autocorrect on: suggestions always show, so their switch is hidden.
        rule.onNodeWithTag(SettingsTags.AUTOCORRECT).performScrollTo().assertIsOff().performClick().assertIsOn()
        rule.onNodeWithTag(SettingsTags.SUGGESTIONS).assertDoesNotExist()
        assertTrue(keyboard.showsSuggestions)
        // Off again: the user's own choice is back.
        rule.onNodeWithTag(SettingsTags.AUTOCORRECT).performClick().assertIsOff()
        rule.onNodeWithTag(SettingsTags.SUGGESTIONS).assertIsOff()
        assertEquals(KeyboardSettings(suggestions = false, autocorrect = false), keyboard)
    }

    @Test
    fun learnNewWordsSwitchesAndClearingAsksFirst() {
        var keyboard by mutableStateOf(KeyboardSettings())
        var learned by mutableStateOf(0)
        var confirming by mutableStateOf(false)
        rule.setContent {
            StickersTheme {
                KeyboardSettingsScreen(
                    SettingsUiState(keyboard = keyboard, learnedWords = learned, confirmClearLearned = confirming),
                    SettingsActions(
                        onKeyboard = { keyboard = it },
                        onClearLearned = { confirming = true },
                        onConfirmClearLearned = {
                            learned = 0
                            confirming = false
                        },
                        onDismissClearLearned = { confirming = false },
                    ),
                )
            }
        }
        rule.onNodeWithTag(SettingsTags.LEARN_WORDS).performScrollTo().assertIsOn().performClick().assertIsOff()
        assertEquals(KeyboardSettings(learnWords = false), keyboard)
        // Nothing learned: no Clear row.
        rule.onNodeWithTag(SettingsTags.CLEAR_LEARNED).assertDoesNotExist()
        learned = 12
        rule.onNodeWithText("12 words learned").performScrollTo()
        rule.onNodeWithTag(SettingsTags.CLEAR_LEARNED).performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Clear learned words?").assertExists()
        rule.onNodeWithTag(SettingsTags.CLEAR_LEARNED_CONFIRM).performClick()
        rule.onNodeWithText("Clear learned words?").assertDoesNotExist()
        rule.onNodeWithTag(SettingsTags.CLEAR_LEARNED).assertDoesNotExist()
    }

    @Test
    fun clipboardHistorySwitchStartsOffAndTurnsTheSettingOnAndOff() {
        var keyboard by mutableStateOf(KeyboardSettings())
        rule.setContent {
            StickersTheme {
                KeyboardSettingsScreen(
                    SettingsUiState(keyboard = keyboard),
                    SettingsActions(onKeyboard = { keyboard = it }),
                )
            }
        }
        rule.onNodeWithText("Clipboard history").performScrollTo().assertExists()
        rule.onNodeWithTag(SettingsTags.CLIPBOARD_HISTORY).performScrollTo().assertIsOff()
            .performSemanticsAction(SemanticsActions.OnClick).assertIsOn()
        assertEquals(KeyboardSettings(clipboardHistory = true), keyboard)
        rule.onNodeWithTag(SettingsTags.CLIPBOARD_HISTORY).performSemanticsAction(SemanticsActions.OnClick)
            .assertIsOff()
        assertEquals(KeyboardSettings(), keyboard)
    }

    /** On Android 11+ the switch starts on and turns the setting off and on; below, inline chips don't exist. */
    @Test
    fun passwordSuggestionsSwitchShowsFromAndroid11AndTurnsTheSettingOffAndOn() {
        var keyboard by mutableStateOf(KeyboardSettings())
        rule.setContent {
            StickersTheme {
                KeyboardSettingsScreen(
                    SettingsUiState(keyboard = keyboard),
                    SettingsActions(onKeyboard = { keyboard = it }),
                )
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            rule.onNodeWithTag(SettingsTags.PASSWORD_SUGGESTIONS).assertDoesNotExist()
            return
        }
        rule.onNodeWithText("Password suggestions").performScrollTo().assertExists()
        rule.onNodeWithTag(SettingsTags.PASSWORD_SUGGESTIONS).performScrollTo().assertIsOn()
            .performSemanticsAction(SemanticsActions.OnClick).assertIsOff()
        assertEquals(KeyboardSettings(passwordSuggestions = false), keyboard)
        rule.onNodeWithTag(SettingsTags.PASSWORD_SUGGESTIONS).performSemanticsAction(SemanticsActions.OnClick)
            .assertIsOn()
        assertEquals(KeyboardSettings(), keyboard)
    }

    @Test
    fun importShowsASummaryAndFailuresSayWhy() {
        val backend = Backend()
        val vm = BackupViewModel(backend, Themes(), flowOf(emptyList())) { error("not backed up here") }
        rule.setContent { StickersTheme { BackupDialogs(vm) } }

        rule.runOnIdle { vm.import("content://pack") }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(BackupTags.RESULT)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("5 stickers added").assertExists()
        rule.onNodeWithText("2 were already in your library").assertExists()
        rule.onNodeWithText("1 new collection").assertExists()
        rule.onNodeWithTag(BackupTags.OK).performClick()

        backend.failImport = true
        rule.runOnIdle { vm.import("content://pack") }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(BackupTags.FAILED)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("newer version", substring = true).assertExists()
    }
}
