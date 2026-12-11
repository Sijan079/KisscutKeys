package app.kisscut.keys.keyboard

import app.kisscut.keys.common.LibraryBackend
import app.kisscut.keys.shared.core.KeyboardTab
import app.kisscut.keys.shared.core.StickerKind
import app.kisscut.keys.shared.core.filterKind
import app.kisscut.keys.shared.core.keyboardChips
import app.kisscut.keys.shared.core.keyboardTabs
import app.kisscut.keys.shared.core.opensLevel
import app.kisscut.keys.shared.core.startTab
import app.kisscut.keys.shared.core.validOpenLevel
import app.kisscut.keys.shared.db.Sticker
import app.kisscut.keys.shared.db.StickerCollection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/** Everything the sticker panel shows. One immutable state, like the app's screens. */
data class KeyboardUiState(
    val loaded: Boolean = false,
    /** No stickers anywhere: the panel shows the "open the app" message. */
    val libraryEmpty: Boolean = false,
    val tabs: List<KeyboardTab> = listOf(KeyboardTab.Recents, KeyboardTab.Favorites),
    val tab: KeyboardTab = KeyboardTab.Recents,
    /** A folder opened from a chip (it has subfolders); null is the tab's own level. Shown as the back chip. */
    val open: StickerCollection? = null,
    /** Subcollections of [open], or of the selected collection tab; empty (and no [open]) hides the chip row. */
    val chips: List<StickerCollection> = emptyList(),
    /** The [chips] that have subfolders of their own: tapping one opens it. */
    val opens: Set<Long> = emptySet(),
    /** Selected chip; null is "All" (all of [open], or the whole tab). */
    val chip: Long? = null,
    val kind: StickerKind = StickerKind.ALL,
    val stickers: List<Sticker> = emptyList(),
    /** Collection names by id, for content descriptions. */
    val collectionNames: Map<Long, String> = emptyMap(),
    /** Category shown on the Emoji tab. */
    val emojiCategory: EmojiCategory = EmojiCategory.SMILEYS,
)

/** Sticker search in the keyboard (docs/KEYBOARD.md, Sticker search): closed, or open with what was typed. */
data class KeyboardSearchState(
    val open: Boolean = false,
    val query: String = "",
    /** Recents while [query] is blank, else the matches. */
    val stickers: List<Sticker> = emptyList(),
    /** Results for the current [query] have arrived (so an empty list means no matches). */
    val loaded: Boolean = false,
)

private data class Choice(
    val tab: KeyboardTab?,
    val chip: Long?,
    val open: Long? = null,
    val kind: StickerKind,
    val emoji: EmojiCategory = EmojiCategory.SMILEYS,
)

private data class Library(
    val collections: List<StickerCollection>,
    val tabs: List<KeyboardTab>,
    val start: KeyboardTab,
    val empty: Boolean,
)

/**
 * State for the keyboard panel. Not an AndroidX ViewModel: the IME service owns [scope] and cancels it
 * in onDestroy. The tab is picked once data arrives (Recents if used before, else the first non-empty tab)
 * and then kept until the user changes it or the collection disappears.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KeyboardModel(private val backend: LibraryBackend, scope: CoroutineScope) {
    private val choice = MutableStateFlow(Choice(tab = null, chip = null, kind = StickerKind.ALL))

    private val library: Flow<Library> = combine(
        backend.observeCollections(),
        backend.observeSummaries(),
        backend.observeRecents(),
        backend.observeFavorites(),
        backend.observeUnsorted(),
    ) { collections, summaries, recents, favorites, unsorted ->
        val tabs = keyboardTabs(collections, hasUnsorted = unsorted.isNotEmpty())
        val start = startTab(tabs) { tab ->
            when (tab) {
                KeyboardTab.Emoji -> false
                KeyboardTab.Recents -> recents.isNotEmpty()
                KeyboardTab.Favorites -> favorites.isNotEmpty()
                KeyboardTab.Unsorted -> unsorted.isNotEmpty()
                is KeyboardTab.Collection -> (summaries[tab.id]?.totalCount ?: 0) > 0
            }
        }
        val total = unsorted.size + summaries.values.filter { it.depth == 1 }.sumOf { it.totalCount }
        Library(collections, tabs, start, empty = total == 0)
    }

    val state: StateFlow<KeyboardUiState> = combine(library, choice) { lib, c -> lib to c }
        .flatMapLatest { (lib, c) ->
            // A chosen tab that no longer exists (collection deleted or renamed) falls back to the start tab.
            val tab = c.tab?.let { chosen -> lib.tabs.firstOrNull { it.sameAs(chosen) } } ?: lib.start
            val open = validOpenLevel(lib.collections, tab, c.open)
            val chips = keyboardChips(lib.collections, tab, open)
            val chip = c.chip?.takeIf { id -> chips.any { it.id == id } }
            source(tab, chip ?: open).map { list ->
                KeyboardUiState(
                    loaded = true,
                    libraryEmpty = lib.empty,
                    tabs = lib.tabs,
                    tab = tab,
                    open = open?.let { id -> lib.collections.first { it.id == id } },
                    chips = chips,
                    opens = chips.filter { opensLevel(lib.collections, it.id) }.mapTo(mutableSetOf()) { it.id },
                    chip = chip,
                    kind = c.kind,
                    stickers = list.filterKind(c.kind),
                    collectionNames = lib.collections.associate { it.id to it.name },
                    emojiCategory = c.emoji,
                )
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, KeyboardUiState())

    /** Null while search is closed; else what was typed. */
    private val query = MutableStateFlow<String?>(null)
    private var lastResults: List<Sticker> = emptyList()

    /** The last query had no matches: "No stickers" stays up while the next one loads, instead of blinking. */
    private var lastNoMatch = false

    val search: StateFlow<KeyboardSearchState> = query
        .flatMapLatest { q ->
            if (q == null) return@flatMapLatest flowOf(KeyboardSearchState())
            // Until the new results arrive, the last ones stay up, so the row does not blink at each key.
            (if (q.isBlank()) backend.observeRecents() else backend.search(q))
                .map { found ->
                    lastResults = found
                    lastNoMatch = found.isEmpty() && q.isNotBlank()
                    KeyboardSearchState(open = true, query = q, stickers = found, loaded = true)
                }
                .onStart {
                    emit(KeyboardSearchState(open = true, query = q, stickers = lastResults, loaded = lastNoMatch))
                }
        }
        .stateIn(scope, SharingStarted.Eagerly, KeyboardSearchState())

    fun openSearch() {
        lastResults = emptyList()
        lastNoMatch = false
        query.value = ""
    }

    fun closeSearch() {
        query.value = null
    }

    /** Adds [text] to the search; at most [MAX_QUERY] characters. Nothing happens while search is closed. */
    fun typeInSearch(text: String) {
        val q = query.value ?: return
        query.value = (q + text).take(MAX_QUERY)
    }

    /** Deletes the last character typed (a whole emoji or surrogate pair at once). */
    fun backspaceInSearch() {
        val q = query.value ?: return
        if (q.isEmpty()) return
        val cut = if (q.length >= 2 && q[q.length - 1].isLowSurrogate() && q[q.length - 2].isHighSurrogate()) 2 else 1
        query.value = q.dropLast(cut)
    }

    fun selectTab(tab: KeyboardTab) {
        choice.value = choice.value.copy(tab = tab, chip = null, open = null)
    }

    /** null selects "All". A chip with subfolders opens its level instead, on its "All". */
    fun selectChip(id: Long?) {
        val c = choice.value.copy(tab = choice.value.tab ?: state.value.tab)
        choice.value = if (id != null && id in state.value.opens) c.copy(open = id, chip = null) else c.copy(chip = id)
    }

    /** Back chip: up one level, with the folder just left selected so the grid stays the same. */
    fun leaveLevel() {
        val s = state.value
        val open = s.open ?: return
        val tabId = (s.tab as? KeyboardTab.Collection)?.id
        val above = open.parentId?.takeIf { it != tabId }
        choice.value = choice.value.copy(tab = choice.value.tab ?: s.tab, open = above, chip = open.id)
    }

    fun selectKind(kind: StickerKind) {
        choice.value = choice.value.copy(tab = choice.value.tab ?: state.value.tab, kind = kind)
    }

    /** Keeps the Emoji tab and shows [category]. */
    fun selectEmojiCategory(category: EmojiCategory) {
        choice.value = choice.value.copy(tab = KeyboardTab.Emoji, emoji = category)
    }

    private fun source(tab: KeyboardTab, chip: Long?): Flow<List<Sticker>> = when (tab) {
        KeyboardTab.Emoji -> flowOf(emptyList())
        KeyboardTab.Recents -> backend.observeRecents()
        KeyboardTab.Favorites -> backend.observeFavorites()
        KeyboardTab.Unsorted -> backend.observeUnsorted()
        is KeyboardTab.Collection -> backend.observeInTree(chip ?: tab.id)
    }

    /** Collection tabs match by id, so a rename keeps the selection. */
    private fun KeyboardTab.sameAs(other: KeyboardTab) =
        if (this is KeyboardTab.Collection && other is KeyboardTab.Collection) id == other.id else this == other

    private companion object {
        const val MAX_QUERY = 40
    }
}
