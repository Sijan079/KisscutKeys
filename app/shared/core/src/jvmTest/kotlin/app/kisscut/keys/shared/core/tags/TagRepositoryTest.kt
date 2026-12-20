package app.kisscut.keys.shared.core.tags

import app.kisscut.keys.shared.core.CollectionRepository
import app.kisscut.keys.shared.core.FakeFileStore
import app.kisscut.keys.shared.core.StickerRepository
import app.kisscut.keys.shared.core.TestClock
import app.kisscut.keys.shared.core.inMemoryStickerDatabase
import app.kisscut.keys.shared.core.newSticker
import app.kisscut.keys.shared.db.Sticker
import app.kisscut.keys.shared.db.TagSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TagRepositoryTest {
    private val db = inMemoryStickerDatabase()
    private val files = FakeFileStore()
    private val stickers = StickerRepository(db, files, TestClock())
    private val collections = CollectionRepository(db, files, TestClock())
    private val tags = TagRepository(db)

    @AfterTest
    fun close() = db.close()

    private suspend fun sticker(hash: String, collectionId: Long? = null): Sticker =
        stickers.add(newSticker(hash), collectionId).sticker

    private suspend fun visible(id: Long) = tags.observeTags(id).first().map { it.tag to it.source }

    @Test
    fun autoTagsAreStoredLowercaseAndMarkTheSticker() = runTest {
        val s = sticker("a")

        tags.applyAutoTags(s.id, listOf(TagScore(" Happy ", 0.4f), TagScore("thumbs  up", 0.3f)), version = 1)

        assertEquals(listOf("happy" to TagSource.AUTO, "thumbs up" to TagSource.AUTO), visible(s.id))
        assertEquals(emptyList(), tags.observeUntagged(version = 1, limit = 10).first())
        assertEquals(listOf(s.id), tags.observeUntagged(version = 2, limit = 10).first().map { it.id })
    }

    @Test
    fun retaggingReplacesAutoTagsButKeepsUserTagsAndRemovals() = runTest {
        val s = sticker("a")
        tags.applyAutoTags(s.id, listOf(TagScore("happy", 0.5f), TagScore("cat", 0.4f)), version = 1)
        tags.addUserTag(s.id, "Mochi")
        tags.removeTag(s.id, "cat")

        tags.applyAutoTags(s.id, listOf(TagScore("cat", 0.6f), TagScore("sleepy", 0.3f), TagScore("mochi", 0.2f)), 2)

        // "happy" is gone (new model), "cat" stays removed, "mochi" stays the user's own.
        assertEquals(listOf("mochi" to TagSource.USER, "sleepy" to TagSource.AUTO), visible(s.id))
    }

    @Test
    fun userTagReplacesARemovalOfTheSameWord() = runTest {
        val s = sticker("a")
        tags.applyAutoTags(s.id, listOf(TagScore("cat", 0.5f)), version = 1)
        tags.removeTag(s.id, "cat")

        tags.addUserTag(s.id, "cat")

        assertEquals(listOf("cat" to TagSource.USER), visible(s.id))
    }

    @Test
    fun removingAUserTagDeletesIt() = runTest {
        val s = sticker("a")
        tags.addUserTag(s.id, "mochi")

        tags.removeTag(s.id, "MOCHI")

        assertEquals(emptyList(), tags.allTagRowsForTest(s.id))
    }

    @Test
    fun searchMatchesTagWordPrefixesAndCollectionNames() = runTest {
        val cats = collections.create("My Cats", null)
        val a = sticker("a")
        val b = sticker("b", cats.id)
        val c = sticker("c")
        tags.applyAutoTags(a.id, listOf(TagScore("thumbs up", 0.5f)), 1)
        tags.applyAutoTags(c.id, listOf(TagScore("cat", 0.5f)), 1)

        assertEquals(setOf(a.id), tags.search("Thu").first().map { it.id }.toSet())
        assertEquals(setOf(a.id), tags.search("up").first().map { it.id }.toSet())
        assertEquals(setOf(b.id, c.id), tags.search("cat").first().map { it.id }.toSet())
        assertEquals(emptyList(), tags.search("  ").first())
        assertEquals(emptyList(), tags.search("%").first())
    }

    @Test
    fun searchFindsRelatedWholeTags() = runTest {
        val laughing = sticker("a")
        val cat = sticker("b")
        val dog = sticker("c")
        tags.applyAutoTags(laughing.id, listOf(TagScore("laughing", 0.5f)), 1)
        tags.applyAutoTags(cat.id, listOf(TagScore("cat", 0.5f)), 1)
        tags.applyAutoTags(dog.id, listOf(TagScore("dog", 0.5f)), 1)

        assertEquals(listOf(laughing.id), tags.search("happy").first().map { it.id })
        assertEquals(setOf(cat.id, dog.id), tags.search("animal").first().map { it.id }.toSet())
        assertEquals(listOf(cat.id), tags.search("cat").first().map { it.id })
    }

    @Test
    fun searchFindsCollectionNamesWithAccentedCapitals() = runTest {
        val summer = collections.create("\u00c9t\u00e9", null)
        val a = sticker("a", summer.id)

        assertEquals(listOf(a.id), tags.search("\u00e9t\u00e9").first().map { it.id })
    }

    @Test
    fun searchFindsCollectionNamesWithWildcardCharacters() = runTest {
        val folder = collections.create("my_cats", null)
        val a = sticker("a", folder.id)

        assertEquals(listOf(a.id), tags.search("my_cats").first().map { it.id })
    }

    @Test
    fun searchSkipsRemovedTags() = runTest {
        val s = sticker("a")
        tags.applyAutoTags(s.id, listOf(TagScore("cat", 0.5f)), 1)
        tags.removeTag(s.id, "cat")

        assertEquals(emptyList(), tags.search("cat").first())
    }

    @Test
    fun deletingAStickerDeletesItsTags() = runTest {
        val s = sticker("a")
        tags.applyAutoTags(s.id, listOf(TagScore("cat", 0.5f)), 1)

        stickers.delete(listOf(s.id))

        assertEquals(emptyList(), tags.allTagRowsForTest(s.id))
    }

    @Test
    fun autoTaggerTagsExistingAndNewStickersOnce() = runTest {
        val old = sticker("old")
        val tagger = FakeTagger(version = 3) { listOf(TagScore("tag-${it.hash}", 0.5f)) }
        val job = AutoTagger(tags, tagger).start(this)

        waitUntilTagged(3)
        val new = sticker("new")
        waitUntilTagged(3)
        job.cancel()

        assertEquals(listOf("tag-old" to TagSource.AUTO), visible(old.id))
        assertEquals(listOf("tag-new" to TagSource.AUTO), visible(new.id))
        assertEquals(listOf("old", "new"), tagger.seen)
    }

    @Test
    fun autoTaggerMarksUnreadableStickersSoTheyAreNotRetried() = runTest {
        val s = sticker("unreadable")
        val tagger = FakeTagger(version = 1) { null }
        val job = AutoTagger(tags, tagger).start(this)

        waitUntilTagged(1)
        job.cancel()

        assertEquals(emptyList(), visible(s.id))
        assertEquals(listOf("unreadable"), tagger.seen)
    }

    @Test
    fun autoTaggerStopsWithoutMarkingWhenTheTaggerIsBroken() = runTest {
        val a = sticker("a")
        sticker("b")
        val tagger = FakeTagger(version = 1) { error("model failed to load") }
        val errors = mutableListOf<String>()
        val job = AutoTagger(tags, tagger) { sticker, _ -> errors += sticker.hash }.start(this)

        job.join()

        assertEquals(1, errors.size)
        assertEquals(setOf(a.id, a.id + 1), tags.observeUntagged(1, 10).first().map { it.id }.toSet())
    }

    private suspend fun waitUntilTagged(version: Int) = withContext(Dispatchers.Default) {
        withTimeout(5_000) { tags.observeUntagged(version, 10).first { it.isEmpty() } }
    }

    private suspend fun TagRepository.allTagRowsForTest(id: Long) = db.tagDao().allTagsOf(id)

    private class FakeTagger(override val version: Int, val result: (Sticker) -> List<TagScore>?) : StickerTagger {
        val seen = mutableListOf<String>()
        override suspend fun tag(sticker: Sticker): List<TagScore>? {
            seen += sticker.hash
            return result(sticker)
        }
    }
}
