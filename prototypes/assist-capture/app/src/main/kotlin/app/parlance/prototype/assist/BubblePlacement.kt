package app.parlance.prototype.assist

import kotlin.math.roundToInt

/**
 * Where the floating bubble goes. The bubble remembers a side (left or right edge) and a
 * height as a share of the usable screen, not raw pixels, so after a fold, unfold or rotation
 * it lands on the same edge at the same relative height, and is always clamped fully on screen.
 * All values are pixels; [Box] areas are the screen minus the status bar, navigation bar and
 * camera cutout.
 */
object BubblePlacement {

    enum class Side { LEFT, RIGHT }

    data class Spot(val side: Side, val heightShare: Double)

    data class Position(val x: Int, val y: Int)

    /** Moves a top-left position so the whole bubble is inside [area] (top-left if it can't fit). */
    fun clamp(x: Int, y: Int, width: Int, height: Int, area: Box): Position {
        val maxX = area.right - width
        val maxY = area.bottom - height
        return Position(
            if (maxX < area.left) area.left else x.coerceIn(area.left, maxX),
            if (maxY < area.top) area.top else y.coerceIn(area.top, maxY),
        )
    }

    /** Where a released bubble settles: the nearer edge, at the height it was dropped. */
    fun dock(x: Int, y: Int, width: Int, height: Int, area: Box): Spot {
        val position = clamp(x, y, width, height, area)
        val side = if (position.x + width / 2 < area.centerX) Side.LEFT else Side.RIGHT
        val range = area.height - height
        val share = if (range <= 0) 0.0 else (position.y - area.top).toDouble() / range
        return Spot(side, share.coerceIn(0.0, 1.0))
    }

    /** Puts a docked bubble on screen, [margin] pixels from its edge. */
    fun place(spot: Spot, width: Int, height: Int, area: Box, margin: Int): Position {
        val x = if (spot.side == Side.LEFT) area.left + margin else area.right - width - margin
        val range = (area.height - height).coerceAtLeast(0)
        val y = area.top + (spot.heightShare.coerceIn(0.0, 1.0) * range).roundToInt()
        return clamp(x, y, width, height, area)
    }

    /** The "drop here to hide" target: centered, [bottomMargin] above the bottom of [area]. */
    fun dismissTarget(area: Box, size: Int, bottomMargin: Int): Box {
        val left = area.centerX - size / 2
        val top = (area.bottom - bottomMargin - size).coerceAtLeast(area.top)
        return Box(left, top, left + size, top + size)
    }

    /** True when the bubble's middle is within the target's radius plus half the bubble's radius. */
    fun isOverTarget(bubble: Box, target: Box): Boolean {
        val dx = (bubble.centerX - target.centerX).toLong()
        val dy = (bubble.centerY - target.centerY).toLong()
        val reach = (target.width / 2 + bubble.width / 4).toLong()
        return dx * dx + dy * dy <= reach * reach
    }
}
