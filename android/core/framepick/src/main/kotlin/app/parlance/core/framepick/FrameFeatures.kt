package app.parlance.core.framepick

import app.parlance.core.photoquality.ArgbImage
import app.parlance.core.photoquality.DifferenceHash
import app.parlance.core.photoquality.ImageDownscaler
import app.parlance.core.photoquality.PhotoQualityAnalyzer
import kotlin.math.abs

private const val COLUMNS = 8
private const val BANDS = 24
private val analyzer = PhotoQualityAnalyzer()

/** Only these small fingerprints survive beyond the working window of row signatures. */
internal class Fingerprint(
    private val hash: Long,
    private val bands: ByteArray,
    private val color: IntArray,
    private val contrast: Double,
    val width: Int,
    val height: Int,
) {
    private fun colorDistance(other: Fingerprint) = color.indices.maxOf { abs(color[it] - other.color[it]) }

    private fun bandError(other: Fingerprint): Double {
        var error = 0
        for (i in bands.indices) error += abs(bands[i] - other.bands[i])
        return error.toDouble() / bands.size
    }

    fun matches(other: Fingerprint): Boolean {
        if (width != other.width || height != other.height || colorDistance(other) > 6) return false
        // A common dHash on two nearly blank pages is insufficient evidence by itself.
        val distance = DifferenceHash.hammingDistance(hash, other.hash)
        val error = bandError(other)
        return (distance <= 8 && error <= 3.0) || (distance <= 16 && error <= 1.2)
    }

    /** With no reliable overlap, prefer a gap unless appearance also changed substantially. */
    fun differentScene(other: Fingerprint): Boolean =
        width != other.width || height != other.height ||
            colorDistance(other) > 38 || abs(contrast - other.contrast) > 0.15 ||
            (DifferenceHash.hammingDistance(hash, other.hash) >= 22 && bandError(other) > 18.0)
}

/** Eight horizontal brightness means per scanline. The outer sixteenths omit most system chrome. */
internal class Rows(private val values: ByteArray, val height: Int) {
    private val active = BooleanArray(height) { y ->
        val i = y * COLUMNS
        var variation = 0
        for (x in 1 until COLUMNS) variation += abs(values[i + x] - values[i + x - 1])
        variation >= 20 || (y > 0 && error(i, values, i - COLUMNS) >= 24)
    }

    private fun error(a: Int, other: ByteArray, b: Int): Int {
        var total = 0
        for (x in 0 until COLUMNS) total += abs(values[a + x] - other[b + x])
        return total
    }

    /** Allow sparse changes such as a cursor or typing indicator, but reject a global fade. */
    fun stationary(other: Rows): Boolean {
        if (height != other.height) return false
        var total = 0
        var changed = 0
        var drift = 0
        for (i in values.indices) {
            val delta = values[i] - other.values[i]
            total += abs(delta)
            if (abs(delta) > 10) changed++
            drift += delta.compareTo(0)
        }
        // Even a very gradual fade moves many cells in one direction. Sparse UI changes and
        // small fluctuations from decoding are local or roughly balanced in both directions.
        return total <= 2 * values.size && changed * 100 <= 3 * values.size &&
            abs(drift) * 5 <= values.size
    }

    /**
     * Signed displacement in scaled rows. Positive means later content came into view below.
     * Compare at most about 64 samples per offset. Flat areas cannot establish a match.
     * Prefer a longer supported overlap over a chance match on a handful of rows.
     */
    fun shiftTo(other: Rows): Int? {
        if (height != other.height || height < 8) return null
        val range = height * 9 / 10
        var best = 0.0
        var shift: Int? = null
        for (offset in -range..range) {
            if (offset == 0) continue
            val length = height - abs(offset)
            val count = minOf(64, length)
            val start = maxOf(0, offset)
            var tested = 0
            var agreed = 0
            var errorSum = 0
            for (i in 0 until count) {
                // Spread the samples across the overlap to avoid aliasing repeated line spacings.
                val a = start + i * length / count
                val b = a - offset
                if (active[a] || other.active[b]) {
                    val delta = error(a * COLUMNS, other.values, b * COLUMNS)
                    if (delta <= COLUMNS * 6) agreed++
                    errorSum += minOf(delta, COLUMNS * 12)
                    tested++
                }
            }
            if (tested < 6 || agreed * 4 < tested * 3) continue
            val score = (agreed - errorSum / (24.0 * COLUMNS)) / tested + 0.08 * length / height
            if (score > best) {
                best = score
                shift = offset
            }
        }
        return shift
    }
}

internal class Sample(
    val timestampUs: Long,
    val sharpness: Double,
    val fingerprint: Fingerprint,
    val rows: Rows,
) {
    fun stationary(other: Sample): Boolean =
        fingerprint.width == other.fingerprint.width && fingerprint.height == other.fingerprint.height &&
            rows.stationary(other.rows) && fingerprint.matches(other.fingerprint)

    companion object {
        fun read(timestampUs: Long, frame: ArgbImage): Sample {
            val image = ImageDownscaler.downscale(frame)
            val analysis = analyzer.analyze(image)
            val width = image.width
            val height = image.height
            val margin = height / 16
            val content = height - 2 * margin
            val rows = ByteArray(content * COLUMNS)
            val sums = IntArray(BANDS * COLUMNS)
            val counts = IntArray(BANDS)
            val color = IntArray(3)
            for (y in 0 until content) {
                val start = (y + margin) * width
                val band = y * BANDS / content
                counts[band]++
                for (cell in 0 until COLUMNS) {
                    val left = cell * width / COLUMNS
                    val right = maxOf(left + 1, (cell + 1) * width / COLUMNS)
                    var total = 0
                    for (x in left until right) {
                        val pixel = image.pixels[start + x]
                        val r = (pixel ushr 16) and 255
                        val g = (pixel ushr 8) and 255
                        val b = pixel and 255
                        color[0] += r
                        color[1] += g
                        color[2] += b
                        total += r + g * 2 + b
                    }
                    val value = total / (4 * (right - left)) - 128
                    rows[y * COLUMNS + cell] = value.toByte()
                    sums[band * COLUMNS + cell] += value
                }
            }
            for (i in color.indices) color[i] /= content * maxOf(width, COLUMNS)
            val bands = ByteArray(sums.size) { i -> (sums[i] / maxOf(1, counts[i / COLUMNS])).toByte() }
            val fingerprint = Fingerprint(
                analysis.dHash, bands, color, analysis.metrics.contrast, width, height,
            )
            return Sample(timestampUs, analysis.metrics.sharpness, fingerprint, Rows(rows, content))
        }
    }
}
