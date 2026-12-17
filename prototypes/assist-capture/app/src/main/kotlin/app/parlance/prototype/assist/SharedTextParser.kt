package app.parlance.prototype.assist

/**
 * Reads text shared from another app, one message per line, the same way Parlance's reply
 * screen does: lines starting "Me:" or "Them:" name the sender, and unlabeled lines follow
 * the last label ("Them" before any label, marked as a guess).
 */
object SharedTextParser {

    private val label = Regex("(me|them)\\s?:\\s?(.*)", RegexOption.IGNORE_CASE)

    fun parse(text: String): List<ChatLine> {
        var sender = Sender.THEM
        var basis = SenderBasis.GUESS
        val lines = mutableListOf<ChatLine>()
        for (raw in text.lines()) {
            val line = TextCleanup.normalize(raw)
            if (line.isEmpty()) continue
            val match = label.matchEntire(line)
            val body = if (match != null) {
                sender = if (match.groupValues[1].equals("me", ignoreCase = true)) Sender.ME else Sender.THEM
                basis = SenderBasis.LABEL
                match.groupValues[2].trim()
            } else {
                line
            }
            if (body.isNotEmpty()) lines += ChatLine(body, LineKind.MESSAGE, sender, basis)
        }
        return lines
    }
}
