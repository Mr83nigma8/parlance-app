package app.parlance.feature.reply

import app.parlance.core.gateway.Speaker

/** One message the person pasted, and who sent it. [toString] leaves the text out. */
data class PastedMessage(val speaker: Speaker, val text: String) {
    override fun toString(): String = "PastedMessage(speaker=$speaker, ${text.length} characters)"
}

/**
 * Reads a pasted conversation. Each non-blank line is one message. A line that starts with "Me:"
 * or "Them:" (in any capitals) names its sender. Lines without a label belong to whoever the last
 * label named, or to the other person before any label, because the reply is usually to them.
 * A label alone on a line names the sender of the lines below it.
 */
object ConversationParser {

    private val label = Regex("""^\s*(me|them)\s*:""", RegexOption.IGNORE_CASE)

    fun parse(text: String): List<PastedMessage> {
        val messages = ArrayList<PastedMessage>()
        var speaker = Speaker.THEM
        for (line in text.lines()) {
            val match = label.find(line)
            val body = if (match == null) {
                line
            } else {
                speaker = if (match.groupValues[1].equals("me", ignoreCase = true)) Speaker.ME else Speaker.THEM
                line.substring(match.range.last + 1)
            }
            val content = body.trim()
            if (content.isNotEmpty()) messages += PastedMessage(speaker, content)
        }
        return messages
    }

    /**
     * The conversation rewritten with a label on every message, and message [index] switched to
     * the other person. Labelling every line keeps the other messages where they were.
     */
    fun withSpeakerSwitched(text: String, index: Int): String {
        val messages = parse(text)
        if (index !in messages.indices) return text
        return messages.mapIndexed { i, message ->
            val speaker = if (i == index) message.speaker.other else message.speaker
            "${labelFor(speaker)}: ${message.text}"
        }.joinToString("\n")
    }

    private fun labelFor(speaker: Speaker): String = when (speaker) {
        Speaker.ME -> "Me"
        Speaker.THEM -> "Them"
    }
}
