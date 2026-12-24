package app.parlance.feature.chatcheck

import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.Sender
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The original line lets us preserve a correction only while that line stays unchanged. */
internal data class ChatLine(val original: String, val message: ChatMessage, val dated: Boolean) {
    override fun toString() = "ChatLine()"
}

private val speaker = Regex("""^(me|them|not sure)\s*:\s*""", RegexOption.IGNORE_CASE)

// Optional ISO date, 24-hour or am/pm clock, optional seconds and UTC offset. Clock-only
// values represent elapsed time within one day. They are never compared to today's date.
private val timePrefix = Regex(
    """^\[?(?:(\d{4}-\d{2}-\d{2})[ T])?(\d{1,2}):(\d{2})(?::(\d{2}))?""" +
        """(?:\s*([ap]m))?(Z|[+-]\d{2}:\d{2})?\]?\s+(?:[-–]\s+)?""",
    RegexOption.IGNORE_CASE,
)

internal fun parseChat(text: String, previous: List<ChatLine> = emptyList()): List<ChatLine> =
    text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.mapIndexed { index, line ->
        previous.getOrNull(index)?.takeIf { it.original == line } ?: parseLine(line)
    }.toList()

private fun parseLine(line: String): ChatLine {
    // A label can precede the time or follow it. Never infer a sender from a name or a neighbor.
    val first = speaker.find(line)
    val rest = line.drop(first?.value?.length ?: 0)
    val time = timePrefix.find(rest)
    val parts = time?.groupValues
    val dated = parts != null && parts[1].isNotEmpty()
    val timestamp = if (parts == null) null else try {
        val hour = parts[2].toInt()
        val period = parts[5].lowercase()
        val hour24 = when {
            period.isEmpty() -> hour
            hour !in 1..12 -> throw DateTimeException("Invalid clock hour")
            else -> hour % 12 + if (period == "pm") 12 else 0
        }
        val clock = LocalTime.of(hour24, parts[3].toInt(), parts[4].toIntOrNull() ?: 0)
        val day = if (dated) LocalDate.parse(parts[1]) else LocalDate.ofEpochDay(0)
        val zone = when {
            parts[6].isNotEmpty() -> ZoneOffset.of(parts[6].uppercase())
            dated -> ZoneId.systemDefault()
            else -> ZoneOffset.UTC
        }
        day.atTime(clock).atZone(zone).toInstant()
    } catch (_: DateTimeException) {
        null // Keep malformed prefixes as message text.
    }
    val body = if (timestamp == null) rest else rest.drop(checkNotNull(time).value.length)
    val label = first ?: speaker.find(body)
    val sender = when (label?.groupValues?.get(1)?.lowercase()) {
        "me" -> Sender.ME
        "them" -> Sender.THEM
        else -> Sender.UNKNOWN
    }
    val message = if (first == null && label != null) body.drop(label.value.length) else body
    return if (message.isBlank()) ChatLine(line, ChatMessage(Sender.UNKNOWN, line), false)
    else ChatLine(line, ChatMessage(sender, message, timestamp), dated && timestamp != null)
}
