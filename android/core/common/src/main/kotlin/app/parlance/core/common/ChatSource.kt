package app.parlance.core.common

/**
 * Where Parlance Assist read a chat (issue #61): the app's package name and, in a web browser, the
 * website's domain, such as "example.com", never its full address. [appName] is the app's name as
 * the phone shows it, when Parlance could look it up. It travels in memory with the chat, and
 * [toString] shows none of it.
 */
data class ChatSource(val app: String, val site: String? = null, val appName: String? = null) {

    /** Where a username belongs, as Settings shows it: the website, or else the app's name or package. */
    val platform: String
        get() = site ?: appName?.trim()?.takeIf { it.isNotEmpty() } ?: app

    override fun toString(): String = "ChatSource(website=${site != null})"
}

/**
 * Opens Parlance Assist's chat-area frame over the app or website a chat was read from, so the owner
 * can drag it to cover only the conversation (issue #61). The reply screen's **Adjust chat area**
 * calls it, then closes, so the chat app is under the frame.
 */
fun interface ChatAreaFrames {
    /** Shows the frame for [source]. False if it can't, because "Appear on top" isn't allowed. */
    fun adjust(source: ChatSource): Boolean
}
