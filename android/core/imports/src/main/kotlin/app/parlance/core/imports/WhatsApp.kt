package app.parlance.core.imports

import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId

enum class DateOrder { DAY_FIRST, MONTH_FIRST }

object WhatsApp {
    private val header = Regex(
        """^\[?(\d{1,2})[/.-](\d{1,2})[/.-](\d{4}|\d{2}),?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?[ \u202F\u00A0]*([AP]M)?(?:\]\s*|\s+-\s)(.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val looksLikeHeader = Regex("""^\[?\d{1,2}[/.-]\d{1,2}[/.-]""")
    private val media = Regex("""(?i)^(?:<media omitted>|(?:image|video|audio|sticker|document|gif|contact card) omitted|<attached:.*>)(?:\n.*)?$""", RegexOption.DOT_MATCHES_ALL)
    private const val EDIT = "<This message was edited>"

    /** Slash dates that stay ambiguous default to month first, with a warning for the caller. */
    fun parse(input: String, zone: ZoneId, order: DateOrder? = null): ImportedChat {
        val chat = ChatBuilder(Source.WHATSAPP)
        var inferred: DateOrder? = null
        var first = 0
        if (order == null) {
            for ((index, raw) in input.lineSequence().withIndex()) {
                val fields = header.matchEntire(clean(raw))?.groupValues ?: continue
                if (first == 0) first = index + 1
                val a = fields[1].toInt()
                val b = fields[2].toInt()
                val hint = when {
                    a in 13..31 && b in 1..12 -> DateOrder.DAY_FIRST
                    b in 13..31 && a in 1..12 -> DateOrder.MONTH_FIRST
                    else -> continue
                }
                if (inferred == null) inferred = hint
                if (inferred != hint) chat.warn(index + 1, Problem.MIXED_DATES)
            }
            if (inferred == null && first != 0) chat.warn(first, Problem.AMBIGUOUS_DATE)
        }
        val dayFirst = (order ?: inferred) == DateOrder.DAY_FIRST
        var stamp: java.time.Instant? = null
        val body = StringBuilder()
        fun flush() {
            val time = stamp ?: return
            chat.messages += message(chat, time, body.toString())
            body.setLength(0)
            stamp = null
        }
        for ((index, raw) in input.lineSequence().withIndex()) {
            val line = clean(raw)
            val fields = header.matchEntire(line)?.groupValues
            if (fields == null) {
                if (looksLikeHeader.containsMatchIn(line)) {
                    flush()
                    chat.warn(index + 1)
                } else if (stamp != null) {
                    body.append('\n').append(line)
                } else if (line.isNotBlank()) chat.warn(index + 1)
                continue
            }
            flush()
            val year = fields[3].toInt() + if (fields[3].length == 2) 2000 else 0
            val hour = fields[4].toInt()
            val ampm = fields[7]
            if (ampm.isNotEmpty() && hour !in 1..12) {
                chat.warn(index + 1)
                continue
            }
            val h24 = if (ampm.isEmpty()) hour else hour % 12 + if (ampm.equals("PM", true)) 12 else 0
            try {
                stamp = LocalDateTime.of(
                    year, fields[if (dayFirst) 2 else 1].toInt(), fields[if (dayFirst) 1 else 2].toInt(),
                    h24, fields[5].toInt(), fields[6].toIntOrNull() ?: 0,
                ).atZone(zone).toInstant()
                body.append(fields[8])
            } catch (_: DateTimeException) {
                chat.warn(index + 1)
            }
        }
        flush()
        return chat.finish()
    }

    private fun clean(s: String) = s.removePrefix("\uFEFF").replace("\u200E", "")

    private fun message(chat: ChatBuilder, time: java.time.Instant, raw: String): ImportedMessage {
        val line = raw.trimEnd()
        val prefix = line.substringBefore('\n')
        val split = prefix.indexOf(": ")
        if (split <= 0 || prefix.startsWith("Messages and calls are end-to-end") ||
            prefix.substring(0, split).contains(" changed the subject", ignoreCase = true)
        ) {
            return ImportedMessage(null, time, line, MessageKind.SYSTEM)
        }
        val name = prefix.substring(0, split).trim()
        val content = line.substring(split + 2)
        val edited = content.endsWith(EDIT)
        val text = content.removeSuffix(EDIT).trimEnd()
        val kind = when {
            media.matches(text) -> MessageKind.MEDIA
            text == "This message was deleted" || text == "You deleted this message" -> MessageKind.DELETED
            else -> MessageKind.TEXT
        }
        return ImportedMessage(chat.person(name), time, text, kind, edited)
    }
}
