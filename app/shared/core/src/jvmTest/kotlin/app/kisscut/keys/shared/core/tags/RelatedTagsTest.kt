package app.kisscut.keys.shared.core.tags

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RelatedTagsTest {
    @Test
    fun sameMeaningWordsFindEachOther() {
        assertTrue("laughing" in RelatedTags.of("happy"))
        assertTrue("happy" in RelatedTags.of("laughing"))
        assertTrue("happy" in RelatedTags.of("smile"))
    }

    @Test
    fun aPrefixOfThreeLettersExpands() {
        assertTrue("laughing" in RelatedTags.of("hap"))
    }

    @Test
    fun shortQueriesExpandOnlyOnAnExactWord() {
        assertEquals(emptyList(), RelatedTags.of("s"))
        assertTrue("thumbs up" in RelatedTags.of("ok"))
    }

    @Test
    fun broaderWordsPointOneWayOnly() {
        assertTrue("cat" in RelatedTags.of("animal"))
        assertFalse("dog" in RelatedTags.of("cat"))
        assertFalse("birthday" in RelatedTags.of("christmas"))
    }

    @Test
    fun theQueryItselfIsLeftOut() {
        assertFalse("happy" in RelatedTags.of("happy"))
        assertEquals(emptyList(), RelatedTags.of(""))
    }

    @Test
    fun everyWordIsNormalized() {
        val words = RelatedTags.SAME.flatten() + RelatedTags.BROADER.keys + RelatedTags.BROADER.values.flatten()
        assertEquals(words.map { TagRepository.normalize(it) }, words)
    }
}
