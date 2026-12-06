package app.parlance.feature.reply

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Passes a conversation shared into Parlance from another app (Android's share sheet) to the reply
 * screen. It's held in memory only and handed over once. It stays out of the navigation key on
 * purpose: Android saves navigation state, and conversations must never be written anywhere.
 */
@Singleton
class SharedConversationInbox @Inject constructor() {

    private var pending: String? = null

    /** Keeps [text] for the reply screen: at most its last [MAX_CHARS] characters. */
    @Synchronized
    fun deliver(text: String) {
        pending = text.latestPart(MAX_CHARS).takeIf { it.isNotBlank() }
    }

    /** The waiting conversation, which is then forgotten. Null if there's none. */
    @Synchronized
    fun take(): String? = pending.also { pending = null }

    companion object {
        /** Far more than the gateway uses (40 messages of 1,000 characters), with room to edit. */
        const val MAX_CHARS = 100_000
    }
}

/** The end of a long chat (its latest part), at most [max] characters, starting on a whole line where it can. */
internal fun String.latestPart(max: Int): String {
    if (length <= max) return this
    var tail = substring(length - max)
    if (tail.first().isLowSurrogate()) tail = tail.substring(1)
    val firstBreak = tail.indexOf('\n')
    return if (firstBreak in 0 until tail.lastIndex) tail.substring(firstBreak + 1) else tail
}
