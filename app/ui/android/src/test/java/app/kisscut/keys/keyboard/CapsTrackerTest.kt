package app.kisscut.keys.keyboard

import android.text.InputType
import app.kisscut.keys.shared.core.words.Edit
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CapsTrackerTest {
    private val sentences = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    private val words = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
    private val characters = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS

    private fun after(text: String) = CapsTracker().apply {
        atStart()
        applied(listOf(Edit.Commit(text)))
    }

    @Test
    fun sentencesStartWithACapital() {
        val expected = mapOf(
            "" to true, "h" to false, "hi" to false, "hi " to false, "hi." to false, "hi. " to true, "hi!  " to true,
            "hi? \"" to true, "hi.\" " to true, "(hi.) " to true, "hi, " to false, "hi\n" to true, "hi\n  " to true,
            "e.g. " to false, "wait... " to false, "3.5 " to false, "don't " to false, "\"" to true, "hi. a" to false,
        )
        for ((text, capital) in expected) assertEquals(capital, after(text).wanted(sentences), "after <$text>")
    }

    @Test
    fun otherFieldsFollowTheirOwnRule() {
        assertEquals(true, after("hi ").wanted(words))
        assertEquals(false, after("hi").wanted(words))
        assertEquals(true, after("hi").wanted(characters))
        assertEquals(false, after("hi. ").wanted(InputType.TYPE_CLASS_TEXT))
        // Neither needs to know what is before the cursor.
        assertEquals(true, CapsTracker().wanted(characters))
        assertEquals(false, CapsTracker().wanted(InputType.TYPE_CLASS_TEXT))
    }

    @Test
    fun theWordBeingTypedIsReplacedWholeAndDeletingItGoesBack() {
        val caps = after("hi. ")
        caps.applied(listOf(Edit.Compose("Y")))
        caps.applied(listOf(Edit.Compose("Yo")))
        assertEquals(false, caps.wanted(sentences))
        caps.applied(listOf(Edit.Compose("Y")))
        caps.applied(listOf(Edit.Compose("")))
        assertEquals(true, caps.wanted(sentences))
        caps.applied(listOf(Edit.Compose("Yo")))
        caps.applied(listOf(Edit.Commit("Yo. ")))
        assertEquals(true, caps.wanted(sentences))
    }

    @Test
    fun anUnknownPlaceAsksUntilOurOwnTextSettlesIt() {
        val caps = after("hi. ")
        caps.applied(listOf(Edit.DeleteKey))
        assertNull(caps.wanted(sentences))
        caps.applied(listOf(Edit.Commit(" ")))
        assertNull(caps.wanted(sentences), "a space alone doesn't say what is before it")
        caps.applied(listOf(Edit.Compose("a")))
        assertEquals(false, caps.wanted(sentences))
        // Deleting that letter again goes back to not knowing.
        caps.applied(listOf(Edit.Compose("")))
        assertNull(caps.wanted(sentences))
        caps.applied(listOf(Edit.Commit("\n")))
        assertEquals(true, caps.wanted(sentences))
        caps.forget()
        assertFalse(caps.known)
    }
}
