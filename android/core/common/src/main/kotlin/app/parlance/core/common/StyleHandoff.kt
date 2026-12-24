package app.parlance.core.common

/**
 * Carries the owner's own messages from a screen recording to Your style. It lives in memory only,
 * hands them over once, and [toString] shows only how many there are.
 */
class StyleHandoff {
    private var pending: List<String> = emptyList()

    @Synchronized
    fun offer(messages: List<String>) {
        pending = messages
    }

    /** The waiting messages, which are then forgotten. Empty when there are none. */
    @Synchronized
    fun take(): List<String> = pending.also { pending = emptyList() }

    @Synchronized
    override fun toString(): String = "StyleHandoff(${pending.size} messages)"
}
