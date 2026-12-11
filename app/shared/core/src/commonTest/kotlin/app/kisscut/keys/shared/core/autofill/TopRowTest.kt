package app.kisscut.keys.shared.core.autofill

import app.kisscut.keys.shared.core.autofill.TopRowContent.BLANK
import app.kisscut.keys.shared.core.autofill.TopRowContent.CLIP_IN_STRIP
import app.kisscut.keys.shared.core.autofill.TopRowContent.CLIP_IN_TOOLBAR
import app.kisscut.keys.shared.core.autofill.TopRowContent.PASSWORDS
import app.kisscut.keys.shared.core.autofill.TopRowContent.TOOLBAR
import app.kisscut.keys.shared.core.autofill.TopRowContent.WORDS
import kotlin.test.Test
import kotlin.test.assertEquals

class TopRowTest {
    private fun row(
        passwords: Boolean = false,
        words: Boolean = false,
        clip: Boolean = false,
        toolbar: Boolean = false,
        clipboardOpen: Boolean = false,
    ) = topRowContent(passwords, words, clip, toolbar, clipboardOpen)

    @Test
    fun passwordChipsTakeTheWholeRowOverEverythingElse() {
        for (words in listOf(false, true)) for (clip in listOf(false, true)) for (toolbar in listOf(false, true)) {
            assertEquals(PASSWORDS, row(passwords = true, words = words, clip = clip, toolbar = toolbar))
        }
    }

    @Test
    fun wordsWinOverTheClipboardChipAndTheToolbar() {
        assertEquals(WORDS, row(words = true, clip = true, toolbar = true))
        assertEquals(WORDS, row(words = true, clip = true, toolbar = false))
        assertEquals(WORDS, row(words = true, toolbar = true))
        assertEquals(WORDS, row(words = true))
    }

    @Test
    fun theClipboardChipGoesInTheToolbarOrAloneInTheRow() {
        assertEquals(CLIP_IN_TOOLBAR, row(clip = true, toolbar = true))
        assertEquals(CLIP_IN_STRIP, row(clip = true, toolbar = false))
    }

    @Test
    fun otherwiseTheToolbarOrABlankRow() {
        assertEquals(TOOLBAR, row(toolbar = true))
        assertEquals(BLANK, row())
    }

    @Test
    fun theOpenClipboardPanelKeepsTheToolbarAndHidesChipsAndWords() {
        assertEquals(TOOLBAR, row(passwords = true, words = true, clip = true, toolbar = true, clipboardOpen = true))
        assertEquals(TOOLBAR, row(clip = true, toolbar = true, clipboardOpen = true))
        assertEquals(TOOLBAR, row(words = true, toolbar = true, clipboardOpen = true))
        assertEquals(BLANK, row(passwords = true, words = true, clip = true, clipboardOpen = true))
    }
}
