package app.parlance.core.common

/** Messages handed from a recording together with the style that started it. [toString] omits text and labels. */
class StyleDelivery(
    val messages: List<String>,
    val styleKey: String? = null,
    val styleLabel: String? = null,
) {
    override fun toString(): String = "StyleDelivery(${messages.size} messages, bound=${styleKey != null})"
}

/**
 * Carries the owner's own messages from a screen recording to Your style. It lives in memory only,
 * hands them over once, and [toString] shows only how many there are.
 */
class StyleHandoff {
    private var pending: List<String> = emptyList()
    private var targetStyleKey: String? = null
    private var targetStyleLabel: String? = null

    /** Remembers which style launched the screen recording so recreation or tab switches never learn into another style. */
    @Synchronized
    fun prepareStyle(key: String, label: String) {
        targetStyleKey = key
        targetStyleLabel = label
    }

    /** Clears a prepared style when returning without messages (e.g. Back from the recording screen). */
    @Synchronized
    fun clearPreparedStyle() {
        targetStyleKey = null
        targetStyleLabel = null
    }

    @Synchronized
    fun offer(messages: List<String>) {
        pending = messages.toList()
    }

    /** The waiting messages, which are then forgotten. Empty when there are none. */
    @Synchronized
    fun take(): List<String> = pending.also {
        pending = emptyList()
        targetStyleKey = null
        targetStyleLabel = null
    }

    /** The waiting messages and the style they were started for, both forgotten at once. Null when none wait. */
    @Synchronized
    fun takeDelivery(): StyleDelivery? {
        val messages = pending
        val key = targetStyleKey
        val label = targetStyleLabel
        pending = emptyList()
        targetStyleKey = null
        targetStyleLabel = null
        return if (messages.isEmpty()) null else StyleDelivery(messages, key, label)
    }

    @Synchronized
    override fun toString(): String = "StyleHandoff(${pending.size} messages)"
}
