package app.kisscut.keys.keyboard

import app.kisscut.keys.common.FakeLibraryBackend
import app.kisscut.keys.shared.core.KeyboardTab
import app.kisscut.keys.shared.core.StickerKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class KeyboardModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val backend = FakeLibraryBackend().apply {
        addCollection(1, "Reactions", null)
        addCollection(2, "Work", null)
        addCollection(3, "Memes", 1)
        addCollection(4, "Cats", 1)
        addSticker(10, collectionId = 1)
        addSticker(11, collectionId = 3, animated = true)
        addSticker(12, collectionId = 4)
        addSticker(13, collectionId = 2, favorite = true)
    }

    private fun TestScope.model(): Pair<KeyboardModel, () -> Unit> {
        val scope = TestScope(dispatcher)
        val m = KeyboardModel(backend, scope)
        advanceUntilIdle()
        return m to { scope.cancel() }
    }

    private val KeyboardModel.s get() = state.value

    @Test
    fun emptyLibraryIsFlagged() = runTest(dispatcher) {
        val (m, stop) = model().also { backend.stickers.value = emptyList(); advanceUntilIdle() }
        assertTrue(m.s.loaded)
        assertTrue(m.s.libraryEmpty)
        stop()
    }

    @Test
    fun startsOnFirstNonEmptyTabWhenNothingWasUsed() = runTest(dispatcher) {
        val (m, stop) = model()
        // Recents is empty; Favorites has sticker 13.
        assertEquals(KeyboardTab.Favorites, m.s.tab)
        assertEquals(listOf(13L), m.s.stickers.map { it.id })
        assertFalse(m.s.libraryEmpty)
        stop()
    }

    @Test
    fun startsOnRecentsOnceSomethingWasSent() = runTest(dispatcher) {
        backend.stickers.value = backend.stickers.value.map { if (it.id == 12L) it.copy(lastUsedAt = 5) else it }
        val (m, stop) = model()
        assertEquals(KeyboardTab.Recents, m.s.tab)
        assertEquals(listOf(12L), m.s.stickers.map { it.id })
        stop()
    }

    @Test
    fun collectionTabShowsWholeTreeAndChipsNarrowIt() = runTest(dispatcher) {
        val (m, stop) = model()
        m.selectTab(KeyboardTab.Collection(1, "Reactions"))
        advanceUntilIdle()
        assertEquals(listOf(3L, 4L), m.s.chips.map { it.id })
        assertNull(m.s.chip)
        assertEquals(setOf(10L, 11L, 12L), m.s.stickers.map { it.id }.toSet())

        m.selectChip(4)
        advanceUntilIdle()
        assertEquals(4L, m.s.chip)
        assertEquals(listOf(12L), m.s.stickers.map { it.id })

        m.selectChip(null)
        advanceUntilIdle()
        assertEquals(3, m.s.stickers.size)
        stop()
    }

    @Test
    fun aChipWithSubfoldersOpensItsLevelAndBackGoesUp() = runTest(dispatcher) {
        backend.addCollection(5, "Classics", 3)
        backend.addSticker(14, collectionId = 5)
        val (m, stop) = model()
        m.selectTab(KeyboardTab.Collection(1, "Reactions"))
        advanceUntilIdle()
        assertEquals(setOf(3L), m.s.opens)

        m.selectChip(3)
        advanceUntilIdle()
        assertEquals(3L, m.s.open?.id)
        assertEquals(listOf(5L), m.s.chips.map { it.id })
        assertNull(m.s.chip)
        assertEquals(setOf(11L, 14L), m.s.stickers.map { it.id }.toSet())

        m.selectChip(5)
        advanceUntilIdle()
        assertEquals(listOf(14L), m.s.stickers.map { it.id })

        // Back: the tab's level, with the folder just left still selected.
        m.leaveLevel()
        advanceUntilIdle()
        assertNull(m.s.open)
        assertEquals(listOf(3L, 4L), m.s.chips.map { it.id })
        assertEquals(3L, m.s.chip)
        assertEquals(setOf(11L, 14L), m.s.stickers.map { it.id }.toSet())
        stop()
    }

    @Test
    fun anOpenFolderThatLosesItsSubfoldersOrTheTabClosesIt() = runTest(dispatcher) {
        backend.addCollection(5, "Classics", 3)
        val (m, stop) = model()
        m.selectTab(KeyboardTab.Collection(1, "Reactions"))
        advanceUntilIdle()
        m.selectChip(3)
        advanceUntilIdle()
        assertEquals(3L, m.s.open?.id)

        backend.collections.value = backend.collections.value.filter { it.id != 5L }
        advanceUntilIdle()
        assertNull(m.s.open)
        assertEquals(listOf(3L, 4L), m.s.chips.map { it.id })

        backend.addCollection(5, "Classics", 3)
        advanceUntilIdle()
        m.selectChip(3)
        advanceUntilIdle()
        assertEquals(3L, m.s.open?.id)
        m.selectTab(KeyboardTab.Collection(2, "Work"))
        m.selectTab(KeyboardTab.Collection(1, "Reactions"))
        advanceUntilIdle()
        assertNull(m.s.open)
        stop()
    }

    @Test
    fun kindFilterKeepsOnlyThatKind() = runTest(dispatcher) {
        val (m, stop) = model()
        m.selectTab(KeyboardTab.Collection(1, "Reactions"))
        m.selectKind(StickerKind.ANIMATED)
        advanceUntilIdle()
        assertEquals(listOf(11L), m.s.stickers.map { it.id })
        m.selectKind(StickerKind.STATIC)
        advanceUntilIdle()
        assertEquals(setOf(10L, 12L), m.s.stickers.map { it.id }.toSet())
        stop()
    }

    @Test
    fun switchingTabsClearsTheChip() = runTest(dispatcher) {
        val (m, stop) = model()
        m.selectTab(KeyboardTab.Collection(1, "Reactions"))
        m.selectChip(3)
        m.selectTab(KeyboardTab.Collection(2, "Work"))
        advanceUntilIdle()
        assertTrue(m.s.chips.isEmpty())
        assertNull(m.s.chip)
        assertEquals(listOf(13L), m.s.stickers.map { it.id })
        stop()
    }

    @Test
    fun unsortedTabAppearsOnlyWithUnsortedStickers() = runTest(dispatcher) {
        val (m, stop) = model()
        assertFalse(KeyboardTab.Unsorted in m.s.tabs)
        backend.addSticker(20, collectionId = null)
        advanceUntilIdle()
        assertEquals(KeyboardTab.Unsorted, m.s.tabs.last())
        m.selectTab(KeyboardTab.Unsorted)
        advanceUntilIdle()
        assertEquals(listOf(20L), m.s.stickers.map { it.id })
        stop()
    }

    @Test
    fun deletedCollectionFallsBackToStartTab() = runTest(dispatcher) {
        val (m, stop) = model()
        m.selectTab(KeyboardTab.Collection(2, "Work"))
        advanceUntilIdle()
        backend.collections.value = backend.collections.value.filter { it.id != 2L }
        backend.stickers.value = backend.stickers.value.filter { it.id != 13L }
        advanceUntilIdle()
        // No favorites or recents left: first non-empty tab is Reactions.
        assertEquals(KeyboardTab.Collection(1, "Reactions"), m.s.tab)
        stop()
    }

    @Test
    fun renamedCollectionKeepsSelection() = runTest(dispatcher) {
        val (m, stop) = model()
        m.selectTab(KeyboardTab.Collection(2, "Work"))
        advanceUntilIdle()
        backend.renameCollection(2, "Office")
        advanceUntilIdle()
        assertEquals(KeyboardTab.Collection(2, "Office"), m.s.tab)
        stop()
    }

    @Test
    fun emojiTabComesFirstShowsNoStickersAndKeepsItsCategory() = runTest(dispatcher) {
        val (m, stop) = model()
        assertEquals(KeyboardTab.Emoji, m.s.tabs.first())
        m.selectTab(KeyboardTab.Emoji)
        advanceUntilIdle()
        assertEquals(KeyboardTab.Emoji, m.s.tab)
        assertTrue(m.s.stickers.isEmpty())
        assertEquals(EmojiCategory.SMILEYS, m.s.emojiCategory)
        m.selectEmojiCategory(EmojiCategory.FOOD)
        advanceUntilIdle()
        assertEquals(KeyboardTab.Emoji, m.s.tab)
        assertEquals(EmojiCategory.FOOD, m.s.emojiCategory)
        // Back on stickers and again on Emoji: the category is remembered while the keyboard runs.
        m.selectTab(KeyboardTab.Favorites)
        m.selectTab(KeyboardTab.Emoji)
        advanceUntilIdle()
        assertEquals(EmojiCategory.FOOD, m.s.emojiCategory)
        stop()
    }

    @Test
    fun searchIsClosedUntilOpenedAndShowsRecentsBeforeTyping() = runTest(dispatcher) {
        backend.stickers.value = backend.stickers.value.map { if (it.id == 12L) it.copy(lastUsedAt = 5) else it }
        val (m, stop) = model()
        assertFalse(m.search.value.open)
        m.typeInSearch("c")
        advanceUntilIdle()
        assertFalse(m.search.value.open, "typing while closed does nothing")

        m.openSearch()
        advanceUntilIdle()
        assertTrue(m.search.value.open)
        assertEquals("", m.search.value.query)
        assertEquals(listOf(12L), m.search.value.stickers.map { it.id })
        stop()
    }

    @Test
    fun searchFindsByTagWordAndCollectionNameAndBackspaceEdits() = runTest(dispatcher) {
        backend.tags.value = mapOf(10L to listOf("thumbs up"), 13L to listOf("cat"))
        val (m, stop) = model()
        m.openSearch()
        "up".forEach { m.typeInSearch(it.toString()) }
        advanceUntilIdle()
        assertEquals("up", m.search.value.query)
        assertEquals(listOf(10L), m.search.value.stickers.map { it.id })

        m.backspaceInSearch()
        m.backspaceInSearch()
        "ca".forEach { m.typeInSearch(it.toString()) }
        advanceUntilIdle()
        // Tag "cat" on 13, and sticker 12 sits in the collection "Cats".
        assertEquals(setOf(12L, 13L), m.search.value.stickers.map { it.id }.toSet())

        m.typeInSearch("q")
        advanceUntilIdle()
        assertTrue(m.search.value.loaded)
        assertTrue(m.search.value.stickers.isEmpty())
        stop()
    }

    @Test
    fun closingSearchForgetsTheQuery() = runTest(dispatcher) {
        val (m, stop) = model()
        m.openSearch()
        m.typeInSearch("cats")
        advanceUntilIdle()
        m.closeSearch()
        advanceUntilIdle()
        assertEquals(KeyboardSearchState(), m.search.value)
        m.openSearch()
        advanceUntilIdle()
        assertEquals("", m.search.value.query)
        stop()
    }

    @Test
    fun searchQueryIsCappedAndBackspaceTakesAWholeEmoji() = runTest(dispatcher) {
        val (m, stop) = model()
        m.openSearch()
        repeat(50) { m.typeInSearch("a") }
        advanceUntilIdle()
        assertEquals(40, m.search.value.query.length)

        m.closeSearch()
        m.openSearch()
        m.typeInSearch("a\uD83D\uDE00")
        m.backspaceInSearch()
        advanceUntilIdle()
        assertEquals("a", m.search.value.query)
        m.backspaceInSearch()
        m.backspaceInSearch()
        advanceUntilIdle()
        assertEquals("", m.search.value.query)
        stop()
    }
}
