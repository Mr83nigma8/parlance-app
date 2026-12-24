package app.parlance

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min

/**
 * Pixel checks for Parlance's always-black-and-gold look (issue #208):
 * 1. The screen must have a dark neutral obsidian background even when Android is in light mode.
 * 2. No large non-photo area may be a warm dark color that looks brown (for example, darkened or
 *    muddy gold containers). Photo rectangles passed in [excludePhotos] are skipped.
 */
internal object ScreenAppearanceCheck {

    /** Neutral dark pixel ceiling (covers Obsidian #0A0A0A through surfaceContainerHighest #2A2A2A). */
    private const val DARK_CHANNEL_MAX = 0x30
    private const val NEUTRAL_SPREAD_MAX = 14

    /** Bright neutral pixel floor used to reject light-mode backgrounds. */
    private const val LIGHT_CHANNEL_MIN = 180

    /** Minimum fraction of non-photo pixels that must be neutral dark. */
    private const val MIN_DARK_FRACTION = 0.45

    /** Maximum fraction of non-photo pixels that may be bright light-mode-like pixels. */
    private const val MAX_LIGHT_FRACTION = 0.20

    /**
     * Tile size in dp for the large-area warm-dark (brown) check. A filled chip, card or button
     * covers many solid tiles, whereas 1-2 dp gold outlines or anti-aliased strokes do not.
     */
    private const val TILE_DP = 8

    /** Fraction of pixels in a tile that must look warm-dark for the tile to count as solid brown. */
    private const val TILE_BROWN_FILL = 0.70

    /** Fail when solid warm-dark tiles cover at least this fraction of non-photo screen tiles... */
    private const val MAX_BROWN_TILE_FRACTION = 0.015

    /** ...or form a single connected warm-dark patch at least this many tiles (~1,536 dp²). */
    private const val MAX_CONNECTED_BROWN_TILES = 24

    data class Report(
        val darkFraction: Double,
        val lightFraction: Double,
        val edgeNotDark: String?,
        val brownTileFraction: Double,
        val largestBrownClusterTiles: Int,
        val sampleBrownHex: String?,
    ) {
        val failureMessage: String?
            get() = when {
                edgeNotDark != null -> edgeNotDark
                darkFraction < MIN_DARK_FRACTION ->
                    "Screen is not predominantly black/obsidian (neutral dark %.1f%% < %.0f%%)".format(
                        darkFraction * 100.0,
                        MIN_DARK_FRACTION * 100.0,
                    )
                lightFraction > MAX_LIGHT_FRACTION ->
                    "Screen has too much light area (bright pixels %.1f%% > %.0f%%)".format(
                        lightFraction * 100.0,
                        MAX_LIGHT_FRACTION * 100.0,
                    )
                brownTileFraction >= MAX_BROWN_TILE_FRACTION ||
                    largestBrownClusterTiles >= MAX_CONNECTED_BROWN_TILES ->
                    "Large warm dark (brown-looking) area found: %.2f%% of tiles, largest patch %d tiles (sample #%s)".format(
                        brownTileFraction * 100.0,
                        largestBrownClusterTiles,
                        sampleBrownHex ?: "unknown",
                    )
                else -> null
            }
    }

    /**
     * Returns true when [pixel] is a warm dark yellow/orange/amber color that reads as brown
     * rather than neutral black/gray, crimson error container, or bright gold.
     */
    fun isWarmDarkBrown(pixel: Int): Boolean {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val delta = hi - lo
        // Too dark (near black) or bright enough to read as real gold (#D4AF37 has hi=212).
        if (hi !in 38..165) return false
        // Neutral gray, not warm.
        if (delta < 18 || delta.toFloat() / hi.toFloat() < 0.24f) return false
        // Warm yellow-orange-brown hue band (~10°..60°): red highest, blue lowest, green between them.
        // Excludes crimson/burgundy error containers (#5C0A14 has g=10 < b=20).
        if (r != hi || b != lo) return false
        val rgSpread = r - g
        val gbSpread = g - b
        return gbSpread >= 6 && rgSpread >= 0
    }

    fun inspect(
        bitmap: Bitmap,
        density: Float = 2f,
        excludePhotos: List<Rect> = emptyList(),
    ): Report {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        fun excluded(x: Int, y: Int): Boolean {
            for (rect in excludePhotos) {
                if (x >= rect.left && x < rect.right && y >= rect.top && y < rect.bottom) return true
            }
            return false
        }

        // Edge/background spot check (inset 4 px along left/right edges, skipping any photo rect).
        val edgeSamples = listOf(
            4 to (h / 2),
            (w - 5).coerceAtLeast(0) to (h / 2),
            4 to (h / 4),
            4 to (3 * h / 4),
        ).filter { (x, y) -> x in 0 until w && y in 0 until h && !excluded(x, y) }
        val nonDarkEdges = edgeSamples.count { (x, y) -> !isNeutralDark(pixels[y * w + x]) }
        val edgeNotDark = if (edgeSamples.isNotEmpty() && nonDarkEdges == edgeSamples.size) {
            val sample = edgeSamples.first().let { (x, y) -> Integer.toHexString(pixels[y * w + x]) }
            "Screen edges are not black (sample #$sample)"
        } else {
            null
        }

        var checked = 0L
        var dark = 0L
        var light = 0L
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (excluded(x, y)) continue
                checked++
                val px = pixels[row + x]
                if (isNeutralDark(px)) {
                    dark++
                } else if (isBrightLight(px)) {
                    light++
                }
            }
        }
        val denom = checked.coerceAtLeast(1L).toDouble()

        // Tile-based area check for warm-dark (brown-looking) filled regions.
        val tilePx = (TILE_DP * density).toInt().coerceAtLeast(4)
        val cols = (w / tilePx).coerceAtLeast(1)
        val rows = (h / tilePx).coerceAtLeast(1)
        val brownTile = BooleanArray(cols * rows)
        var nonPhotoTiles = 0
        var brownTiles = 0
        var sampleBrown: Int? = null

        for (ty in 0 until rows) {
            val y0 = ty * tilePx
            val y1 = min(y0 + tilePx, h)
            for (tx in 0 until cols) {
                val x0 = tx * tilePx
                val x1 = min(x0 + tilePx, w)
                val tileRect = Rect(x0, y0, x1, y1)
                if (excludePhotos.any { Rect.intersects(it, tileRect) }) continue
                nonPhotoTiles++
                var tilePixels = 0
                var tileBrown = 0
                var tileSample: Int? = null
                for (y in y0 until y1) {
                    val row = y * w
                    for (x in x0 until x1) {
                        tilePixels++
                        val px = pixels[row + x]
                        if (isWarmDarkBrown(px)) {
                            tileBrown++
                            if (tileSample == null) tileSample = px
                        }
                    }
                }
                if (tilePixels > 0 && tileBrown.toDouble() / tilePixels.toDouble() >= TILE_BROWN_FILL) {
                    brownTile[ty * cols + tx] = true
                    brownTiles++
                    if (sampleBrown == null) sampleBrown = tileSample
                }
            }
        }

        val largestCluster = largestConnectedComponent(brownTile, cols, rows)
        return Report(
            darkFraction = dark / denom,
            lightFraction = light / denom,
            edgeNotDark = edgeNotDark,
            brownTileFraction = brownTiles.toDouble() / nonPhotoTiles.coerceAtLeast(1).toDouble(),
            largestBrownClusterTiles = largestCluster,
            sampleBrownHex = sampleBrown?.let { "%06X".format(it and 0xFFFFFF) },
        )
    }

    fun assertPasses(
        name: String,
        bitmap: Bitmap,
        density: Float = 2f,
        excludePhotos: List<Rect> = emptyList(),
    ) {
        val report = inspect(bitmap, density, excludePhotos)
        val failure = report.failureMessage
        if (failure != null) {
            throw AssertionError("$name failed appearance check: $failure")
        }
    }

    private fun isNeutralDark(pixel: Int): Boolean {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        return hi < DARK_CHANNEL_MAX && (hi - lo) <= NEUTRAL_SPREAD_MAX
    }

    private fun isBrightLight(pixel: Int): Boolean =
        Color.red(pixel) >= LIGHT_CHANNEL_MIN &&
            Color.green(pixel) >= LIGHT_CHANNEL_MIN &&
            Color.blue(pixel) >= LIGHT_CHANNEL_MIN

    private fun largestConnectedComponent(grid: BooleanArray, cols: Int, rows: Int): Int {
        val visited = BooleanArray(grid.size)
        val queue = IntArray(grid.size)
        var best = 0
        for (start in grid.indices) {
            if (!grid[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % cols
                val cy = cur / cols
                if (cx > 0 && grid[cur - 1] && !visited[cur - 1]) {
                    visited[cur - 1] = true
                    queue[tail++] = cur - 1
                }
                if (cx + 1 < cols && grid[cur + 1] && !visited[cur + 1]) {
                    visited[cur + 1] = true
                    queue[tail++] = cur + 1
                }
                if (cy > 0 && grid[cur - cols] && !visited[cur - cols]) {
                    visited[cur - cols] = true
                    queue[tail++] = cur - cols
                }
                if (cy + 1 < rows && grid[cur + cols] && !visited[cur + cols]) {
                    visited[cur + cols] = true
                    queue[tail++] = cur + cols
                }
            }
            if (tail > best) best = tail
        }
        return best
    }
}
