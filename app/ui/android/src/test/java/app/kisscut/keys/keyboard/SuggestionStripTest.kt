package app.kisscut.keys.keyboard

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SuggestionStripTest {
    @Test
    fun bestInTheMiddleWithTheOthersAround() {
        assertEquals(
            listOf(
                StripSlot("tomato", "tomato", SlotKind.ALT),
                StripSlot("tomorrow", "tomorrow", SlotKind.BEST),
                StripSlot("tom", "tom", SlotKind.ALT),
            ),
            stripSlots("tomo", listOf("tomorrow", "tomato", "tom"), fix = null),
        )
        assertEquals(listOf(null, StripSlot("hi", "hi", SlotKind.BEST), null), stripSlots("hi", listOf("hi"), null))
    }

    @Test
    fun nextWordGuessesSitLikeSuggestions() {
        assertEquals(
            listOf(
                StripSlot("God", "God", SlotKind.ALT),
                StripSlot("you", "you", SlotKind.BEST),
                StripSlot("goodness", "goodness", SlotKind.ALT),
            ),
            nextWordSlots(listOf("you", "God", "goodness")),
        )
        assertTrue(nextWordSlots(emptyList()).isEmpty(), "no guesses: the toolbar or a blank row")
    }

    @Test
    fun aComingFixSitsInTheMiddleWithTheTypedWordToKeep() {
        assertEquals(
            listOf(
                StripSlot("“teh”", "teh", SlotKind.KEEP),
                StripSlot("the", "the", SlotKind.FIX),
                StripSlot("ten", "ten", SlotKind.ALT),
            ),
            stripSlots("teh", listOf("the", "ten", "Tehran"), fix = "the"),
        )
        assertEquals(null, stripSlots("dont", listOf("don't"), fix = "don't")[2], "nothing else to offer")
    }

    @Test
    fun nothingToShowBetweenWordsOrWithoutSuggestions() {
        assertTrue(stripSlots("", listOf("the"), null).isEmpty())
        assertTrue(stripSlots("xqz", emptyList(), null).isEmpty())
    }

    @Test
    fun theChipGoesInTheToolbarOrAloneInTheStripAndWordsKeepPriority() {
        assertEquals(ChipPlace.TOOLBAR, chipPlace(hasChip = true, hasSlots = false, toolbar = true))
        assertEquals(ChipPlace.STRIP, chipPlace(hasChip = true, hasSlots = false, toolbar = false))
        assertEquals(ChipPlace.HIDDEN, chipPlace(hasChip = true, hasSlots = true, toolbar = true))
        assertEquals(ChipPlace.HIDDEN, chipPlace(hasChip = true, hasSlots = true, toolbar = false))
        assertEquals(ChipPlace.HIDDEN, chipPlace(hasChip = false, hasSlots = false, toolbar = true))
        assertEquals(ChipPlace.HIDDEN, chipPlace(hasChip = false, hasSlots = false, toolbar = false))
    }
}
