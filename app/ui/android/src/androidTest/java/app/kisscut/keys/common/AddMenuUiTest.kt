package app.kisscut.keys.common

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.kisscut.keys.TestLibrary
import app.kisscut.keys.collections.CollectionsTags
import app.kisscut.keys.collections.DetailTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals

/** The + on the island is the only add button: it opens Photos, Folder and New collection (UI_SPEC, Adding). */
@RunWith(AndroidJUnit4::class)
class AddMenuUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private val lib = TestLibrary()

    @After
    fun close() = lib.close()

    private fun exists(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(tag: String) = compose.waitUntil(10_000) { exists(tag) }

    private fun openMenu() {
        waitFor(PartTags.NAV_ADD)
        compose.onNodeWithTag(PartTags.NAV_ADD).performClick()
        waitFor(AddMenuTags.MENU)
    }

    private fun openCollection(id: Long) {
        compose.onNodeWithTag(PartTags.NAV_COLLECTIONS).performClick()
        waitFor(CollectionsTags.row(id))
        compose.onNodeWithTag(CollectionsTags.row(id)).performClick()
        waitFor(DetailTags.GRID)
    }

    @Test
    fun libraryMenuOffersPhotosAndFolderAndClosesAgain() {
        runBlocking { lib.face(1) }
        compose.setContent { lib.App() }

        openMenu()
        compose.onNodeWithTag(AddMenuTags.FOLDER).performClick()
        assertEquals(1, lib.folderPicks)
        compose.waitUntil(5_000) { !exists(AddMenuTags.MENU) }

        openMenu()
        compose.onNodeWithTag(AddMenuTags.PHOTOS).performClick()
        assertEquals(listOf<Long?>(null), lib.photoPicks)

        openMenu()
        compose.onNodeWithTag(PartTags.NAV_ADD).performClick() // the + is now a close button
        compose.waitUntil(5_000) { !exists(AddMenuTags.MENU) }

        openMenu()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000) { !exists(AddMenuTags.MENU) }
    }

    @Test
    fun collectionsHasNoOtherNewButtons() {
        compose.setContent { lib.App() }
        waitFor(PartTags.NAV_COLLECTIONS)
        compose.onNodeWithTag(PartTags.NAV_COLLECTIONS).performClick()
        waitFor(CollectionsTags.LIST)

        assertEquals(1, compose.onAllNodes(hasTestTag(PartTags.NAV_ADD)).fetchSemanticsNodes().size)
        assertEquals(false, exists("collections:new-pill"))
        assertEquals(false, exists("collections:new-row"))
    }

    @Test
    fun insideACollectionPhotosAndNewCollectionAddThere() {
        val cats = runBlocking { lib.collections.create("Cats", null) }
        compose.setContent { lib.App() }
        openCollection(cats.id)

        openMenu()
        compose.onNodeWithTag(AddMenuTags.PHOTOS).performClick()
        assertEquals(listOf<Long?>(cats.id), lib.photoPicks)

        openMenu()
        compose.onNodeWithTag(AddMenuTags.NEW_COLLECTION).performClick()
        waitFor(DialogTags.NAME_FIELD)
        compose.onNodeWithTag(DialogTags.NAME_FIELD).performTextReplacement("Kittens")
        compose.onNodeWithTag(DialogTags.CONFIRM).performClick()
        compose.waitUntil(5_000) {
            runBlocking { lib.collections.observeAll().first() }.any { it.name == "Kittens" }
        }
        val kittens = runBlocking { lib.collections.observeAll().first() }.single { it.name == "Kittens" }
        assertEquals(cats.id, kittens.parentId)
    }

    @Test
    fun atTheDepthCapNewCollectionIsNotOffered() {
        val deepest = runBlocking {
            val a = lib.collections.create("A", null)
            val b = lib.collections.create("B", a.id)
            lib.collections.create("C", b.id)
        }
        compose.setContent { lib.App() }
        compose.waitUntil(5_000) { exists(PartTags.NAV_COLLECTIONS) }
        compose.onNodeWithTag(PartTags.NAV_COLLECTIONS).performClick()
        waitFor(CollectionsTags.LIST)
        // C is nested two levels down: open it from B's screen.
        val b = runBlocking { lib.collections.observeAll().first() }.single { it.name == "B" }
        compose.onNodeWithTag(CollectionsTags.toggle(b.parentId!!)).performClick()
        waitFor(CollectionsTags.row(b.id))
        compose.onNodeWithTag(CollectionsTags.row(b.id)).performClick()
        waitFor(DetailTags.child(deepest.id))
        compose.onNodeWithTag(DetailTags.child(deepest.id)).performClick()
        compose.waitUntil(5_000) { exists(DetailTags.GRID) && !exists(DetailTags.child(deepest.id)) }

        openMenu()
        assertEquals(true, exists(AddMenuTags.PHOTOS))
        assertEquals(false, exists(AddMenuTags.NEW_COLLECTION))
    }
}
