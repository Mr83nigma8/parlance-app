package app.parlance.core.common

/**
 * Holds the one reply the person chose with "Use with Parlance Keyboard", for the keyboard to insert.
 *
 * It lives in memory only, never on disk. The keyboard reads it once with [take], and a reply that
 * isn't picked up within [timeToLiveMillis] is dropped, so a private message doesn't linger. It's
 * thread-safe because the keyboard works on its own threads.
 */
class ReplyHandoff(
    private val timeToLiveMillis: Long = DEFAULT_TIME_TO_LIVE_MILLIS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var pending: String? = null
    private var offeredAt = 0L

    /** Keeps [text] for the keyboard, replacing any reply already waiting. */
    @Synchronized
    fun offer(text: String) {
        require(text.isNotBlank()) { "There's no reply to hand over." }
        pending = text
        offeredAt = clock()
    }

    /** The waiting reply, which is then forgotten. Null if there's none or it has expired. */
    @Synchronized
    fun take(): String? {
        val text = pending?.takeIf { isFresh() }
        clear()
        return text
    }

    /** True while a reply is waiting and hasn't expired. */
    @Synchronized
    fun hasPending(): Boolean = pending != null && isFresh()

    /** Forgets any waiting reply. */
    @Synchronized
    fun clear() {
        pending = null
        offeredAt = 0L
    }

    private fun isFresh(): Boolean = clock() - offeredAt <= timeToLiveMillis

    companion object {
        /** Ten minutes: time to switch to the chat and open the keyboard. */
        const val DEFAULT_TIME_TO_LIVE_MILLIS: Long = 10 * 60 * 1000L
    }
}
