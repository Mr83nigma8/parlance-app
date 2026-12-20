package app.parlance.feature.assist

/** One line of text that on-device text recognition found in a picture. */
class RecognizedLine(val text: String, val bounds: Box) {
    override fun toString(): String = "RecognizedLine(bounds=$bounds, length=${text.length})"
}

/** A block of lines text recognition grouped together, usually one chat bubble. */
class RecognizedBlock(val lines: List<RecognizedLine>)

/** Turns text recognition results from a screenshot or a shared picture into chat lines. */
object ScreenshotLines {

    private class Item(val text: String, val bounds: Box, val label: Boolean)

    /**
     * Each block becomes one message (its wrapped lines joined with spaces), except lines that
     * are only a time or status, and the page's own text such as a banner or notice, which become
     * left-out labels. Text whose middle is in the
     * status bar band ([topBar] pixels) or navigation bar band ([bottomBar]) is left out too.
     * Senders are guessed from the position across the whole picture ([image]).
     */
    fun toChatLines(
        blocks: List<RecognizedBlock>,
        image: Box,
        topBar: Int = 0,
        bottomBar: Int = 0,
        rtl: Boolean = false,
    ): List<ChatLine> {
        val items = mutableListOf<Item>()
        for (block in blocks) {
            val content = mutableListOf<Pair<String, Box>>()
            for (line in block.lines) {
                val text = TextCleanup.normalize(line.text)
                if (text.isEmpty()) continue
                val kind = TextCleanup.labelKind(text)
                if (kind == TextCleanup.LabelKind.TIME_OR_STATUS || kind == TextCleanup.LabelKind.PAGE) {
                    items += Item(text, line.bounds, label = true)
                } else {
                    content += text to line.bounds
                }
            }
            if (content.isNotEmpty()) {
                val bounds = content.map { it.second }.reduce { a, b -> a.union(b) }
                val joined = content.joinToString(" ") { it.first }
                // A notice or banner often wraps over several lines of one block (issue #61).
                items += Item(joined, bounds, label = TextCleanup.labelKind(joined) == TextCleanup.LabelKind.PAGE)
            }
        }
        return LineOrdering.order(items, rtl) { it.bounds }.map { item ->
            val inBars = item.bounds.centerY < image.top + topBar || item.bounds.centerY >= image.bottom - bottomBar
            when {
                inBars -> ChatLine(item.text, LineKind.OUTSIDE, Sender.UNKNOWN, bounds = item.bounds)
                item.label -> ChatLine(item.text, LineKind.LABEL, Sender.UNKNOWN, bounds = item.bounds)
                else -> {
                    val sender = SenderGuess.guess(item.bounds, image, rtl)
                    val day = TextCleanup.labelKind(item.text) == TextCleanup.LabelKind.DAY && sender == Sender.UNKNOWN
                    if (day) {
                        ChatLine(item.text, LineKind.LABEL, Sender.UNKNOWN, bounds = item.bounds)
                    } else {
                        ChatLine(item.text, LineKind.MESSAGE, sender, bounds = item.bounds)
                    }
                }
            }
        }
    }
}
