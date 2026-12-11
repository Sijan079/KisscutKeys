package app.kisscut.keys.shared.core.clipboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClipboardHistoryTest {
    private val t0 = 1_800_000_000_000L
    private val hour = ClipboardHistory.MAX_AGE_MS
    private var now = t0
    private val history = ClipboardHistory { now }.apply { fieldEmpty(true) }

    /** A clipboard event; the copy's time defaults to the clock, moved on by 1 ms first so each copy is new. */
    private fun copy(
        text: String?,
        at: Long = ++now,
        sensitive: Boolean = false,
        isText: Boolean = true,
        own: Boolean = false,
    ) = history.copied(text, at, isText = isText, isSensitive = sensitive, isOwnWrite = own)

    private fun texts() = history.offers().map { it.text }

    @Test
    fun aCopyIsOfferedNewestFirst() {
        copy("one")
        now += 1_000
        copy("two", now)
        assertEquals(listOf("two", "one"), texts())
        assertEquals(Clip("two", now, isSensitive = false), history.offers().first())
    }

    @Test
    fun repeatedEventsForOneCopyCountOnce() {
        copy(null, t0)
        copy("hello", t0)
        copy("hello", t0)
        copy(null, t0)
        copy("hello", t0)
        assertEquals(listOf("hello"), texts())
    }

    @Test
    fun onlyARepeatOfTheLastClipIsIgnored() {
        copy("a", t0)
        copy("b", t0)
        assertEquals(listOf("b", "a"), texts())
        copy("b", t0)
        assertEquals(listOf("b", "a"), texts())
        copy("a", t0)
        assertEquals(listOf("a", "b"), texts())
    }

    @Test
    fun aNewCopyWithAnOlderTimestampIsTakenWhenTheClockWasSetBack() {
        now = t0 + 10_000
        copy("before", now)
        now = t0
        copy("after", now)
        assertEquals(listOf("after", "before"), texts())
    }

    @Test
    fun anUnknownTimestampAgesFromWhenTheCopyWasHeard() {
        copy("no time", 0)
        val clip = history.offers().single()
        assertEquals(now, clip.copiedAt)
        copy("no time either", -1)
        assertEquals(listOf("no time either", "no time"), texts())
        now += hour
        assertEquals(2, texts().size)
        now += 2
        assertEquals(emptyList(), history.offers())
    }

    @Test
    fun aFutureTimestampNeitherBlocksLaterCopiesNorOutlivesAnHour() {
        val heard = now
        copy("future", t0 + 5 * hour)
        assertEquals(heard, history.offers().single().copiedAt)
        copy("next")
        assertEquals(listOf("next", "future"), texts())
        now = heard + hour + 1
        assertEquals(listOf("next"), texts())
    }

    @Test
    fun copyingTheSameTextAgainMovesItToTheTop() {
        copy("a")
        copy("b")
        copy("a")
        assertEquals(listOf("a", "b"), texts())
        assertEquals(now, history.offers().first().copiedAt)
    }

    @Test
    fun noClipBlankTextNonTextAndOwnWritesAreIgnored() {
        copy(null)
        copy("")
        copy("  \n")
        copy("image label", isText = false)
        copy(null, isText = false)
        copy("clip-abc.png", own = true)
        assertEquals(emptyList(), history.offers())
        copy("text")
        assertEquals(listOf("text"), texts())
    }

    @Test
    fun ignoredEventsLeaveTheSensitiveCopyAlone() {
        copy("hunter2", sensitive = true)
        copy(null)
        copy("   ")
        copy("clip-abc.png", own = true)
        copy(null, isText = false, own = true)
        assertEquals(listOf("hunter2"), texts())
    }

    @Test
    fun aNewerNonTextCopyEndsTheSensitiveOneButStaysOutOfTheHistory() {
        copy("plain")
        copy("hunter2", sensitive = true)
        copy(null, isText = false)
        assertEquals(listOf("plain"), texts())
    }

    @Test
    fun aClockSetBackAddsAtMostOneHour() {
        now = t0 + 10 * hour
        copy("a", now)
        copy("hunter2", now + 1, sensitive = true)
        now = t0
        assertEquals(listOf(t0, t0), history.offers().map { it.copiedAt })
        now = t0 + hour
        assertEquals(listOf("hunter2", "a"), texts())
        now += 1
        assertEquals(emptyList(), history.offers())
    }

    @Test
    fun copiesExpireAfterOneHour() {
        copy("old", t0)
        now = t0 + 1
        copy("newer", now)
        now = t0 + hour
        assertEquals(listOf("newer", "old"), texts())
        now += 1
        assertEquals(listOf("newer"), texts())
        now += 1
        assertEquals(emptyList(), history.offers())
    }

    @Test
    fun aCopyAlreadyOlderThanAnHourIsNotTaken() {
        now = t0 + hour + 1
        copy("stale", t0)
        assertEquals(emptyList(), history.offers())
        copy("just in time", t0 + 1)
        assertEquals(listOf("just in time"), texts())
    }

    @Test
    fun theOldestCopiesGoPastTheCap() {
        for (i in 0..ClipboardHistory.MAX_CLIPS) copy("c$i")
        val offered = texts()
        assertEquals(ClipboardHistory.MAX_CLIPS, offered.size)
        assertEquals("c${ClipboardHistory.MAX_CLIPS}", offered.first())
        assertEquals("c1", offered.last())
    }

    @Test
    fun aSensitiveCopyShowsFirstAndNeverEntersTheHistory() {
        copy("plain")
        copy("hunter2", sensitive = true)
        val offered = history.offers()
        assertEquals(listOf("hunter2", "plain"), offered.map { it.text })
        assertTrue(offered[0].isSensitive)
        assertFalse(offered[1].isSensitive)
        assertFalse(offered[0].toString().contains("hunter2"))
    }

    @Test
    fun aNormalCopyOfTheSensitiveTextStaysSensitive() {
        copy("hunter2", sensitive = true)
        copy("hunter2")
        val offered = history.offers()
        assertEquals(listOf("hunter2"), offered.map { it.text })
        assertTrue(offered.single().isSensitive)
        assertEquals("hunter2", history.use(offered.single()))
        assertEquals(emptyList(), history.offers())
    }

    @Test
    fun aSensitiveCopyTakesTheSameTextOutOfTheHistory() {
        copy("abc")
        copy("abc", sensitive = true)
        val offered = history.offers()
        assertEquals(listOf("abc"), offered.map { it.text })
        assertTrue(offered.single().isSensitive)
    }

    @Test
    fun aSensitiveCopyIsGoneAfterOneUseAndNotHeardAgain() {
        copy("hunter2", t0, sensitive = true)
        val clip = history.offers().single()
        assertEquals("hunter2", history.use(clip))
        assertEquals(emptyList(), history.offers())
        assertNull(history.use(clip))
        copy("hunter2", t0, sensitive = true)
        assertEquals(emptyList(), history.offers())
    }

    @Test
    fun aNewerCopyReplacesTheSensitiveOne() {
        copy("hunter2", sensitive = true)
        val old = history.offers().single()
        copy("4111 1111", sensitive = true)
        assertEquals(listOf("4111 1111"), texts())
        assertNull(history.use(old))
        copy("plain")
        assertEquals(listOf("plain"), texts())
    }

    @Test
    fun aSensitiveCopyExpiresAfterOneHour() {
        copy("hunter2", t0, sensitive = true)
        now = t0 + hour
        assertEquals(listOf("hunter2"), texts())
        now += 1
        assertEquals(emptyList(), history.offers())
    }

    @Test
    fun usingANormalCopyKeepsItInPlace() {
        copy("a")
        copy("b")
        val a = history.offers().last()
        assertEquals("a", history.use(a))
        assertEquals(listOf("b", "a"), texts())
    }

    @Test
    fun usingACopyThatHasGoneGivesNothing() {
        copy("a", t0)
        val a = history.offers().single()
        now = t0 + hour + 1
        assertNull(history.use(a))
        copy("a")
        assertNull(history.use(a))
    }

    @Test
    fun theChipShowsOnlyWhileTheFieldIsEmpty() {
        copy("a")
        history.fieldEmpty(false)
        assertEquals(emptyList(), history.offers())
        copy("b")
        assertEquals(emptyList(), history.offers())
        history.fieldEmpty(true)
        assertEquals(listOf("b", "a"), texts())
        history.fieldEmpty(false)
        history.fieldEmpty(false)
        assertEquals(emptyList(), history.offers())
        // The user deleted everything: the chip is back.
        history.fieldEmpty(true)
        assertEquals(listOf("b", "a"), texts())
    }

    @Test
    fun nothingIsOfferedBeforeAFieldIsEmpty() {
        val fresh = ClipboardHistory { now }
        fresh.copied("a", t0, isText = true, isSensitive = false, isOwnWrite = false)
        assertEquals(emptyList(), fresh.offers())
        fresh.fieldEmpty(true)
        assertEquals(listOf("a"), fresh.offers().map { it.text })
    }

    @Test
    fun recentListsNormalCopiesWhateverTheFieldHoldsButNeverTheSensitiveOne() {
        copy("a")
        copy("b")
        copy("hunter2", sensitive = true)
        history.fieldEmpty(false)
        assertEquals(listOf("b", "a"), history.recent().map { it.text })
        assertTrue(history.recent().none { it.isSensitive })
        now += hour
        assertEquals(emptyList(), history.recent())
    }

    @Test
    fun hasCopiesIgnoresTheFieldAndCountsTheSensitiveCopy() {
        history.fieldEmpty(false)
        assertFalse(history.hasCopies())
        copy("hunter2", t0, sensitive = true)
        assertTrue(history.hasCopies())
        assertEquals("hunter2", history.use(Clip("hunter2", t0, isSensitive = true)))
        assertFalse(history.hasCopies())
        copy("a")
        assertTrue(history.hasCopies())
        now += hour + 1
        assertFalse(history.hasCopies())
    }

    @Test
    fun clearForgetsEverythingAndARereadOfTheLastClipStaysGone() {
        copy("a")
        copy("hunter2", t0 + 1, sensitive = true)
        history.clear()
        assertEquals(emptyList(), history.offers())
        copy("hunter2", t0 + 1, sensitive = true)
        assertEquals(emptyList(), history.offers())
        copy("b", t0 + 2)
        history.clear()
        copy("b", t0 + 2)
        assertEquals(emptyList(), history.offers())
        copy("c")
        assertEquals(listOf("c"), texts())
    }
}
