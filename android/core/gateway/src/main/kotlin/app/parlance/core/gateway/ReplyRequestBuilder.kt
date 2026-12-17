package app.parlance.core.gateway

/**
 * A request for POST /v1/replies that already fits every limit the gateway enforces.
 * [toString] leaves the conversation out.
 *
 * @property messages the messages that will be sent, cleaned and split the way the gateway needs.
 * @property count how many suggestions to ask for.
 * @property leftOutMessages how many of the oldest messages didn't fit, in full or in part.
 */
class PreparedReplyRequest internal constructor(
    val messages: List<ConversationMessage>,
    val goal: ReplyGoal,
    val tone: ReplyTone,
    val count: Int,
    val leftOutMessages: Int,
    internal val body: String,
) {
    override fun toString(): String =
        "PreparedReplyRequest(${messages.size} messages, goal=$goal, tone=$tone, count=$count, leftOut=$leftOutMessages)"
}

/** Turns the person's labelled messages into a request the gateway accepts. */
object ReplyRequestBuilder {

    /**
     * Cleans each message the way the gateway does (trimmed, blank ones dropped), splits any longer
     * than [GatewayLimits.MAX_MESSAGE_LENGTH] into consecutive parts, and keeps the most recent
     * messages that fit [GatewayLimits.MAX_MESSAGES] and [GatewayLimits.MAX_BODY_BYTES]: the latest
     * messages matter most for a reply. Returns null when no message has any text.
     */
    fun build(
        messages: List<ConversationMessage>,
        goal: ReplyGoal,
        tone: ReplyTone,
        count: Int = GatewayLimits.MAX_SUGGESTIONS,
    ): PreparedReplyRequest? {
        require(count in 1..GatewayLimits.MAX_SUGGESTIONS) {
            "The gateway accepts 1 to ${GatewayLimits.MAX_SUGGESTIONS} suggestions."
        }
        val parts = ArrayList<Part>()
        messages.forEachIndexed { index, message ->
            for (piece in splitLongText(message.text.trimForGateway(), GatewayLimits.MAX_MESSAGE_LENGTH)) {
                parts += Part(index, message.speaker, piece)
            }
        }
        if (parts.isEmpty()) return null

        var first = maxOf(0, parts.size - GatewayLimits.MAX_MESSAGES)
        // Bytes as sent: the body with no messages, plus each message and a comma between each pair.
        val sizes = parts.map { utf8Size(GatewayJson.encodeToString(MessageDto.serializer(), it.dto)) }
        var total = utf8Size(encode(emptyList(), goal, tone, count)) +
            sizes.subList(first, sizes.size).sum() + (parts.size - first - 1)
        while (total > GatewayLimits.MAX_BODY_BYTES && first < parts.lastIndex) {
            total -= sizes[first] + 1
            first++
        }
        var body = encode(parts.subList(first, parts.size), goal, tone, count)
        // The count above is exact; this only guarantees the gateway never gets a body it refuses.
        while (utf8Size(body) > GatewayLimits.MAX_BODY_BYTES && first < parts.lastIndex) {
            first++
            body = encode(parts.subList(first, parts.size), goal, tone, count)
        }
        return PreparedReplyRequest(
            messages = parts.subList(first, parts.size).map { ConversationMessage(it.speaker, it.text) },
            goal = goal,
            tone = tone,
            count = count,
            leftOutMessages = parts.subList(0, first).map { it.messageIndex }.distinct().size,
            body = body,
        )
    }

    private class Part(val messageIndex: Int, val speaker: Speaker, val text: String) {
        val dto = MessageDto(speaker.wireName, text)
    }

    private fun encode(parts: List<Part>, goal: ReplyGoal, tone: ReplyTone, count: Int): String =
        GatewayJson.encodeToString(
            RepliesRequestDto.serializer(),
            RepliesRequestDto(ConversationDto(parts.map { it.dto }), goal.wireName, tone.wireName, count),
        )

    private fun utf8Size(text: String): Int = text.encodeToByteArray().size
}

/**
 * Trims what JavaScript's String.trim() removes, as the gateway's schema does (including U+FEFF),
 * as well as everything Kotlin counts as whitespace.
 */
internal fun String.trimForGateway(): String = trim { it.isWhitespace() || it == '﻿' }

/**
 * Splits [text] into parts of at most [maxLength] UTF-16 units (JavaScript's string length, which
 * the gateway counts), breaking after whitespace where it can and never inside a surrogate pair.
 * Parts are trimmed, and empty ones are dropped.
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
