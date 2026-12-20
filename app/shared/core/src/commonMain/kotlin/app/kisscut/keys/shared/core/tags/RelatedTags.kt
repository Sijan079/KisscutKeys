package app.kisscut.keys.shared.core.tags

/**
 * Words related to a search, so "happy" also finds stickers tagged "laughing". Groups mix words from the model's tag
 * list (`assets/tagging/tags.txt`) with common words people search for that the model never gives ("smile", "lol").
 */
object RelatedTags {
    /** Shorter queries expand only on an exact word ("ok", "no", "hi"), so "s" does not pull in half the list. */
    const val MIN_PREFIX = 3

    /** Words that mean about the same: each finds the others. */
    val SAME: List<Set<String>> = listOf(
        setOf("happy", "laughing", "excited", "smile", "smiling", "joy", "glad", "lol", "haha"),
        setOf("sad", "crying", "upset", "tears", "cry", "unhappy"),
        setOf("angry", "mad", "rage", "annoyed"),
        setOf("love", "heart", "hugging", "hug", "kiss"),
        setOf("surprised", "shocked", "wow", "omg", "shock"),
        setOf("scared", "afraid", "fear"),
        setOf("tired", "sleepy", "sleep", "goodnight"),
        setOf("embarrassed", "blushing", "shy", "awkward"),
        setOf("confused", "thinking", "dizzy", "hmm"),
        setOf("cool", "smug"),
        setOf("hello", "waving", "hi"),
        setOf("goodbye", "waving", "bye"),
        setOf("thank you", "thanks", "thx"),
        setOf("sorry", "apology"),
        setOf("yes", "ok", "thumbs up", "okay", "agree"),
        setOf("no", "nope"),
        setOf("party", "celebration"),
        setOf("eating", "eat", "hungry"),
        setOf("drinking", "drink"),
        setOf("sick", "ill"),
        setOf("sweating", "nervous"),
    )

    /** A broader word finds the narrower ones, not the other way round: "animal" finds cats, "cat" never finds dogs. */
    val BROADER: Map<String, Set<String>> = mapOf(
        "animal" to setOf("cat", "dog", "bear"),
        "food" to setOf("eating", "drinking", "coffee"),
        "party" to setOf("celebration", "birthday", "christmas", "cheering", "dancing"),
        "celebration" to setOf("party", "birthday", "christmas", "cheering"),
        "happy" to setOf("cheering", "dancing", "party"),
        "cute" to setOf("blushing", "love", "heart"),
    )

    /**
     * Every word related to [query] (already normalized), not counting the query itself, from the [SAME] groups and
     * [BROADER] words with a word that starts with it. Empty when nothing is related.
     */
    fun of(query: String): List<String> {
        if (query.isEmpty()) return emptyList()
        val matches: (String) -> Boolean =
            if (query.length >= MIN_PREFIX) { word -> word.startsWith(query) } else { word -> word == query }
        val same = SAME.filter { group -> group.any(matches) }.flatten()
        val narrower = BROADER.filterKeys(matches).values.flatten()
        return (same + narrower).distinct().filter { it != query }
    }
}
