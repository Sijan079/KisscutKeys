package app.kisscut.keys.shared.core.tags

/**
 * Which of the model's tag scores a sticker keeps: the best [MAX_TAGS], dropping any more than [MARGIN] below the
 * best one, but never fewer than [MIN_TAGS]. Three tags alone missed too much ("happy" lost its spot to "laughing").
 */
object TagPicking {
    const val MAX_TAGS = 8
    const val MIN_TAGS = 3

    /** Score gap from the best tag (cosine similarity) past which a tag is too weak to keep. Tune on the phone. */
    const val MARGIN = 0.05f

    fun pick(scores: List<TagScore>): List<TagScore> {
        val sorted = scores.sortedByDescending { it.score }
        val best = sorted.firstOrNull()?.score ?: return emptyList()
        return sorted.filterIndexed { i, s -> i < MIN_TAGS || s.score >= best - MARGIN }.take(MAX_TAGS)
    }
}
