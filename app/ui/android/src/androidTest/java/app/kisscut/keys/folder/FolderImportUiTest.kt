package app.kisscut.keys.folder

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.kisscut.keys.shared.core.folder.FolderImportResult
import app.kisscut.keys.shared.core.folder.PlannedFolder
import app.kisscut.keys.ui.theme.StickersTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals

/** Import folder screen (UI_SPEC, Adding): each phase draws, and its controls reach the actions. */
@RunWith(AndroidJUnit4::class)
class FolderImportUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val ready = FolderImportUiState(
        phase = FolderImportPhase.READY,
        folderName = "Telegram stickers",
        folders = listOf(
            PlannedFolder(listOf("Telegram stickers"), 2),
            PlannedFolder(listOf("Telegram stickers", "Cats"), 3),
        ),
        newCount = 5,
        savedCount = 1,
    )

    private val calls = mutableListOf<String>()
    private val actions = FolderImportActions(
        onBack = { calls += "back" },
        onChange = { calls += "change" },
        onDeleteOriginals = { calls += "delete:$it" },
        onImport = { calls += "import" },
    )

    private fun show(state: FolderImportUiState, dark: Boolean = true) =
        compose.setContent { StickersTheme(dark = dark) { FolderImportScreen(state, actions) } }

    private fun exists(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun readyShowsThePlanAndImports() {
        show(ready)

        compose.onNodeWithTag(FolderImportTags.NAME).assertTextContains("Telegram stickers")
        assertEquals(true, exists(FolderImportTags.folder(listOf("Telegram stickers", "Cats"))))
        compose.onNodeWithTag(FolderImportTags.NEW).assertTextContains("5")
        compose.onNodeWithTag(FolderImportTags.SAVED).assertTextContains("1")
        compose.onNodeWithTag(FolderImportTags.DELETE).performClick()
        compose.onNodeWithTag(FolderImportTags.CHANGE).performClick()
        compose.onNodeWithTag(FolderImportTags.IMPORT).assertIsEnabled().assertTextContains("Import 5").performClick()
        compose.onNodeWithTag(FolderImportTags.BACK).performClick()

        assertEquals(listOf("delete:false", "change", "import", "back"), calls)
    }

    @Test
    fun scanningShowsProgressAndCannotImport() {
        show(FolderImportUiState(folderName = "Telegram stickers", scanned = 42), dark = false)

        compose.onNodeWithTag(FolderImportTags.READING).assertTextContains("Reading 42 images")
        compose.onNodeWithTag(FolderImportTags.IMPORT).assertIsNotEnabled()
    }

    @Test
    fun importingHidesBackAndChange() {
        show(ready.copy(phase = FolderImportPhase.IMPORTING, imported = 3))

        assertEquals(false, exists(FolderImportTags.BACK))
        assertEquals(false, exists(FolderImportTags.CHANGE))
        compose.onNodeWithTag(FolderImportTags.IMPORT).assertTextContains("Importing 3 of 6").assertIsNotEnabled()
    }

    @Test
    fun doneShowsWhatHappenedAndLeaves() {
        show(
            ready.copy(
                phase = FolderImportPhase.DONE,
                result = FolderImportResult(added = 4, alreadySaved = 1, failed = 1, notDeleted = 2),
            ),
        )

        compose.onNodeWithTag(FolderImportTags.NEW).assertTextContains("Added")
        compose.onNodeWithTag(FolderImportTags.NEW).assertTextContains("4")
        assertEquals(false, exists(FolderImportTags.DELETE))
        compose.onNodeWithTag(FolderImportTags.DONE).performClick()
        assertEquals(listOf("back"), calls)
    }

    @Test
    fun anEmptyFolderSaysSo() {
        show(ready.copy(folders = emptyList(), newCount = 0, savedCount = 0))

        assertEquals(true, exists(FolderImportTags.ERROR))
        compose.onNodeWithTag(FolderImportTags.IMPORT).assertIsNotEnabled()
    }
}
