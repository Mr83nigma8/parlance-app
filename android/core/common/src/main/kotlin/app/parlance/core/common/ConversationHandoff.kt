package app.parlance.core.common

/** Who probably sent a message read from another app's screen. It's only a guess, which the owner can fix. */
enum class CapturedSender {
    ME,
    THEM,

    /** Centered or full-width text, which isn't on either side of the conversation: it goes with the message before it. */
    NOT_SURE,

    /**
     * Parlance can't tell at all, such as on a website that shows everyone's messages on the same side
     * (issue #61). The reply screen shows it as "Not sure yet": Gemini works it out when the owner asks,
     * or a tap decides.
     */
    UNKNOWN,
}

/** How Parlance read the conversation. */
enum class CaptureMethod {
    /** The accessibility service read the chat app's window when the bubble was tapped. */
    SCREEN_READING,

    /** One screenshot, read with text recognition on the phone. */
    SCREENSHOT,

    /** Gemini read frames of a screen recording that the owner approved (issue #118). */
    RECORDING,
}

/** One message read from another app's screen. [toString] leaves the text out, so a stray log line can't leak a chat. */
data class CapturedMessage(val text: String, val sender: CapturedSender) {
    override fun toString(): String = "CapturedMessage(sender=$sender, ${text.length} characters)"
}

/**
 * The conversation that was on screen when the bubble was tapped. [toString] leaves the text, the
 * source and the names out.
 *
 * @property source the app, and in a browser the website, it was read from (issue #61), when known.
 * @property names usernames Parlance found among the messages, in order: each on a line of its own
 *   above the messages it names, or written before them as "name: message". The reply screen offers
 *   them as "That's me" and "That's them".
 * @property person the name or username the chat shows for the other person, as Gemini read it from
 *   its pictures. It's only what the screen said: whose profile to use is always the owner's answer.
 */
data class CapturedConversation(
    val messages: List<CapturedMessage>,
    val method: CaptureMethod,
    val source: ChatSource? = null,
    val names: List<String> = emptyList(),
    val person: String? = null,
) {
    override fun toString(): String =
        "CapturedConversation(${messages.size} messages, method=$method, ${names.size} names, named=${person != null})"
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

    /**
     * Like [take], but only for a chat read from a screen recording. A reply screen that's already
     * open asks for it when it shows again, and must leave a chat read by the bubble alone: that one
     * is for the new reply screen the bubble opens.
     */
    @Synchronized
    fun takeRecording(): CapturedConversation? =
        if (pending?.method == CaptureMethod.RECORDING) take() else null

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
