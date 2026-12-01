package app.kisscut.keys.shared.core

import app.kisscut.keys.shared.db.StickerCollection

/** One tab in the keyboard's top row (docs/KEYBOARD.md). */
sealed interface KeyboardTab {
    /** System emoji by category (ROADMAP M6). Typed as text; never a start tab. */
    data object Emoji : KeyboardTab
    data object Recents : KeyboardTab
    data object Favorites : KeyboardTab
    data class Collection(val id: Long, val name: String) : KeyboardTab

    /** Only shown while there are unsorted stickers, so they stay reachable. */
    data object Unsorted : KeyboardTab
}

/** Emoji, Recents, Favorites, top-level collections in their order, then Unsorted when [hasUnsorted]. */
fun keyboardTabs(collections: List<StickerCollection>, hasUnsorted: Boolean): List<KeyboardTab> = buildList {
    add(KeyboardTab.Emoji)
    add(KeyboardTab.Recents)
    add(KeyboardTab.Favorites)
    collections.filter { it.parentId == null }
        .sortedWith(compareBy({ it.sortOrder }, { it.id }))
        .forEach { add(KeyboardTab.Collection(it.id, it.name)) }
    if (hasUnsorted) add(KeyboardTab.Unsorted)
}

/**
 * The second chip row: direct subcollections of [open] (a folder opened inside a collection tab), or of
 * the tab itself when [open] is null, in order. Empty for other tabs.
 */
fun keyboardChips(
    collections: List<StickerCollection>,
    tab: KeyboardTab,
    open: Long? = null,
): List<StickerCollection> {
    if (tab !is KeyboardTab.Collection) return emptyList()
    val parent = open ?: tab.id
    return collections.filter { it.parentId == parent }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
}

/** True when [id] has subcollections, so its chip opens a level instead of narrowing the grid. */
fun opensLevel(collections: List<StickerCollection>, id: Long): Boolean = collections.any { it.parentId == id }

/**
 * [open] if it is still a folder below [tab] that has subcollections, else null (the tab's own level).
 * Covers a folder deleted, moved out of the tab, or emptied of subfolders while it was open.
 */
fun validOpenLevel(collections: List<StickerCollection>, tab: KeyboardTab, open: Long?): Long? {
    if (open == null || tab !is KeyboardTab.Collection || !opensLevel(collections, open)) return null
    val byId = collections.associateBy { it.id }
    var parent = byId[open]?.parentId
    val seen = mutableSetOf(open)
    while (parent != null && seen.add(parent)) {
        if (parent == tab.id) return open
        parent = byId[parent]?.parentId
    }
    return null
}

/** Opens on Recents when it has stickers, else the first sticker tab that has any, else Recents. Never Emoji. */
fun startTab(tabs: List<KeyboardTab>, hasStickers: (KeyboardTab) -> Boolean): KeyboardTab =
    tabs.firstOrNull { it != KeyboardTab.Emoji && hasStickers(it) } ?: KeyboardTab.Recents
