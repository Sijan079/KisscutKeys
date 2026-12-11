package app.kisscut.keys.shared.core.clipboard

/**
 * One copied text the strip can offer. [copiedAt] is the copy's wall-clock time in epoch milliseconds (Android's
 * `ClipDescription.getTimestamp`), or when it was heard if that was unknown or in the future. A [isSensitive]
 * clip is a password or card number: the strip shows it as dots.
 */
data class Clip(val text: String, val copiedAt: Long, val isSensitive: Boolean) {
    /** Never prints a sensitive text, so a log line can't leak a password. */
    override fun toString(): String =
        "Clip(${if (isSensitive) "<sensitive>" else "\"$text\""}, copiedAt=$copiedAt, isSensitive=$isSensitive)"
}

/**
 * Recent copies offered as chips in the strip (docs/KEYBOARD.md, Clipboard history). Kept in memory only: nothing
 * here is ever written anywhere, and the keyboard's process ending forgets it all. Pure: the keyboard feeds it
 * clipboard events ([copied]) and whether the open field is empty ([fieldEmpty]); [now] is the wall clock.
 *
 * - Text only. A copy with no text yet (the phone fires one such event per copy), blank text and the keyboard's
 *   own clipboard writes (the sticker fallback) are ignored and change nothing, not even the held sensitive copy. A
 *   non-text clip copied in another app (an image) never enters the history but, as a newer copy, ends the held
 *   sensitive one.
 * - One copy fires the listener two or three times, and the keyboard may read the same clip again later. The
 *   clipboard holds one clip, so a repeat is always the clip heard last: an event with the same timestamp and text
 *   hash as the last event heard is ignored, whether that copy was taken, used or cleared. So a used sensitive copy
 *   or a cleared history never comes back when the same clip is read again. Only that one hash is kept, not the
 *   text. Timestamps are not compared otherwise, so a clock set back or a coarse timestamp never blocks a copy.
 * - Copying the same text again later moves it to the top with its new time; it never shows twice.
 * - A timestamp of 0 or less counts as unknown and a future one as now ([now] at the time it is heard), so a copy
 *   always ages from no later than when it was heard. If the clock is later set back, held copies are moved back
 *   with it, so they last at most one more hour.
 * - Copies older than [MAX_AGE_MS] (one hour) by [now] are dropped, on every call, so their text leaves memory.
 * - At most [MAX_CLIPS] copies; the oldest go first.
 * - A sensitive copy never enters the history. At most one is held, separately, and offered first; it is gone after
 *   one use, when a newer copy is copied (text or not), after one hour, or on [clear]. Matching text works both
 *   ways: a sensitive copy takes the same text out of the history, and a normal copy of the held sensitive one's
 *   text counts as sensitive too, so it stays the held copy and never enters the history.
 * - The chip is offered only while the open field is empty ([fieldEmpty], set by the keyboard), also after the user
 *   deletes everything; a field with a draft gets none. Before the keyboard first says a field is empty, nothing is
 *   offered. The clipboard panel lists the normal copies whatever the field holds ([recent]).
 */
class ClipboardHistory(private val now: () -> Long) {
    /** Newest first. */
    private val clips = ArrayList<Clip>()
    private var sensitive: Clip? = null
    private var empty = false

    /** The last clip heard, as its raw timestamp and text hash, to know a repeat; null before the first. */
    private var lastHeard: Pair<Long, Int>? = null

    /**
     * The clipboard changed. [text] is the clip's text (null when there is no clip yet); [copiedAt] its timestamp;
     * [isText] whether the clip is text at all; [isSensitive] whether the system marked it sensitive
     * (`EXTRA_IS_SENSITIVE`); [isOwnWrite] whether this keyboard wrote it.
     */
    fun copied(text: String?, copiedAt: Long, isText: Boolean, isSensitive: Boolean, isOwnWrite: Boolean) {
        prune()
        if (isText && text == null) return
        val heard = copiedAt to text.hashCode()
        if (heard == lastHeard) return
        lastHeard = heard
        if (isOwnWrite) return
        if (!isText) {
            sensitive = null
            return
        }
        if (text.isNullOrBlank()) return
        val time = now()
        val at = if (copiedAt <= 0) time else minOf(copiedAt, time)
        if (time - at > MAX_AGE_MS) return
        val sensitiveText = isSensitive || text == sensitive?.text
        sensitive = null
        clips.removeAll { it.text == text }
        if (sensitiveText) {
            sensitive = Clip(text, at, isSensitive = true)
            return
        }
        clips.add(0, Clip(text, at, isSensitive = false))
        while (clips.size > MAX_CLIPS) clips.removeAt(clips.lastIndex)
    }

    /** Whether the open field is empty now (the keyboard checks at field start and after every change). */
    fun fieldEmpty(isEmpty: Boolean) {
        empty = isEmpty
    }

    /** What the chip offers now: nothing unless the field is empty, else the sensitive copy first, then newest. */
    fun offers(): List<Clip> {
        prune()
        if (!empty) return emptyList()
        return listOfNotNull(sensitive) + clips
    }

    /** Whether any copy is held, sensitive or not, whatever the field holds; the field is checked only then. */
    fun hasCopies(): Boolean {
        prune()
        return sensitive != null || clips.isNotEmpty()
    }

    /** The clipboard panel's list: normal copies newest first, whatever the field holds; never the sensitive one. */
    fun recent(): List<Clip> {
        prune()
        return clips.toList()
    }

    /**
     * The user picked [clip]: returns the text to paste, or null if it has since gone (expired or replaced). A
     * normal copy stays in the history where it is; the sensitive one is used up.
     */
    fun use(clip: Clip): String? {
        prune()
        if (clip == sensitive) {
            sensitive = null
            return clip.text
        }
        return if (clip in clips) clip.text else null
    }

    /** Forgets every copy (the off switch). The clip heard last is not taken again when it is read once more. */
    fun clear() {
        clips.clear()
        sensitive = null
    }

    /** Drops expired copies; a copy from after [now] (the clock was set back) is moved back to [now]. */
    private fun prune() {
        val time = now()
        val cutoff = time - MAX_AGE_MS
        fun Clip.aged(): Clip? = when {
            copiedAt < cutoff -> null
            copiedAt > time -> copy(copiedAt = time)
            else -> this
        }
        val kept = clips.mapNotNull { it.aged() }
        clips.clear()
        clips.addAll(kept)
        sensitive = sensitive?.aged()
    }

    companion object {
        /** One hour (user's call, 2026-12-11): long enough to paste where you were going, short enough to forget. */
        const val MAX_AGE_MS = 60L * 60 * 1000

        /**
         * Ten: the strip row fits two or three chips, so ten is several swipes of recent copies, more than an hour
         * of copying usually leaves, while keeping little copied text in the keyboard's memory.
         */
        const val MAX_CLIPS = 10
    }
}
