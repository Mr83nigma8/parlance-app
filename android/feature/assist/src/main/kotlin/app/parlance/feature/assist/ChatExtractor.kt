package app.parlance.feature.assist

/** What the accessibility reader found: every line in screen order, chat and left-out text alike. */
class Extraction(
    val lines: List<ChatLine>,
    /** True if a scrolling conversation was found; false if the whole window was used. */
    val foundConversation: Boolean,
) {
    val messages: List<ChatLine> get() = lines.filter { it.kind == LineKind.MESSAGE }

    override fun toString(): String = "Extraction(lines=${lines.size}, foundConversation=$foundConversation)"
}

/**
 * Turns a copied accessibility tree into chat lines:
 * 1. collects visible text, skipping sensitive fields and everything inside them;
 * 2. finds the conversation: the scrolling list that holds most of the text, preferring the
 *    one above the message box when two panes sit side by side (the Fold's inner screen);
 * 3. puts lines in screen order, drops duplicates, and marks times, dates, read receipts,
 *    button labels and text outside the conversation as left out;
 * 4. guesses each message's sender from its position inside the conversation.
 */
object ChatExtractor {

    /** A list inside another list wins if it holds at least this share of the outer list's lines. */
    private const val INNER_LIST_SHARE = 0.6

    /** Something that holds this many other texts is the page around them, and its own text is only its title. */
    private const val PAGE_TEXTS = 5

    /** A description on a button this short is an icon label ("Send", "Video call"). */
    private const val BUTTON_LABEL_MAX_WORDS = 3

    /**
     * @param chatArea the chat-area frame the owner drew (issue #61), in screen pixels. When given, only
     *   text whose middle is inside it can be a message, senders are guessed from its sides, and
     *   Parlance doesn't look for the conversation itself.
     */
    fun extract(root: ScreenNode, rtl: Boolean = false, chatArea: Box? = null): Extraction {
        val pieces = mutableListOf<Piece>()
        val lists = mutableListOf<ListArea>()
        val messageBoxes = mutableListOf<Box>()
        collect(root, null, pieces, lists, messageBoxes)

        if (chatArea != null) {
            val ordered = LineOrdering.order(dedupe(pieces), rtl) { it.bounds }
            return Extraction(ordered.map { framedLine(it, chatArea, rtl) }, foundConversation = true)
        }
        val conversation = findConversation(pieces, lists, messageBoxes)
        val frame = conversation?.let { root.bounds.intersect(it.bounds) ?: it.bounds } ?: root.bounds

        val ordered = LineOrdering.order(dedupe(pieces), rtl) { it.bounds }
        return Extraction(ordered.map { toLine(it, conversation, frame, rtl) }, conversation != null)
    }

    /**
     * Where Parlance would find the conversation by itself, on screen: a starting point for the chat-area
     * frame (issue #61). Null if it finds no scrolling list with text.
     */
    fun conversationArea(root: ScreenNode): Box? {
        val pieces = mutableListOf<Piece>()
        val lists = mutableListOf<ListArea>()
        val messageBoxes = mutableListOf<Box>()
        collect(root, null, pieces, lists, messageBoxes)
        val conversation = findConversation(pieces, lists, messageBoxes) ?: return null
        return root.bounds.intersect(conversation.bounds)
    }

    private fun findConversation(pieces: List<Piece>, lists: List<ListArea>, messageBoxes: List<Box>): ListArea? {
        for (piece in pieces) {
            var area = piece.list
            while (area != null) {
                area.lineCount++
                area = area.parent
            }
        }
        return chooseConversation(lists.filter { it.lineCount > 0 }, messageBoxes)
    }

    private class ListArea(val bounds: Box, val parent: ListArea?) {
        var lineCount = 0

        fun isWithin(other: ListArea): Boolean {
            var area: ListArea? = this
            while (area != null) {
                if (area === other) return true
                area = area.parent
            }
            return false
        }
    }

    // Not a data class: its text must never appear in a toString().
    private class Piece(val text: String, val bounds: Box, val list: ListArea?, val buttonLabel: Boolean)

    private fun collect(
        node: ScreenNode,
        list: ListArea?,
        pieces: MutableList<Piece>,
        lists: MutableList<ListArea>,
        messageBoxes: MutableList<Box>,
    ) {
        if (node.sensitive) {
            // Never read. A visible message box still shows where the conversation is.
            if (node.editable && node.visible && !node.bounds.isEmpty) messageBoxes += node.bounds
            return
        }
        val shown = node.visible && !node.bounds.isEmpty
        val here = if (node.list && shown) ListArea(node.bounds, list).also { lists += it } else list
        val before = pieces.size
        for (child in node.children) collect(child, here, pieces, lists, messageBoxes)
        if (!shown || pieces.size - before >= PAGE_TEXTS) return
        val text = TextCleanup.normalize(node.text.orEmpty())
        if (text.isNotEmpty()) {
            pieces += Piece(text, node.bounds, here, buttonLabel = false)
            return
        }
        // Some apps only describe a message (or a photo); use a description only when
        // nothing inside the node has text of its own, so the same words aren't read twice.
        if (pieces.size > before) return
        val description = TextCleanup.normalize(node.description.orEmpty())
        if (description.isNotEmpty()) {
            val buttonLabel = node.clickable && description.split(' ').size <= BUTTON_LABEL_MAX_WORDS
            pieces += Piece(description, node.bounds, here, buttonLabel)
        }
    }

    private fun chooseConversation(candidates: List<ListArea>, messageBoxes: List<Box>): ListArea? {
        if (candidates.isEmpty()) return null
        val aboveMessageBox = candidates.filter { area ->
            messageBoxes.any { box -> coversHalfOf(area.bounds, box) && area.bounds.top < box.top }
        }
        val pool = aboveMessageBox.ifEmpty { candidates }
        var best = pool.maxBy { it.lineCount }
        while (true) {
            val inner = pool.filter { it.parent === best }.maxByOrNull { it.lineCount } ?: break
            if (inner.lineCount < INNER_LIST_SHARE * best.lineCount) break
            best = inner
        }
        return best
    }

    /** True if [area] spans at least half of [box]'s width. */
    private fun coversHalfOf(area: Box, box: Box): Boolean =
        (minOf(area.right, box.right) - maxOf(area.left, box.left)) * 2 >= box.width

    /** Drops text that repeats a line already kept at the same place (a bubble and its label). */
    private fun dedupe(pieces: List<Piece>): List<Piece> {
        val kept = mutableListOf<Piece>()
        for (piece in pieces) {
            val repeat = kept.any { other ->
                other.text == piece.text && (other.bounds.contains(piece.bounds) || piece.bounds.contains(other.bounds))
            }
            if (!repeat) kept += piece
        }
        return kept
    }

    private fun toLine(piece: Piece, conversation: ListArea?, frame: Box, rtl: Boolean): ChatLine {
        val inConversation = conversation == null || piece.list?.isWithin(conversation) == true
        if (!inConversation) return ChatLine(piece.text, LineKind.OUTSIDE, Sender.UNKNOWN, bounds = piece.bounds)
        return classify(piece, frame, rtl)
    }

    /** Inside the owner's frame when its middle is: anything else is left out, wherever it sits in the tree. */
    private fun framedLine(piece: Piece, chatArea: Box, rtl: Boolean): ChatLine {
        val inside = chatArea.containsPoint(piece.bounds.centerX, piece.bounds.centerY)
        if (!inside) return ChatLine(piece.text, LineKind.OUTSIDE, Sender.UNKNOWN, bounds = piece.bounds)
        return classify(piece, chatArea, rtl)
    }

    private fun classify(piece: Piece, frame: Box, rtl: Boolean): ChatLine {
        val sender = SenderGuess.guess(piece.bounds, frame, rtl)
        val label = TextCleanup.labelKind(piece.text)
        val isLabel = piece.buttonLabel ||
            label == TextCleanup.LabelKind.TIME_OR_STATUS ||
            label == TextCleanup.LabelKind.PAGE ||
            (label == TextCleanup.LabelKind.DAY && sender == Sender.UNKNOWN)
        return if (isLabel) {
            ChatLine(piece.text, LineKind.LABEL, Sender.UNKNOWN, bounds = piece.bounds)
        } else {
            ChatLine(piece.text, LineKind.MESSAGE, sender, bounds = piece.bounds)
        }
    }
}
