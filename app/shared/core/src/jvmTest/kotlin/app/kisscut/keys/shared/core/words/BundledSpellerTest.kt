package app.kisscut.keys.shared.core.words

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The engine over the real shipped list: everyday typos are fixed, real words are left alone. */
class BundledSpellerTest {
    private val dir = File("../../ui/android/src/main/assets/words")
    private val lists = listOf(
        WordList.parse(File(dir, "en_US.txt").readText(), File(dir, "en_US_fixes.txt").readText()),
    )
    private val speller = Speller(lists)
    private val withPairs = Speller(lists, WordPairs.parse(File(dir, "en_US_pairs.txt").readText()))

    @Test
    fun fixesEverydayTypos() {
        val expected = mapOf(
            "teh" to "the", "dont" to "don't", "im" to "I'm", "i" to "I", "recieve" to "receive",
            "becuase" to "because", "tomorow" to "tomorrow", "alot" to "a lot", "wierd" to "weird",
            "wlrld" to "world", "wlrdld" to "world",
            "thx" to null, "lol" to null, "idk" to null, "brb" to null, "haha" to null,
        )
        for ((typed, fix) in expected) assertEquals(fix, speller.autocorrect(typed), typed)
    }

    @Test
    fun leavesRealWordsAlone() {
        for (w in listOf("form", "cant", "lets", "ill", "hid", "us", "bot", "nut", "were", "its", "your", "then")) {
            assertNull(speller.autocorrect(w), w)
        }
    }

    @Test
    fun suggestsCompletionsForAPrefix() {
        assertTrue("tomorrow" in speller.suggest("tomo"), speller.suggest("tomo").toString())
        assertTrue("because" in speller.suggest("beca"), speller.suggest("beca").toString())
    }

    @Test
    fun theWordBeforeSettlesCloseCalls() {
        for ((previous, typed, fix) in listOf(Triple("thank", "tou", "you"), Triple("the", "doot", "door"))) {
            assertNull(speller.autocorrect(typed), typed)
            assertEquals(fix, withPairs.autocorrect(typed, previous = previous), "$previous $typed")
        }
        assertEquals("now", withPairs.suggest("noe", previous = "right").first())
        assertEquals("world", withPairs.autocorrect("wlrdld", previous = "hello"))
    }

    @Test
    fun theWordBeforeCanOutrankARareTypedWord() {
        for ((previous, typed, best) in listOf(Triple("see", "yo", "you"), Triple("thank", "yo", "you"))) {
            val got = withPairs.suggest(typed, previous = previous)
            assertEquals(best, got.first(), "$previous $typed: $got")
            assertEquals(typed, got[1], "the typed word stays offered, in the left slot: $got")
        }
        for ((previous, typed) in listOf("the" to "form", null to "hello", "i" to "love", "you" to "are")) {
            assertEquals(typed, withPairs.suggest(typed, previous = previous).first(), "$previous $typed")
        }
    }

    @Test
    fun theWordBeforeCompletesFromTheFirstLetter() {
        assertEquals("you", withPairs.suggest("y", previous = "thank").first())
        assertEquals("to", withPairs.suggest("t", previous = "going").first())
    }

    @Test
    fun theWordBeforeGuessesTheNextWord() {
        assertEquals("you", withPairs.predict("thank").first())
        assertEquals(3, withPairs.predict("i").size)
        assertTrue(withPairs.predict("i").all { speller.isKnown(it) })
    }

    @Test
    fun lowercaseTypingIsNotOfferedAcronyms() {
        for ((previous, typed) in listOf("i" to "c", "want" to "t", "a" to "b", null to "c")) {
            val got = withPairs.suggest(typed, previous = previous)
            assertTrue(got.none { it.length > 1 && it.none(Char::isLowerCase) }, "$previous $typed: $got")
        }
        assertEquals("CD", speller.suggest("cd").first(), "the same letters may still get capitals")
    }

    @Test
    fun theWordBeforeLeavesRealWordsAndPlainCasesAlone() {
        for ((previous, typed) in listOf("the" to "sane", "i" to "cam", "you" to "cab", "i" to "lobe")) {
            assertNull(withPairs.autocorrect(typed, previous = previous), "$previous $typed")
        }
        for (typed in listOf("teh", "becuase", "recieve", "tomorow")) {
            assertEquals(speller.autocorrect(typed), withPairs.autocorrect(typed, previous = "the"), typed)
        }
    }
}
