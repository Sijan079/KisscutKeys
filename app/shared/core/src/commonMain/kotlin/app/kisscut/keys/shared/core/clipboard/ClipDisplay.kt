package app.kisscut.keys.shared.core.clipboard

/**
 * Whether the open field is empty, for the clipboard chip (docs/KEYBOARD.md, Clipboard history). [selStart] and
 * [selEnd] are the cursor as the field last reported it (-1 when unknown). [before] and [after] read at most one
 * character on each side of the cursor (`getTextBeforeCursor(1)`, `getTextAfterCursor(1)`); they run only when the
 * cursor alone can't tell, and nothing read is kept. A selection, a cursor past the start, text on either side or a
 * read the field can't answer (null) all mean "not empty", so the chip never covers a draft.
 */
fun fieldIsEmpty(selStart: Int, selEnd: Int, before: () -> CharSequence?, after: () -> CharSequence?): Boolean {
    if (!fieldMayBeEmpty(selStart, selEnd)) return false
    if (before()?.isEmpty() != true) return false
    return after()?.isEmpty() == true
}

/** Whether the cursor leaves it open that the field is empty, so it has to be read ([fieldIsEmpty]). */
fun fieldMayBeEmpty(selStart: Int, selEnd: Int): Boolean = selStart == selEnd && selStart <= 0

/**
 * The copy's text as one line for the chip and the panel: whitespace runs (new lines included) become one space,
 * ends trimmed, and only the first [maxChars] characters are looked at, so a huge copy never slows the layout.
 */
fun clipPreview(text: String, maxChars: Int = PREVIEW_CHARS): String =
    text.take(maxChars).trim().replace(WHITESPACE, " ")

/** The copy's age in whole minutes for the panel ("1m", "18m"): at least 1, at most 60 (copies last an hour). */
fun clipAgeMinutes(copiedAt: Long, now: Long): Int =
    ((now - copiedAt) / MINUTE_MS).toInt().coerceIn(1, (ClipboardHistory.MAX_AGE_MS / MINUTE_MS).toInt())

/** Two lines of panel text at most; more is cut off on screen anyway. */
private const val PREVIEW_CHARS = 200
private const val MINUTE_MS = 60_000L
private val WHITESPACE = Regex("\\s+")
