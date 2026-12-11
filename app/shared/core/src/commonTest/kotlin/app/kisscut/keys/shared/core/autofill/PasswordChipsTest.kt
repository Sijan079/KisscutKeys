package app.kisscut.keys.shared.core.autofill

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PasswordChipsTest {
    /** A stand-in chip: the real one is sealed, so tests only need it to be told apart and pinned or not. */
    private data class Chip(val name: String, val pinned: Boolean = false)

    private val chips = PasswordChips<Chip>()

    private fun answer(ticket: Long, vararg given: Chip) = chips.answered(ticket, given.toList()) { it.pinned }

    @Test
    fun nothingShowsBeforeAnAnswer() {
        assertFalse(chips.isShowing)
        chips.asked()
        assertFalse(chips.isShowing)
        assertTrue(chips.scrolling.isEmpty())
        assertTrue(chips.pinned.isEmpty())
    }

    @Test
    fun anAnswerShowsInTheOrderGiven() {
        val ticket = chips.asked()
        assertTrue(answer(ticket, Chip("b"), Chip("a"), Chip("c")))
        assertTrue(chips.isShowing)
        assertEquals(listOf("b", "a", "c"), chips.scrolling.map { it.name })
        assertTrue(chips.pinned.isEmpty())
    }

    @Test
    fun pinnedAndUnpinnedSplitKeepingTheirOrder() {
        val ticket = chips.asked()
        answer(ticket, Chip("one"), Chip("pin1", pinned = true), Chip("two"), Chip("pin2", pinned = true))
        assertEquals(listOf("one", "two"), chips.scrolling.map { it.name })
        assertEquals(listOf("pin1", "pin2"), chips.pinned.map { it.name })
    }

    @Test
    fun onlyPinnedStillShows() {
        val ticket = chips.asked()
        answer(ticket, Chip("all", pinned = true))
        assertTrue(chips.isShowing)
        assertTrue(chips.scrolling.isEmpty())
        assertEquals(listOf("all"), chips.pinned.map { it.name })
    }

    @Test
    fun aStaleAnswerIsIgnored() {
        val old = chips.asked()
        val new = chips.asked()
        assertTrue(new > old)
        assertFalse(answer(old, Chip("old field")))
        assertFalse(chips.isShowing)
        answer(new, Chip("new field"))
        assertFalse(answer(old, Chip("old field")), "a late old answer never replaces the new one")
        assertEquals(listOf("new field"), chips.scrolling.map { it.name })
    }

    @Test
    fun aNewRequestClearsTheChips() {
        answer(chips.asked(), Chip("a"), Chip("p", pinned = true))
        chips.asked()
        assertFalse(chips.isShowing)
    }

    @Test
    fun anEmptyAnswerClears() {
        val ticket = chips.asked()
        answer(ticket, Chip("a"), Chip("p", pinned = true))
        assertTrue(answer(ticket))
        assertFalse(chips.isShowing)
    }

    @Test
    fun aNewerAnswerForTheSameTicketReplacesTheChips() {
        val ticket = chips.asked()
        answer(ticket, Chip("a"), Chip("b"))
        answer(ticket, Chip("c", pinned = true))
        assertTrue(chips.scrolling.isEmpty())
        assertEquals(listOf("c"), chips.pinned.map { it.name })
    }

    @Test
    fun theFieldEndingClearsAndIgnoresLateAnswers() {
        val ticket = chips.asked()
        answer(ticket, Chip("a"))
        chips.fieldEnded()
        assertFalse(chips.isShowing)
        assertFalse(answer(ticket, Chip("late")))
        assertFalse(chips.isShowing)
    }

    @Test
    fun theFieldEndingBeforeAnyAnswerIgnoresIt() {
        val ticket = chips.asked()
        chips.fieldEnded()
        assertFalse(answer(ticket, Chip("late")))
        assertFalse(chips.isShowing)
    }
}
