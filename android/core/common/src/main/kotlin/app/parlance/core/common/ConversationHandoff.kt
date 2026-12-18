package app.parlance.core.common

/** Who probably sent a message read from another app's screen. It's only a guess, which the owner can fix. */
enum class CapturedSender {
    ME,
    THEM,

    /** Centered or full-width text, which isn't on either side of the conversation. */
    NOT_SURE,
}

/** How Parlance read the conversation. */
enum class CaptureMethod {
    /** The accessibility service read the chat app's window when the bubble was tapped. */
    SCREEN_READING,

    /** One screenshot, read with text recognition on the phone. */
    SCREENSHOT,
}

/** One message read from another app's screen. [toString] leaves the text out, so a stray log line can't leak a chat. */
data class CapturedMessage(val text: String, val sender: CapturedSender) {
    override fun toString(): String = "CapturedMessage(sender=$sender, ${text.length} characters)"
}

/** The conversation that was on screen when the bubble was tapped. [toString] leaves the text out. */
data class CapturedConversation(val messages: List<CapturedMessage>, val method: CaptureMethod) {
    override fun toString(): String = "CapturedConversation(${messages.size} messages, method=$method)"
}

/**
 * Carries the conversation read when the owner tapped the bubble to the reply screen.
 *
 * It lives in memory only: never on disk, in saved state, in an Intent or in logs. The reply screen
 * reads it once with [take], which forgets it. A conversation that isn't picked up within
 * [timeToLiveMillis] is dropped, so a private chat doesn't linger. It's thread-safe, because the
 * screen is read off the main thread.
 */
class ConversationHandoff(
    private val timeToLiveMillis: Long = DEFAULT_TIME_TO_LIVE_MILLIS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var pending: CapturedConversation? = null
    private var offeredAt = 0L

    /** Keeps [conversation] for the reply screen, replacing any conversation already waiting. */
    @Synchronized
    fun offer(conversation: CapturedConversation) {
        require(conversation.messages.isNotEmpty()) { "There's no conversation to hand over." }
        pending = conversation
        offeredAt = clock()
    }

    /** The waiting conversation, which is then forgotten. Null if there's none or it has expired. */
    @Synchronized
    fun take(): CapturedConversation? {
        val conversation = pending?.takeIf { isFresh() }
        clear()
        return conversation
    }

    /** True while a conversation is waiting and hasn't expired. */
    @Synchronized
    fun hasPending(): Boolean = pending != null && isFresh()

    /** Forgets any waiting conversation. */
    @Synchronized
    fun clear() {
        pending = null
        offeredAt = 0L
    }

    private fun isFresh(): Boolean = clock() - offeredAt <= timeToLiveMillis

    companion object {
        /** Ten minutes, like the reply waiting for Parlance Keyboard. */
        const val DEFAULT_TIME_TO_LIVE_MILLIS: Long = 10 * 60 * 1000L
    }
}
