package app.parlance.prototype.assist

/**
 * Guesses who sent a line from where it sits in the conversation: chat apps put your own
 * messages on the right and theirs on the left (the other way round in right-to-left
 * languages). It is only a guess, and the panel says so.
 */
object SenderGuess {

    /** Lines at least this wide (as a share of the conversation) can't be placed left or right. */
    const val FULL_WIDTH_SHARE = 0.85

    /** One side's gap must beat the other's by this share of the conversation's width. */
    const val SIDE_MARGIN_SHARE = 0.06

    /**
     * [area] is the conversation itself, not the whole window: on the Fold's inner screen many
     * apps show the chat list beside the conversation, and the window's middle would mislead.
     */
    fun guess(line: Box, area: Box, rtl: Boolean = false): Sender {
        if (area.isEmpty) return Sender.UNKNOWN
        val inside = line.intersect(area) ?: return Sender.UNKNOWN
        if (inside.width >= FULL_WIDTH_SHARE * area.width) return Sender.UNKNOWN
        val leftGap = inside.left - area.left
        val rightGap = area.right - inside.right
        val difference = (leftGap - rightGap).toDouble() / area.width
        val onRight = when {
            difference >= SIDE_MARGIN_SHARE -> true
            difference <= -SIDE_MARGIN_SHARE -> false
            else -> return Sender.UNKNOWN
        }
        return if (onRight != rtl) Sender.ME else Sender.THEM
    }
}
