package app.parlance.core.framepick

import app.parlance.core.photoquality.ArgbImage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val COLUMNS = 8

/** Enough lines that two pictures of the same text line up wherever the page stopped. */
private const val MOST_LINES = 1024

/** How different two lines may be, over all columns, and still show the same thing. */
private const val CLOSE = 40

/** How different a line may be that hasn't moved at all. In a chat, one line of a message looks much like another. */
private const val UNCHANGED = 12

/** How many lines a place worked out over many moves may be off by. */
private const val NEARBY = 4

/**
 * How far the page moved between two pictures: positive when he scrolled down. [top] and [bottom] are the
 * lines of bars that stayed put, such as a site's menu and a row of buttons.
 */
internal class Move(val distance: Int, val score: Float, val top: Int, val bottom: Int)

/**
 * One screenshot as lines of brightness, to tell where on a page it was taken. A few kilobytes, with no
 * readable text in it.
 */
internal class ScreenLines private constructor(
    private val values: IntArray,
    private val busy: BooleanArray,
    val height: Int,
    private val pictureWidth: Int,
    private val pictureHeight: Int,
) {
    private fun sameSize(other: ScreenLines) = pictureWidth == other.pictureWidth && pictureHeight == other.pictureHeight

    private fun close(line: Int, other: ScreenLines, otherLine: Int): Boolean = difference(line, other, otherLine, CLOSE) <= CLOSE

    /** How much two lines differ, over all columns. Past [enough], how much more doesn't matter. */
    private fun difference(line: Int, other: ScreenLines, otherLine: Int, enough: Int = Int.MAX_VALUE): Int {
        val a = line * COLUMNS
        val b = otherLine * COLUMNS
        var difference = 0
        for (column in 0 until COLUMNS) {
            difference += abs(values[a + column] - other.values[b + column])
            if (difference > enough) break
        }
        return difference
    }

    /** The page hasn't moved, though something small on it may have changed: a cursor, or a banner that moves. */
    fun samePlaceAs(other: ScreenLines): Boolean {
        if (!sameSize(other)) return false
        var total = 0L
        var changed = 0
        for (index in values.indices) {
            val difference = abs(values[index] - other.values[index])
            total += difference
            if (difference > 10) changed++
        }
        if (total <= 2L * values.size && changed * 100L <= 3L * values.size) return true
        var same = 0
        var busyLines = 0
        var busySame = 0
        for (line in 0 until height) {
            val unchanged = difference(line, other, line, UNCHANGED) <= UNCHANGED
            if (unchanged) same++
            if (busy[line] || other.busy[line]) {
                busyLines++
                if (unchanged) busySame++
            }
        }
        return same * 100 >= 75 * height && busySame * 100 >= 70 * busyLines
    }

    /** Whether [line] has something on it, and isn't just background. */
    fun isBusy(line: Int): Boolean = busy[line]

    /** Whether [line] shows the same as one of [other]'s lines around [otherLine]: where a page stops is off by a little. */
    fun showsAt(line: Int, other: ScreenLines, otherLine: Int): Boolean =
        (maxOf(0, otherLine - NEARBY)..minOf(other.height - 1, otherLine + NEARBY)).any { close(line, other, it) }

    /** Lines at the top and the bottom that show the same in both pictures, allowing for a few that don't. */
    private fun bars(other: ScreenLines): Pair<Int, Int> {
        fun run(lineAt: (Int) -> Int): Int {
            var misses = 0
            var length = 0
            for (step in 0 until height) {
                val line = lineAt(step)
                if (close(line, other, line)) length = step + 1 else if (++misses > height / 170) break
            }
            return length
        }
        val top = run { it }
        val bottom = run { height - 1 - it }
        return if ((top + bottom) * 4 > height * 3) 0 to 0 else top to bottom
    }

    /**
     * Where [other] is on the same page, compared with this one, or null when they share too little to be
     * sure. The longest stretch of matching lines decides, so menus that stay put or slide away, and
     * buttons floating over the page, don't confuse it.
     */
    fun moveTo(other: ScreenLines): Move? {
        if (!sameSize(other) || height < 48) return null
        val (top, bottom) = bars(other)
        val end = height - bottom
        val reach = height * 92 / 100
        val scores = FloatArray(2 * reach + 1)
        var best = 0f
        var distance = 0
        for (offset in -reach..reach) {
            if (offset == 0) continue
            val from = max(top, top - offset)
            val until = min(end, end - offset)
            if (until - from < height / 22) continue
            var sum = 0f
            var longest = 0f
            for (line in from until until) {
                sum += if (close(line + offset, other, line)) worth(line + offset, other, line) else -1f
                if (sum < 0f) sum = 0f else if (sum > longest) longest = sum
            }
            scores[offset + reach] = longest
            if (longest > best) {
                best = longest
                distance = offset
            }
        }
        if (best < height * 0.06f) return null
        var second = 0f
        var elsewhere = 0
        for (index in scores.indices) {
            if (abs(index - reach - distance) > height / 100 && scores[index] > second) {
                second = scores[index]
                elsewhere = index - reach
            }
        }
        val possible = (max(top, top - distance) until min(end, end - distance)).sumOf { worth(it + distance, other, it).toDouble() }
        // The less of what both pictures show matches in one go, the more it has to stand out from the next best place.
        val standsOut = when {
            best >= 0.45 * possible -> 2f
            best >= 0.28 * possible -> 2.25f
            else -> 2.8f
        }
        val sure = best >= standsOut * second || run {
            // Rows that look alike, such as a list, nearly match one row further on. The real place matches closely.
            val here = averageDifference(other, distance, top, end)
            here <= CLOSE / 2 && 2 * here <= averageDifference(other, elsewhere, top, end)
        }
        return if (sure) Move(distance, best, top, bottom) else null
    }

    /** How much two lines that look the same prove: empty space matches anywhere, so next to nothing. */
    private fun worth(line: Int, other: ScreenLines, otherLine: Int): Float = if (busy[line] || other.busy[otherLine]) 1f else 0.1f

    /** How much the lines with something on them differ, between the bars, if the page moved by [offset]. */
    private fun averageDifference(other: ScreenLines, offset: Int, top: Int, end: Int): Float {
        var total = 0L
        var lines = 0
        for (line in max(top, top - offset) until min(end, end - offset)) {
            if (!busy[line + offset] && !other.busy[line]) continue
            total += difference(line + offset, other, line)
            lines++
        }
        return if (lines == 0) Float.MAX_VALUE else total.toFloat() / lines
    }

    companion object {
        fun of(image: ArgbImage): ScreenLines {
            val lines = min(MOST_LINES, image.height)
            var light = averages(image, lines)
            // Softened a little, because the page can stop a fraction of a line further on.
            repeat(2) { light = softened(light, lines) }
            val values = IntArray(light.size) { light[it].roundToInt() }
            val busy = BooleanArray(lines) { line ->
                val start = line * COLUMNS
                var across = 0
                var down = 0
                for (column in 0 until COLUMNS) {
                    if (column > 0) across += abs(values[start + column] - values[start + column - 1])
                    if (line > 0) down += abs(values[start + column] - values[start + column - COLUMNS])
                }
                across >= 20 || down >= 12
            }
            return ScreenLines(values, busy, lines, image.width, image.height)
        }

        /** The brightness of eight columns on each line, from every row of the picture that falls on it. */
        private fun averages(image: ArgbImage, lines: Int): FloatArray {
            val out = FloatArray(lines * COLUMNS)
            val scale = lines.toFloat() / image.height
            // Every second pixel of a wide row is plenty for an average.
            val stride = if (image.width >= 600) 2 else 1
            val row = FloatArray(COLUMNS)
            for (y in 0 until image.height) {
                val start = y * image.width
                for (column in 0 until COLUMNS) {
                    var total = 0
                    var count = 0
                    var x = column * image.width / COLUMNS
                    val end = max(x + 1, (column + 1) * image.width / COLUMNS)
                    while (x < end) {
                        val pixel = image.pixels[start + x]
                        total += ((pixel ushr 16) and 255) + 2 * ((pixel ushr 8) and 255) + (pixel and 255)
                        count++
                        x += stride
                    }
                    row[column] = total / (4f * count)
                }
                val upper = y * scale
                val lower = (y + 1) * scale
                var line = upper.toInt()
                while (line < lines && line < lower) {
                    val share = min(lower, line + 1f) - max(upper, line.toFloat())
                    if (share > 0f) for (column in 0 until COLUMNS) out[line * COLUMNS + column] += row[column] * share
                    line++
                }
            }
            return out
        }

        private fun softened(light: FloatArray, lines: Int): FloatArray = FloatArray(light.size) { index ->
            val line = index / COLUMNS
            val above = if (line > 0) light[index - COLUMNS] else light[index]
            val below = if (line < lines - 1) light[index + COLUMNS] else light[index]
            (above + 2 * light[index] + below) / 4
        }
    }
}
