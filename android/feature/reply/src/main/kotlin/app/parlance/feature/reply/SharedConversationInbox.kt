package app.parlance.feature.reply

import android.net.Uri
import app.parlance.core.model.ConnectionId
import javax.inject.Inject
import javax.inject.Singleton

/** Where a reply starts when it's opened from another Parlance screen. [toString] shows neither part. */
class ReplyStart(val person: ConnectionId?, val topic: String? = null) {
    override fun toString(): String = "ReplyStart(person: ${person != null}, topic: ${topic != null})"
}

/**
 * Passes a conversation shared into Parlance from another app (Android's share sheet) to the reply
 * screen: text, or screenshots. It's held in memory only and handed over once. It stays out of the
 * navigation key on purpose: Android saves navigation state, and conversations must never be
 * written anywhere.
 *
 * Shared screenshots wait here only as their addresses, never as pictures: the reply screen reads
 * them into memory as soon as it opens (issue #57). Each delivery replaces whatever was waiting, so
 * an old share never turns up with a new one. [toString] shows neither the text nor the addresses.
 */
@Singleton
class SharedConversationInbox @Inject constructor() {

    private var pending: String? = null
    private var pendingScreenshots: List<Uri> = emptyList()
    private var pendingStart: ReplyStart? = null

    /** Keeps [text] for the reply screen: at most its last [MAX_CHARS] characters. */
    @Synchronized
    fun deliver(text: String) {
        pending = text.latestPart(MAX_CHARS).takeIf { it.isNotBlank() }
        pendingScreenshots = emptyList()
        pendingStart = null
    }

    /** Keeps the addresses of shared screenshots, in order, for the reply screen to read at once. */
    @Synchronized
    fun deliverScreenshots(uris: List<Uri>) {
        pendingScreenshots = uris.toList()
        pending = null
        pendingStart = null
    }

    /** Keeps who the reply is for, or something to bring up, chosen on another Parlance screen. */
    @Synchronized
    fun deliverStart(start: ReplyStart) {
        pendingStart = start
        pending = null
        pendingScreenshots = emptyList()
    }

    /** The waiting start, which is then forgotten. Null if there's none. */
    @Synchronized
    fun takeStart(): ReplyStart? = pendingStart.also { pendingStart = null }

    /** The waiting conversation, which is then forgotten. Null if there's none. */
    @Synchronized
    fun take(): String? = pending.also { pending = null }

    /** The waiting screenshots' addresses, which are then forgotten. Empty if there are none. */
    @Synchronized
    fun takeScreenshots(): List<Uri> = pendingScreenshots.also { pendingScreenshots = emptyList() }

    @Synchronized
    override fun toString(): String =
        "SharedConversationInbox(text waiting: ${pending != null}, screenshots waiting: ${pendingScreenshots.size})"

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
