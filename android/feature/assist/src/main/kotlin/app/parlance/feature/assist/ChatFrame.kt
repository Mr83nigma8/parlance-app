package app.parlance.feature.assist

import app.parlance.core.common.ChatSource
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Which screen a chat-area frame is for (issue #61): the Galaxy Z Fold8's cover screen or its inner
 * screen, upright or sideways. Frames are kept for each, because a chat sits in a different place on
 * each. Worked out from the window's size, never from the phone's model, so the Fold8 Ultra and
 * other phones work too.
 */
data class ScreenKind(val inner: Boolean, val landscape: Boolean) {

    /** How it's written in the frames file, such as "cover-portrait". */
    val storageName: String
        get() = (if (inner) "inner" else "cover") + "-" + (if (landscape) "landscape" else "portrait")

    companion object {
        /** A screen at least this many dp wide on its shorter side is the inner screen (or a tablet). */
        const val INNER_MIN_DP = 600

        fun of(widthPx: Int, heightPx: Int, density: Float): ScreenKind {
            val shorterDp = minOf(widthPx, heightPx) / density
            return ScreenKind(inner = shorterDp >= INNER_MIN_DP, landscape = widthPx > heightPx)
        }
    }
}

/**
 * A chat area as shares of the screen, from 0 to 1, so it fits the same screen at any display
 * resolution. Only this, the app or website and the screen are stored for a frame.
 */
data class FrameRect(val left: Double, val top: Double, val right: Double, val bottom: Double) {

    /** The area in pixels on [screen] (the whole display). */
    fun toBox(screen: Box): Box = Box(
        screen.left + (left * screen.width).roundToInt(),
        screen.top + (top * screen.height).roundToInt(),
        screen.left + (right * screen.width).roundToInt(),
        screen.top + (bottom * screen.height).roundToInt(),
    )

    /** Four numbers with four decimals, such as "0.0400,0.1200,0.9600,0.8800". */
    fun encode(): String = listOf(left, top, right, bottom).joinToString(",") { String.format(Locale.ROOT, "%.4f", it) }

    companion object {
        /** [box] as shares of [screen]; null if the screen has no size. */
        fun of(box: Box, screen: Box): FrameRect? {
            if (screen.isEmpty) return null
            fun share(value: Int, start: Int, size: Int) = ((value - start).toDouble() / size).coerceIn(0.0, 1.0)
            val rect = FrameRect(
                share(box.left, screen.left, screen.width),
                share(box.top, screen.top, screen.height),
                share(box.right, screen.left, screen.width),
                share(box.bottom, screen.top, screen.height),
            )
            return rect.takeIf { it.left < it.right && it.top < it.bottom }
        }

        /** What [encode] wrote, or null for anything else. */
        fun decode(text: String?): FrameRect? {
            val parts = text?.split(',') ?: return null
            if (parts.size != 4) return null
            val values = parts.map { it.trim().toDoubleOrNull() ?: return null }
            if (values.any { it.isNaN() || it < 0.0 || it > 1.0 }) return null
            if (values[0] >= values[2] || values[1] >= values[3]) return null
            return FrameRect(values[0], values[1], values[2], values[3])
        }
    }
}

/**
 * Which frame: an app, by its package name, or in a web browser a website, by its domain; on one
 * [screen]. A browser whose website Parlance couldn't tell gets a frame of its own. [toString] shows
 * only the screen.
 */
data class FrameKey(val target: String, val screen: ScreenKind) {

    /** The preferences key, such as "inner-portrait|site:example.com" or "cover-portrait|app:com.example.chat". */
    val storageName: String get() = "${screen.storageName}|$target"

    override fun toString(): String = "FrameKey(screen=${screen.storageName})"

    companion object {
        fun of(source: ChatSource, screen: ScreenKind): FrameKey =
            FrameKey(source.site?.let { "site:$it" } ?: "app:${source.app}", screen)
    }
}

/** What a touch on the frame grabs. */
enum class FrameHandle { MOVE, LEFT, TOP, RIGHT, BOTTOM, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

/**
 * The chat-area frame's geometry, in screen pixels (issue #61). Pure Kotlin, so it's tested on the
 * plain JVM at the Fold8's cover and inner sizes.
 */
object ChatFrameGeometry {

    /** A frame covering at least this share of the usable screen means "the whole screen". */
    const val WHOLE_SCREEN_SHARE = 0.95

    /**
     * The frame the first time in an app or website: the conversation Parlance found by itself, if
     * it's big enough, or else the middle of the screen, clear of a typical title bar and message box.
     */
    fun startingFrame(area: Box, conversation: Box?, minSize: Int): Box {
        val found = conversation?.intersect(area)
        if (found != null && found.width >= minSize && found.height >= minSize) return found
        val sideMargin = (area.width * 0.04).roundToInt()
        val topMargin = (area.height * 0.12).roundToInt()
        val bottomMargin = (area.height * 0.14).roundToInt()
        return fit(Box(area.left + sideMargin, area.top + topMargin, area.right - sideMargin, area.bottom - bottomMargin), area, minSize)
    }

    /**
     * What a touch at ([x], [y]) grabs: a corner within [reach] of it; an edge within [reach]
     * outside the frame or half of it inside; anywhere else inside the frame moves it. Null outside.
     */
    fun hit(frame: Box, x: Int, y: Int, reach: Int): FrameHandle? {
        fun near(a: Int, b: Int) = abs(a - b) <= reach
        val corner = when {
            near(x, frame.left) && near(y, frame.top) -> FrameHandle.TOP_LEFT
            near(x, frame.right) && near(y, frame.top) -> FrameHandle.TOP_RIGHT
            near(x, frame.left) && near(y, frame.bottom) -> FrameHandle.BOTTOM_LEFT
            near(x, frame.right) && near(y, frame.bottom) -> FrameHandle.BOTTOM_RIGHT
            else -> null
        }
        if (corner != null) return corner
        val inner = reach / 2
        val alongX = x in frame.left - reach..frame.right + reach
        val alongY = y in frame.top - reach..frame.bottom + reach
        return when {
            alongY && x in frame.left - reach..frame.left + inner -> FrameHandle.LEFT
            alongY && x in frame.right - inner..frame.right + reach -> FrameHandle.RIGHT
            alongX && y in frame.top - reach..frame.top + inner -> FrameHandle.TOP
            alongX && y in frame.bottom - inner..frame.bottom + reach -> FrameHandle.BOTTOM
            frame.containsPoint(x, y) -> FrameHandle.MOVE
            else -> null
        }
    }

    /**
     * [start] after dragging [handle] by ([dx], [dy]): edges stop at [area]'s sides and never make
     * the frame smaller than [minSize] across; a moved frame keeps its size and stays inside [area].
     */
    fun drag(start: Box, handle: FrameHandle, dx: Int, dy: Int, area: Box, minSize: Int): Box {
        if (handle == FrameHandle.MOVE) {
            val x = (start.left + dx).coerceIn(area.left, maxOf(area.left, area.right - start.width))
            val y = (start.top + dy).coerceIn(area.top, maxOf(area.top, area.bottom - start.height))
            return Box(x, y, x + minOf(start.width, area.width), y + minOf(start.height, area.height))
        }
        var left = start.left
        var top = start.top
        var right = start.right
        var bottom = start.bottom
        val size = minOf(minSize, area.width, area.height)
        if (handle == FrameHandle.LEFT || handle == FrameHandle.TOP_LEFT || handle == FrameHandle.BOTTOM_LEFT) {
            left = (start.left + dx).coerceIn(area.left, maxOf(area.left, start.right - size))
        }
        if (handle == FrameHandle.RIGHT || handle == FrameHandle.TOP_RIGHT || handle == FrameHandle.BOTTOM_RIGHT) {
            right = (start.right + dx).coerceIn(minOf(area.right, start.left + size), area.right)
        }
        if (handle == FrameHandle.TOP || handle == FrameHandle.TOP_LEFT || handle == FrameHandle.TOP_RIGHT) {
            top = (start.top + dy).coerceIn(area.top, maxOf(area.top, start.bottom - size))
        }
        if (handle == FrameHandle.BOTTOM || handle == FrameHandle.BOTTOM_LEFT || handle == FrameHandle.BOTTOM_RIGHT) {
            bottom = (start.bottom + dy).coerceIn(minOf(area.bottom, start.top + size), area.bottom)
        }
        return Box(left, top, right, bottom)
    }

    /**
     * [frame] made to fit [area]: no bigger than it, at least [minSize] across where the area allows,
     * and moved inside it. Used for a remembered frame and after a fold, unfold or rotation.
     */
    fun fit(frame: Box, area: Box, minSize: Int): Box {
        val width = frame.width.coerceIn(minOf(minSize, area.width), area.width)
        val height = frame.height.coerceIn(minOf(minSize, area.height), area.height)
        val left = frame.left.coerceIn(area.left, area.right - width)
        val top = frame.top.coerceIn(area.top, area.bottom - height)
        return Box(left, top, left + width, top + height)
    }

    /**
     * True when the buttons go at the top of [area]: they sit at the bottom unless the frame reaches
     * into the [barHeight] plus [gap] they take there and leaves that much free at the top.
     */
    fun barOnTop(frame: Box, area: Box, barHeight: Int, gap: Int): Boolean {
        val needed = barHeight + 2 * gap
        val overlapsBottom = frame.bottom > area.bottom - needed
        val freeAtTop = frame.top >= area.top + needed
        return overlapsBottom && freeAtTop
    }

    /** True when [frame] covers nearly all of [area]: Parlance then finds the conversation itself, as before. */
    fun coversWhole(frame: Box, area: Box): Boolean {
        if (area.isEmpty) return true
        val inside = frame.intersect(area) ?: return false
        return inside.width.toLong() * inside.height >= WHOLE_SCREEN_SHARE * area.width.toLong() * area.height
    }

    /**
     * Where to cut a screenshot of [pictureWidth] by [pictureHeight] pixels down to [frame], given the
     * whole display [screen] and its usable [area]. Null to read all of it: when the frame covers the
     * whole screen, or the picture isn't the screen's size (only an app in split screen was shared).
     */
    fun cropFor(frame: Box, screen: Box, area: Box, pictureWidth: Int, pictureHeight: Int): Box? {
        if (coversWhole(frame, area)) return null
        if (abs(pictureWidth - screen.width) > SIZE_SLACK || abs(pictureHeight - screen.height) > SIZE_SLACK) return null
        val crop = Box(frame.left - screen.left, frame.top - screen.top, frame.right - screen.left, frame.bottom - screen.top)
            .intersect(Box(0, 0, pictureWidth, pictureHeight))
        return crop?.takeIf { !it.isEmpty }
    }

    /** Pixels a captured picture may differ from the screen's size and still be the whole screen. */
    private const val SIZE_SLACK = 2
}
