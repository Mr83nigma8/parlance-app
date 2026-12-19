package app.parlance.feature.reply

import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.gateway.Speaker

/**
 * One message of the conversation, shown as a chat bubble. [speaker] is null while nobody knows
 * who sent it: Gemini works it out, or the owner taps it. [toString] leaves the text out.
 */
data class ChatBubble(val speaker: Speaker?, val text: String) {
    override fun toString(): String = "ChatBubble(speaker=$speaker, ${text.length} characters)"
}

/** Where the bubbles' senders came from. All of them are guesses that a tap fixes. */
enum class ChatOrigin {
    /** Parlance Assist read the chat app's window when the bubble was tapped (issue #47). */
    SCREEN_READING,

    /** Parlance Assist read one screenshot on the phone (issue #47). */
    ASSIST_SCREENSHOT,

    /** Gemini read the screenshots the owner picked (issue #51). */
    SCREENSHOTS,

    /** Gemini worked out who sent each message of pasted text (issue #51). */
    SORTED_TEXT,
}

internal fun CaptureMethod.toOrigin(): ChatOrigin = when (this) {
    CaptureMethod.SCREEN_READING -> ChatOrigin.SCREEN_READING
    CaptureMethod.SCREENSHOT -> ChatOrigin.ASSIST_SCREENSHOT
}

/**
 * The text field, read line by line. [labelled] is true when any line starts with "Me:" or "Them:".
 * A line's speaker is null when no label names it.
 */
class ParsedText(val lines: List<ChatBubble>, val labelled: Boolean) {
    override fun toString(): String = "ParsedText(${lines.size} lines, labelled=$labelled)"
}

/**
 * Reads pasted or typed text. Each non-blank line is one message. "Me:" and "Them:" are optional
 * (owner decision, 2026-12-18): text without them has no known senders, and Gemini works them out
 * when the owner asks. Text that uses them keeps the old rules: a line that starts with "Me:" or
 * "Them:" (in any capitals) names its sender, unlabelled lines below it belong to that sender too,
 * and a label alone on a line names the sender of the lines below it.
 */
object ConversationParser {

    private val label = Regex("""^\s*(me|them)\s*:""", RegexOption.IGNORE_CASE)

    /** The lines of [text]. Lines above the first label, and every line of unlabelled text, have no speaker. */
    fun parse(text: String): ParsedText {
        val lines = ArrayList<ChatBubble>()
        var speaker: Speaker? = null
        var labelled = false
        for (line in text.lines()) {
            val match = label.find(line)
            val body = if (match == null) {
                line
            } else {
                labelled = true
                speaker = if (match.groupValues[1].equals("me", ignoreCase = true)) Speaker.ME else Speaker.THEM
                line.substring(match.range.last + 1)
            }
            // Trimmed as the gateway trims, so a line of only a byte-order mark isn't a message.
            val content = body.trim { it.isWhitespace() || it == '\uFEFF' }
            if (content.isNotEmpty()) lines += ChatBubble(speaker, content)
        }
        return ParsedText(lines, labelled)
    }

    /**
     * The messages written back as text with a label on every line, which keeps each one's sender
     * and place. A message with no sender is labelled as the other person's, as unlabelled lines
     * above the first label always were.
     */
    fun labelled(messages: List<ChatBubble>): String =
        messages.joinToString("\n") { "${labelFor(it.speaker ?: Speaker.THEM)}: ${it.text}" }

    /**
     * [text] without the line that holds message [index], as [parse] counts messages, and with every
     * other line as it was. For text without labels: in labelled text, removing a label could give
     * the lines below it another sender, so labelled text is written again with [labelled] instead.
     * [text] itself when there's no such message.
     */
    fun withoutLine(text: String, index: Int): String {
        val lines = text.lines()
        var message = 0
        for ((position, line) in lines.withIndex()) {
            val body = label.find(line)?.let { line.substring(it.range.last + 1) } ?: line
            if (body.trim { it.isWhitespace() || it == '\uFEFF' }.isEmpty()) continue
            if (message == index) return (lines.take(position) + lines.drop(position + 1)).joinToString("\n")
            message++
        }
        return text
    }

    /**
     * A conversation read from the screen when the bubble was tapped, as bubbles. A message whose
     * sender Parlance couldn't guess goes with the message before it (the other person's at the
     * start), as unlabelled pasted lines do. Each message stays on one line.
     */
    fun fromCapture(messages: List<CapturedMessage>): List<ChatBubble> {
        var speaker = Speaker.THEM
        return messages.mapNotNull { message ->
            val text = message.text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
            if (text.isEmpty()) return@mapNotNull null
            speaker = when (message.sender) {
                CapturedSender.ME -> Speaker.ME
                CapturedSender.THEM -> Speaker.THEM
                CapturedSender.NOT_SURE -> speaker
            }
            ChatBubble(speaker, text)
        }
    }

    private fun labelFor(speaker: Speaker): String = when (speaker) {
        Speaker.ME -> "Me"
        Speaker.THEM -> "Them"
    }
}
