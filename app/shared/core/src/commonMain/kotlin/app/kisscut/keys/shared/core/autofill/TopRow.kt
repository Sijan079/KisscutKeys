package app.kisscut.keys.shared.core.autofill

/** What the row above the keys shows (docs/KEYBOARD.md, Top row). */
enum class TopRowContent {
    /** The password manager's chips take the whole row. */
    PASSWORDS,

    /** Word suggestions or next-word guesses. */
    WORDS,

    /** The toolbar, with the clipboard chip between Stickers and the Clipboard button. */
    CLIP_IN_TOOLBAR,

    /** The clipboard chip alone in the row, when the toolbar is off: the chip is a kind of suggestion. */
    CLIP_IN_STRIP,

    /** The toolbar icons. */
    TOOLBAR,

    /** Nothing: an empty row, so the keyboard keeps its height. */
    BLANK,
}

/**
 * The one rule for the top row. [passwords]: password chips are showing; [words]: suggestion or guess slots are
 * showing; [clip]: a clipboard chip is offered; [toolbar]: the toolbar is on; [clipboardOpen]: the clipboard panel
 * is open, which keeps the toolbar (with its title) or a blank row and hides chips and words.
 * Priority: passwords, words, the clipboard chip, the toolbar, blank.
 */
fun topRowContent(
    passwords: Boolean,
    words: Boolean,
    clip: Boolean,
    toolbar: Boolean,
    clipboardOpen: Boolean,
): TopRowContent = when {
    !clipboardOpen && passwords -> TopRowContent.PASSWORDS
    !clipboardOpen && words -> TopRowContent.WORDS
    !clipboardOpen && clip -> if (toolbar) TopRowContent.CLIP_IN_TOOLBAR else TopRowContent.CLIP_IN_STRIP
    toolbar -> TopRowContent.TOOLBAR
    else -> TopRowContent.BLANK
}
