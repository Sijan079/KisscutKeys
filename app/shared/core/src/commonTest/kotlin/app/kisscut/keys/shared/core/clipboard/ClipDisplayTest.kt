package app.kisscut.keys.shared.core.clipboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClipDisplayTest {
    private var reads = 0

    private fun read(text: CharSequence?): () -> CharSequence? = {
        reads++
        text
    }

    @Test
    fun aCursorPastTheStartIsNotEmptyWithoutReading() {
        assertFalse(fieldIsEmpty(3, 3, read(""), read("")))
        assertEquals(0, reads)
    }

    @Test
    fun aSelectionIsNotEmptyWithoutReading() {
        assertFalse(fieldIsEmpty(0, 2, read(""), read("")))
        assertEquals(0, reads)
    }

    @Test
    fun aCursorAtTheStartReadsOneCharacterEachSide() {
        assertTrue(fieldIsEmpty(0, 0, read(""), read("")))
        assertEquals(2, reads)
        assertFalse(fieldIsEmpty(0, 0, read(""), read("x")))
    }

    @Test
    fun anUnknownCursorIsCheckedByReading() {
        assertTrue(fieldIsEmpty(-1, -1, read(""), read("")))
        assertFalse(fieldIsEmpty(-1, -1, read("a"), read("")))
    }

    @Test
    fun textBeforeSkipsTheReadAfter() {
        assertFalse(fieldIsEmpty(0, 0, read("a"), read("")))
        assertEquals(1, reads)
    }

    @Test
    fun aFieldThatCannotAnswerIsNotEmpty() {
        assertFalse(fieldIsEmpty(0, 0, read(null), read("")))
        assertFalse(fieldIsEmpty(0, 0, read(""), read(null)))
    }

    @Test
    fun previewIsOneTrimmedLine() {
        assertEquals("one two three", clipPreview("  one\n\ntwo \t three \n"))
    }

    @Test
    fun previewLooksOnlyAtTheStartOfAHugeCopy() {
        assertEquals("a".repeat(200), clipPreview("a".repeat(100_000)))
        assertEquals("ab", clipPreview("abc", maxChars = 2))
    }

    @Test
    fun agesAreWholeMinutesFromOneToSixty() {
        val t = 1_800_000_000_000L
        assertEquals(1, clipAgeMinutes(t, t))
        assertEquals(1, clipAgeMinutes(t, t + 119_999))
        assertEquals(18, clipAgeMinutes(t, t + 18 * 60_000 + 5_000))
        assertEquals(60, clipAgeMinutes(t, t + ClipboardHistory.MAX_AGE_MS))
        assertEquals(60, clipAgeMinutes(t, t + 3 * ClipboardHistory.MAX_AGE_MS))
        assertEquals(1, clipAgeMinutes(t + 10_000, t))
    }
}
