package app.parlance.feature.assist

/**
 * A rectangle in screen pixels (right and bottom are exclusive). Plain Kotlin rather than
 * android.graphics.Rect, so the reading logic runs in plain JVM tests.
 */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
    val isEmpty: Boolean get() = width <= 0 || height <= 0

    fun contains(other: Box): Boolean =
        other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom

    /** True if the point ([x], [y]) is inside the box. */
    fun containsPoint(x: Int, y: Int): Boolean = x >= left && x < right && y >= top && y < bottom

    fun intersects(other: Box): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    /** The overlapping part of two boxes, or null if they don't overlap. */
    fun intersect(other: Box): Box? =
        if (intersects(other)) {
            Box(maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom))
        } else {
            null
        }

    fun union(other: Box): Box =
        Box(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
}

/**
 * One node of another app's accessibility tree, copied into plain Kotlin by [NodeSnapshot].
 *
 * [text] and [description] are always null for [sensitive] nodes: the text of password
 * fields and of anything you can type in is never copied. toString() leaves text out, so a
 * stray log line can't leak a chat.
 */
class ScreenNode(
    val bounds: Box,
    val text: String? = null,
    val description: String? = null,
    val visible: Boolean = true,
    /** A password field or a field you can type in (see [SensitiveFieldFilter]). */
    val sensitive: Boolean = false,
    /** A field you can type in, such as the message box under a chat. */
    val editable: Boolean = false,
    /** Scrolls, or is a list (Android lists report themselves even when everything fits). */
    val list: Boolean = false,
    val clickable: Boolean = false,
    val children: List<ScreenNode> = emptyList(),
) {
    override fun toString(): String = "ScreenNode(bounds=$bounds, children=${children.size})"
}

/** Who probably sent a line. */
enum class Sender { ME, THEM, UNKNOWN }

/** How the sender was decided, so the panel can say how sure it is. */
enum class SenderBasis {
    /** Guessed from where the line sits on screen (or the default for shared text). */
    GUESS,

    /** Written in shared text as "Me:" or "Them:". */
    LABEL,

    /** Set by tapping the line. */
    CHOSEN,
}

enum class LineKind {
    /** A chat message. */
    MESSAGE,

    /** A time, date, read receipt or button label: left out of the chat. */
    LABEL,

    /** Text outside the conversation, such as the app's title bar or anything outside the chat area's frame: left out of the chat. */
    OUTSIDE,
}

/** One line of text that was read. Its text stays in memory only and is never logged. */
class ChatLine(
    val text: String,
    val kind: LineKind,
    val sender: Sender,
    val basis: SenderBasis = SenderBasis.GUESS,
    val bounds: Box? = null,
) {
    fun withSender(newSender: Sender): ChatLine = ChatLine(text, kind, newSender, SenderBasis.CHOSEN, bounds)

    override fun toString(): String = "ChatLine(kind=$kind, sender=$sender, basis=$basis, length=${text.length})"
}
