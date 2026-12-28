package app.parlance.core.common

/**
 * Holds replies for Parlance Keyboard to insert: the one the owner chose with "Use with Parlance
 * Keyboard", or every idea for a chat he came from with the bubble, which the keyboard shows one at a time.
 *
 * It lives in memory only, never on disk. Parlance Keyboard shows it with [peek] and forgets it
 * with [clear] once it's inserted (or reads it once with [take]). A reply that isn't used within
 * [timeToLiveMillis] is dropped, so a private message doesn't linger. It's thread-safe, so it stays
 * correct whichever thread the keyboard or the reply screen calls it from.
 */
class ReplyHandoff(
    private val timeToLiveMillis: Long = DEFAULT_TIME_TO_LIVE_MILLIS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var replies: List<String> = emptyList()
    private var shown = 0
    private var offeredAt = 0L

    private val pending: String? get() = replies.getOrNull(shown)

    /** Keeps [text] for the keyboard, replacing any reply already waiting. */
    fun offer(text: String) = offer(listOf(text))

    /** Keeps [texts] for the keyboard, the one at [first] showing first, replacing any already waiting. */
    @Synchronized
    fun offer(texts: List<String>, first: Int = 0) {
        require(texts.isNotEmpty() && texts.none { it.isBlank() }) { "There's no reply to hand over." }
        replies = texts.toList()
        shown = first.coerceIn(texts.indices)
        offeredAt = clock()
    }

    /** How many replies are waiting. */
    @get:Synchronized
    val count: Int get() = if (isFresh()) replies.size else 0

    /** Which of them [peek] shows, from 0. */
    @get:Synchronized
    val position: Int get() = shown

    /** Shows the next one, and after the last the first again. Null if there's none or they've expired. */
    @Synchronized
    fun next(): String? {
        if (peek() == null) return null
        shown = (shown + 1) % replies.size
        return pending
    }

    /** The waiting reply, which is then forgotten. Null if there's none or it has expired. */
    @Synchronized
    fun take(): String? {
        val text = pending?.takeIf { isFresh() }
        clear()
        return text
    }

    /**
     * The waiting reply, left in place, so the keyboard can show it before inserting it. Null if
     * there's none or it has expired; an expired reply is forgotten here.
     */
    @Synchronized
    fun peek(): String? {
        if (pending != null && !isFresh()) clear()
        return pending
    }

    /** True while a reply is waiting and hasn't expired. */
    @Synchronized
    fun hasPending(): Boolean = pending != null && isFresh()

    /** Forgets any waiting reply. */
    @Synchronized
    fun clear() {
        replies = emptyList()
        shown = 0
        offeredAt = 0L
    }

    private fun isFresh(): Boolean = clock() - offeredAt <= timeToLiveMillis

    companion object {
        /** Ten minutes: time to switch to the chat and open the keyboard. */
        const val DEFAULT_TIME_TO_LIVE_MILLIS: Long = 10 * 60 * 1000L
    }
}
