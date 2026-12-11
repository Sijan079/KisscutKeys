package app.kisscut.keys.shared.core.tags

import app.kisscut.keys.shared.db.Sticker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The on-device model. Android implementation: LiteRT (ui/android, `tags` package); tests use a fake. */
interface StickerTagger {
    /** Bumped when the model or tag list changes; stickers tagged by an older version are tagged again. */
    val version: Int

    /**
     * Best tags for [sticker], or null when its image cannot be read (it is then skipped for this version).
     * Throws when the tagger itself cannot work; [AutoTagger] then stops.
     */
    suspend fun tag(sticker: Sticker): List<TagScore>?
}

/**
 * Tags every sticker the current model has not tagged yet: new saves, imports and the existing library alike.
 * Watches the database, so nothing else has to call it. One sticker at a time, newest first.
 */
class AutoTagger(
    private val repository: TagRepository,
    private val tagger: StickerTagger,
    private val onError: (Sticker, Throwable) -> Unit = { _, _ -> },
) {
    fun start(scope: CoroutineScope): Job = scope.launch {
        while (isActive) {
            // Suspends until something needs tagging; a fresh query each round, so no sticker is tagged twice.
            val batch = repository.observeUntagged(tagger.version, BATCH).first { it.isNotEmpty() }
            for (sticker in batch) tagOne(sticker)
        }
    }

    /**
     * A sticker whose image cannot be read (null) is marked with no tags, so it is not retried in a loop.
     * An exception means the tagger itself is broken (say, the model failed to load): tagging stops and nothing is
     * marked, so every sticker is tagged once a working model ships.
     */
    private suspend fun tagOne(sticker: Sticker) {
        val scores = try {
            tagger.tag(sticker)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(sticker, e)
            throw CancellationException("tagger failed").apply { initCause(e) }
        }
        repository.applyAutoTags(sticker.id, scores.orEmpty(), tagger.version)
    }

    private companion object {
        const val BATCH = 20
    }
}
