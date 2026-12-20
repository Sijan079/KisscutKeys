package app.kisscut.keys.shared.core.tags

import app.kisscut.keys.shared.db.Sticker
import app.kisscut.keys.shared.db.StickerDatabase
import app.kisscut.keys.shared.db.StickerTag
import app.kisscut.keys.shared.db.TagSource
import app.kisscut.keys.shared.db.inTransaction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** A tag word with the model's confidence. */
data class TagScore(val tag: String, val score: Float)

/**
 * Sticker tags and search (M8). Auto tags come from the on-device model; the user's own tags and removals always win:
 * re-tagging never deletes a user tag and never brings back a tag the user removed.
 */
class TagRepository(private val db: StickerDatabase) {
    private val tags = db.tagDao()

    fun observeTags(stickerId: Long): Flow<List<StickerTag>> = tags.observeTags(stickerId)

    /**
     * Stickers whose tags or collection name match [query] (prefix of a tag word, or a whole tag related to it:
     * [RelatedTags]); empty for a blank query.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun search(query: String, limit: Int = SEARCH_LIMIT): Flow<List<Sticker>> {
        val text = normalize(query)
        if (text.isEmpty()) return flowOf(emptyList())
        // LIKE wildcards come out of the tag match only. No tag holds a line break, so one matches nothing.
        val prefix = text.filterNot { it == '%' || it == '_' }.ifEmpty { "\n" }
        val related = RelatedTags.of(text)
        // Names are matched here, not in SQL, so "été" finds "Été".
        return db.collectionDao().observeAll()
            .map { all -> all.filter { text in normalize(it.name) }.map { it.id } }
            .distinctUntilChanged()
            .flatMapLatest { ids -> tags.search(prefix, related, ids, limit) }
    }

    fun observeUntagged(version: Int, limit: Int): Flow<List<Sticker>> = tags.observeUntagged(version, limit)

    /** Replaces the sticker's auto tags with [scores] and records that [version] tagged it. */
    suspend fun applyAutoTags(stickerId: Long, scores: List<TagScore>, version: Int) = db.inTransaction {
        tags.deleteAutoTags(stickerId)
        tags.insertIgnore(
            scores.map { StickerTag(stickerId, normalize(it.tag), TagSource.AUTO, it.score) }
                .filter { it.tag.isNotEmpty() }
                .distinctBy { it.tag },
        )
        tags.setTaggedBy(stickerId, version)
    }

    /** Adds the user's own tag (replacing an auto tag or a removal of the same word). Blank input is ignored. */
    suspend fun addUserTag(stickerId: Long, tag: String) {
        val word = normalize(tag)
        if (word.isNotEmpty()) tags.upsert(StickerTag(stickerId, word, TagSource.USER))
    }

    /** Removes a tag. An auto tag leaves a tombstone so the model does not add it again. */
    suspend fun removeTag(stickerId: Long, tag: String) = db.inTransaction {
        val word = normalize(tag)
        val existing = tags.allTagsOf(stickerId).firstOrNull { it.tag == word } ?: return@inTransaction
        if (existing.source == TagSource.AUTO) {
            tags.upsert(existing.copy(source = TagSource.REMOVED, score = null))
        } else if (existing.source == TagSource.USER) {
            tags.delete(stickerId, word)
        }
    }

    companion object {
        const val SEARCH_LIMIT = 200

        /** Lowercase, trimmed, inner spaces collapsed. */
        fun normalize(tag: String): String = tag.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            .joinToString(" ")
    }
}
