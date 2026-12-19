package app.parlance.core.gateway

/**
 * A request for reply suggestions that already fits every limit in [ReplyLimits].
 * [toString] leaves the conversation and the names out.
 *
 * @property messages the messages that will be sent, cleaned and split to fit.
 * @property count how many suggestions to ask for.
 * @property leftOutMessages how many of the oldest messages didn't fit, in full or in part.
 * @property names people's names to hide from Gemini; placeholders stand in for them.
 */
class PreparedReplyRequest internal constructor(
    val messages: List<ConversationMessage>,
    val goal: ReplyGoal,
    val tone: ReplyTone,
    val count: Int,
    val leftOutMessages: Int,
    val names: List<String>,
) {
    override fun toString(): String =
        "PreparedReplyRequest(${messages.size} messages, ${names.size} names, goal=$goal, tone=$tone, " +
            "count=$count, leftOut=$leftOutMessages)"
}

/** Turns the person's labelled messages into a request that fits [ReplyLimits]. */
object ReplyRequestBuilder {

    /**
     * Cleans each message (trimmed, blank ones dropped), splits any longer than
     * [ReplyLimits.MAX_MESSAGE_LENGTH] into consecutive parts, and keeps the most recent messages
     * that fit [ReplyLimits.MAX_MESSAGES] and [ReplyLimits.MAX_CONVERSATION_BYTES]: the latest
     * messages matter most for a reply. [names] are trimmed, and blank or overlong ones dropped.
     * Returns null when no message has any text.
     */
    fun build(
        messages: List<ConversationMessage>,
        goal: ReplyGoal,
        tone: ReplyTone,
        count: Int = ReplyLimits.MAX_SUGGESTIONS,
        names: List<String> = emptyList(),
    ): PreparedReplyRequest? {
        require(count in 1..ReplyLimits.MAX_SUGGESTIONS) {
            "Ask for 1 to ${ReplyLimits.MAX_SUGGESTIONS} suggestions."
        }
        val parts = ArrayList<Part>()
        messages.forEachIndexed { index, message ->
            for (piece in splitLongText(message.text.trimForGateway(), ReplyLimits.MAX_MESSAGE_LENGTH)) {
                parts += Part(index, message.speaker, piece)
            }
        }
        if (parts.isEmpty()) return null

        var first = maxOf(0, parts.size - ReplyLimits.MAX_MESSAGES)
        // Bytes as quoted: the list's brackets, each message, and a comma between each pair. Exact,
        // because that's how the list is written (see encodeConversation).
        val sizes = parts.map { utf8Size(GeminiJson.encodeToString(MessageDto.serializer(), it.dto)) }
        var total = 2 + sizes.subList(first, sizes.size).sum() + (parts.size - first - 1)
        while (total > ReplyLimits.MAX_CONVERSATION_BYTES && first < parts.lastIndex) {
            total -= sizes[first] + 1
            first++
        }
        return PreparedReplyRequest(
            messages = parts.subList(first, parts.size).map { ConversationMessage(it.speaker, it.text) },
            goal = goal,
            tone = tone,
            count = count,
            leftOutMessages = parts.subList(0, first).map { it.messageIndex }.distinct().size,
            names = cleanNames(names),
        )
    }

    private class Part(val messageIndex: Int, val speaker: Speaker, val text: String) {
        val dto = MessageDto(speaker.wireName, text)
    }
}

/** Names to hide, trimmed, with blank or overlong ones dropped, up to [ReplyLimits.MAX_NAMES]. */
internal fun cleanNames(names: List<String>): List<String> = names
    .map { it.trimForGateway() }
    .filter { it.isNotEmpty() && it.length <= ReplyLimits.MAX_NAME_LENGTH }
    .distinct()
    .take(ReplyLimits.MAX_NAMES)

internal fun utf8Size(text: String): Int = text.encodeToByteArray().size

/** The messages as the JSON list that's quoted to Gemini: [{"from":"them","text":"…"},…]. */
internal fun encodeConversation(messages: List<MessageDto>): String =
    messages.joinToString(separator = ",", prefix = "[", postfix = "]") {
        GeminiJson.encodeToString(MessageDto.serializer(), it)
    }

/**
 * Trims what JavaScript's String.trim() removes, as the gateway did (including U+FEFF), as well as
 * everything Kotlin counts as whitespace.
 */
internal fun String.trimForGateway(): String = trim { it.isWhitespace() || it == '\uFEFF' }

/**
 * Splits [text] into parts of at most [maxLength] UTF-16 units, breaking after whitespace where it
 * can and never inside a surrogate pair. Parts are trimmed, and empty ones are dropped.
 */
internal fun splitLongText(text: String, maxLength: Int): List<String> {
    require(maxLength >= 2) { "maxLength must leave room for a surrogate pair." }
    val parts = ArrayList<String>()
    var start = 0
    while (text.length - start > maxLength) {
        val hardEnd = start + maxLength
        val lowestBreak = start + maxLength / 2
        var end = hardEnd
        while (end > lowestBreak && !text[end - 1].isWhitespace()) end--
        if (end <= lowestBreak) {
            // No space in the second half of the window: cut there, but not between a surrogate pair.
            end = if (text[hardEnd - 1].isHighSurrogate()) hardEnd - 1 else hardEnd
        }
        parts.addTrimmed(text.substring(start, end))
        start = end
    }
    parts.addTrimmed(text.substring(start))
    return parts
}

private fun MutableList<String>.addTrimmed(piece: String) {
    val trimmed = piece.trimForGateway()
    if (trimmed.isNotEmpty()) add(trimmed)
}
