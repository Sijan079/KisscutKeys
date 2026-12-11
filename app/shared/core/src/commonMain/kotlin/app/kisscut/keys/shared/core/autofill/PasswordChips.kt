package app.kisscut.keys.shared.core.autofill

/**
 * The password manager's chips for the open field (docs/KEYBOARD.md, Password suggestions). [T] is an opaque chip
 * (Android's `InlineSuggestion`): this class never looks inside one, so the keyboard never sees an account.
 *
 * - [asked] (Android asks for a request: a new field) clears the chips and returns a new ticket.
 * - [answered] stores an answer only for the latest ticket; a stale one is ignored. An empty answer clears the chips.
 * - [fieldEnded] (input finished, keyboard hidden) clears the chips; a late answer for the old ticket is ignored.
 * - Chips keep the order given, split into [scrolling] (unpinned) and [pinned].
 *
 * Main thread only; not thread-safe.
 */
class PasswordChips<T> {
    private var latest = 0L

    /** Unpinned chips, in the order given: the row that scrolls sideways. */
    var scrolling: List<T> = emptyList()
        private set

    /** Pinned chips, in the order given: fixed at the row's end. */
    var pinned: List<T> = emptyList()
        private set

    /** True while there is any chip to show. */
    val isShowing: Boolean get() = scrolling.isNotEmpty() || pinned.isNotEmpty()

    /** A new request for a new field: drops the chips and returns its ticket. */
    fun asked(): Long {
        clear()
        return latest
    }

    /** Stores [chips] for [ticket], split by [isPinned]; returns false (nothing changed) for a stale ticket. */
    fun answered(ticket: Long, chips: List<T>, isPinned: (T) -> Boolean): Boolean {
        if (ticket != latest) return false
        val (fixed, rest) = chips.partition(isPinned)
        scrolling = rest
        pinned = fixed
        return true
    }

    /** The field ended: drops the chips, and any answer still on its way is ignored. */
    fun fieldEnded() = clear()

    private fun clear() {
        latest++
        scrolling = emptyList()
        pinned = emptyList()
    }
}
