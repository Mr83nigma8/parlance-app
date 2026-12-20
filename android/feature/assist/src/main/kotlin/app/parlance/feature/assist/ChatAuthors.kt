package app.parlance.feature.assist

import app.parlance.core.common.Usernames

/**
 * Finds usernames in a chat read from the screen (issue #61). Websites such as dating sites often
 * show each message under its sender's username, on a line of its own and usually followed by a
 * time, or write "name: message". Parlance only finds them here: the reply screen shows them as
 * chips, and the owner says who's who with one tap, or Parlance knows his own from Settings.
 */
internal object ChatAuthors {

    /** At most this many names are offered: names on lines of their own first, each in the order found. */
    const val MAX_NAMES = 6

    /**
     * Usernames among [lines] (in screen order, times and labels included): a message line that looks
     * like a username (see [Usernames.looksLikeUsername]) and either shows up at least twice or comes
     * just before a time, date or the page's own text; or a username written before ": " on at least
     * two lines.
     */
    fun namesIn(lines: List<ChatLine>): List<String> {
        // Text outside the conversation, such as a list of who's online beside it, plays no part.
        val chat = lines.filter { it.kind != LineKind.OUTSIDE }
        val found = LinkedHashMap<String, String>()
        val standalone = chat.withIndex().filter { (_, line) ->
            line.kind == LineKind.MESSAGE && Usernames.looksLikeUsername(line.text)
        }
        val counts = standalone.groupingBy { Usernames.key(it.value.text) }.eachCount()
        for ((index, line) in standalone) {
            val key = Usernames.key(line.text)
            val beforeLabel = chat.getOrNull(index + 1)?.kind == LineKind.LABEL
            if ((counts[key] ?: 0) >= 2 || beforeLabel) found.getOrPut(key) { line.text.trim() }
        }
        val prefixes = chat.filter { it.kind == LineKind.MESSAGE }.mapNotNull { Usernames.prefixName(it.text) }
        val prefixCounts = prefixes.groupingBy { Usernames.key(it) }.eachCount()
        for (name in prefixes) {
            val key = Usernames.key(name)
            if ((prefixCounts[key] ?: 0) >= 2) found.getOrPut(key) { name }
        }
        return found.values.take(MAX_NAMES)
    }
}
