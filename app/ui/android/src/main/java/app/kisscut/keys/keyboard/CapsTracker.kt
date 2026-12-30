package app.kisscut.keys.keyboard

import android.text.InputType
import app.kisscut.keys.shared.core.words.Edit

/**
 * Whether the next letter should be a capital, worked out from this keyboard's own edits (docs/KEYBOARD.md, Typing
 * layout), so the app is not asked, and waited for, on every key. Follows Android's rule (`TextUtils.getCapsMode`).
 * Keeps a few yes or no facts about what comes before the cursor, never the text. Where those are unknown (the
 * cursor moved, a new field, a deletion) [wanted] is null and the keyboard asks the app.
 */
class CapsTracker {
    /** What comes before the cursor. */
    private data class Before(
        /** Nothing but spaces and opening punctuation since the start of the field or line. */
        val lineStart: Boolean = false,
        /** The last sentence ended (closing quotes and brackets may follow). */
        val ended: Boolean = false,
        /** A space comes after that. */
        val space: Boolean = false,
        /** Opening punctuation comes after the space or the line start. */
        val opened: Boolean = false,
        /** The letters right before the cursor, if any, follow a period: another one is an abbreviation ("e.g."). */
        val dotted: Boolean = false,
    )

    private var before: Before? = null

    /** [before] as it was when the word being typed began: each edit of that word replaces it whole. */
    private var beforeWord: Before? = null
    private var inWord = false

    val known: Boolean get() = before != null

    /** Something else changed the text or moved the cursor. */
    fun forget() {
        before = null
        endWord()
    }

    /** The cursor is at the very start of the field. */
    fun atStart() {
        before = Before(lineStart = true)
        endWord()
    }

    /** The app stopped underlining the word being typed; the text is the same. */
    fun endWord() {
        inWord = false
        beforeWord = null
    }

    /** Follow one batch of [edits] sent to the field. */
    fun applied(edits: List<Edit>) {
        for (edit in edits) {
            when (edit) {
                is Edit.Compose -> {
                    if (!inWord) {
                        inWord = true
                        beforeWord = before
                    }
                    before = follow(beforeWord, edit.text)
                    if (edit.text.isEmpty()) endWord()
                }
                is Edit.Commit -> {
                    before = follow(if (inWord) beforeWord else before, edit.text)
                    endWord()
                }
                is Edit.DeleteBefore, Edit.DeleteKey -> forget()
                Edit.FinishComposing -> endWord()
            }
        }
    }

    /** Whether a field of [inputType] wants a capital next, or null when only the app knows. */
    fun wanted(inputType: Int): Boolean? {
        if (inputType and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0) return true
        val sentences = inputType and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
        if (!sentences && inputType and InputType.TYPE_TEXT_FLAG_CAP_WORDS == 0) return false
        val now = before ?: return null
        return now.lineStart || now.space && (!sentences || now.ended)
    }

    private fun follow(start: Before?, text: String): Before? = text.fold(start, ::next)

    private fun next(now: Before?, c: Char): Before? {
        if (c == '\n') return Before(lineStart = true)
        val type = Character.getType(c)
        val quote = c == '"' || c == '\''
        val opening = quote || type == Character.START_PUNCTUATION.toInt()
        val closing = quote || type == Character.END_PUNCTUATION.toInt()
        if (now == null) {
            // From an unknown place only a character that settles it by itself helps.
            return when {
                c == '!' || c == '?' -> Before(ended = true)
                c == ' ' || c == '\t' || c == '.' || opening || closing -> null
                else -> Before()
            }
        }
        val afterGap = now.lineStart || now.space
        return when {
            c == ' ' || c == '\t' -> if (now.opened) Before(space = true) else now.copy(space = true, dotted = false)
            opening && afterGap -> now.copy(opened = true, dotted = false)
            closing && !afterGap -> now.copy(dotted = false)
            c == '.' -> Before(ended = !now.dotted, dotted = true)
            c == '!' || c == '?' -> Before(ended = true)
            c.isLetter() -> Before(dotted = now.dotted)
            else -> Before()
        }
    }
}
