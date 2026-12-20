package app.kisscut.keys.shared.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Tags on stickers (since v2). Rows with source [TagSource.REMOVED] are tombstones: never shown, never searched. */
@Dao
interface TagDao {
    /** Stickers the model at [version] has not tagged yet, newest first. */
    @Query(
        "SELECT * FROM Sticker WHERE taggedBy IS NULL OR taggedBy < :version " +
            "ORDER BY addedAt DESC, id DESC LIMIT :limit",
    )
    fun observeUntagged(version: Int, limit: Int): Flow<List<Sticker>>

    /** Visible tags of [stickerId]: user tags first, then auto tags by score. */
    @Query(
        "SELECT * FROM StickerTag WHERE stickerId = :stickerId AND source != 'removed' " +
            "ORDER BY source = 'auto', score DESC, tag",
    )
    fun observeTags(stickerId: Long): Flow<List<StickerTag>>

    @Query("SELECT * FROM StickerTag WHERE stickerId = :stickerId")
    suspend fun allTagsOf(stickerId: Long): List<StickerTag>

    /** Keeps an existing row (a user tag or a tombstone wins over a new auto tag). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(tags: List<StickerTag>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tag: StickerTag)

    @Query("DELETE FROM StickerTag WHERE stickerId = :stickerId AND source = 'auto'")
    suspend fun deleteAutoTags(stickerId: Long)

    @Query("DELETE FROM StickerTag WHERE stickerId = :stickerId AND tag = :tag")
    suspend fun delete(stickerId: Long, tag: String)

    @Query("UPDATE Sticker SET taggedBy = :version WHERE id = :stickerId")
    suspend fun setTaggedBy(stickerId: Long, version: Int)

    /**
     * Stickers with a visible tag that starts with [prefix] (whole tag or any word in it, so "up" finds "thumbs up"),
     * or that is one of the [related] words (whole tag), or in one of [collectionIds] (the collections whose name
     * matches; the caller picks them, because SQLite's LIKE ignores case for ASCII only). Most used first. [prefix]
     * must be lowercase with LIKE wildcards removed.
     */
    @Query(
        """
        SELECT * FROM Sticker WHERE id IN (
          SELECT stickerId FROM StickerTag
          WHERE source != 'removed'
            AND (tag LIKE :prefix || '%' OR tag LIKE '% ' || :prefix || '%' OR tag IN (:related))
        ) OR collectionId IN (:collectionIds)
        ORDER BY useCount DESC, addedAt DESC, id DESC
        LIMIT :limit
        """,
    )
    fun search(prefix: String, related: List<String>, collectionIds: List<Long>, limit: Int): Flow<List<Sticker>>
}
