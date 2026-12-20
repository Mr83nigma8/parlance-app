package app.parlance.core.photoquality

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 64-bit horizontal difference hash (dHash) computed from a 9x8 area-averaged brightness grid,
 * plus Hamming distance for comparing two hashes.
 */
object DifferenceHash {
    private const val GRID_WIDTH = 9
    private const val GRID_HEIGHT = 8
    private const val LUMA_R = 0.2126f
    private const val LUMA_G = 0.7152f
    private const val LUMA_B = 0.0722f

    fun compute(width: Int, height: Int, pixels: IntArray): Long =
        compute(ArgbImage(width, height, pixels))

    fun compute(image: ArgbImage): Long {
        val grid = areaAverageRgbToLumaGrid(image.width, image.height, image.pixels)
        return hashGrid(grid)
    }

    internal fun computeFromLuma(width: Int, height: Int, luma: FloatArray): Long {
        val grid = areaAverageLumaToGrid(width, height, luma)
        return hashGrid(grid)
    }

    /** Number of differing bits between two 64-bit hashes (0..64). */
    fun hammingDistance(first: Long, second: Long): Int =
        (first xor second).countOneBits()

    private fun hashGrid(grid: FloatArray): Long {
        var hash = 0L
        var bit = 0
        for (y in 0 until GRID_HEIGHT) {
            val row = y * GRID_WIDTH
            for (x in 0 until GRID_WIDTH - 1) {
                if (grid[row + x] > grid[row + x + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    private fun areaAverageLumaToGrid(width: Int, height: Int, luma: FloatArray): FloatArray {
        val grid = FloatArray(GRID_WIDTH * GRID_HEIGHT)
        val scaleX = width.toDouble() / GRID_WIDTH
        val scaleY = height.toDouble() / GRID_HEIGHT

        val startXs = IntArray(GRID_WIDTH)
        val endXs = IntArray(GRID_WIDTH)
        val x0s = DoubleArray(GRID_WIDTH)
        val x1s = DoubleArray(GRID_WIDTH)
        for (gx in 0 until GRID_WIDTH) {
            val x0 = gx * scaleX
            val x1 = if (gx == GRID_WIDTH - 1) width.toDouble() else (gx + 1) * scaleX
            val sx = floor(x0).toInt().coerceIn(0, width - 1)
            val ex = max(sx, min(width - 1, ceil(x1).toInt() - 1))
            startXs[gx] = sx
            endXs[gx] = ex
            x0s[gx] = x0
            x1s[gx] = x1
        }

        for (gy in 0 until GRID_HEIGHT) {
            val y0 = gy * scaleY
            val y1 = if (gy == GRID_HEIGHT - 1) height.toDouble() else (gy + 1) * scaleY
            val startY = floor(y0).toInt().coerceIn(0, height - 1)
            val endY = max(startY, min(height - 1, ceil(y1).toInt() - 1))

            for (gx in 0 until GRID_WIDTH) {
                val startX = startXs[gx]
                val endX = endXs[gx]
                val x0 = x0s[gx]
                val x1 = x1s[gx]
                var weightedSum = 0.0
                var weightTotal = 0.0

                for (sy in startY..endY) {
                    val wy = min(y1, sy + 1.0) - max(y0, sy.toDouble())
                    if (wy <= 0.0) continue
                    val rowOffset = sy * width
                    var rowSum = 0.0
                    var rowW = 0.0
                    for (sx in startX..endX) {
                        val wx = min(x1, sx + 1.0) - max(x0, sx.toDouble())
                        if (wx <= 0.0) continue
                        rowSum += luma[rowOffset + sx] * wx
                        rowW += wx
                    }
                    weightedSum += rowSum * wy
                    weightTotal += rowW * wy
                }

                grid[gy * GRID_WIDTH + gx] = if (weightTotal > 0.0) (weightedSum / weightTotal).toFloat() else 0f
            }
        }
        return grid
    }

    private fun areaAverageRgbToLumaGrid(width: Int, height: Int, pixels: IntArray): FloatArray {
        val grid = FloatArray(GRID_WIDTH * GRID_HEIGHT)
        val scaleX = width.toDouble() / GRID_WIDTH
        val scaleY = height.toDouble() / GRID_HEIGHT

        val startXs = IntArray(GRID_WIDTH)
        val endXs = IntArray(GRID_WIDTH)
        val x0s = DoubleArray(GRID_WIDTH)
        val x1s = DoubleArray(GRID_WIDTH)
        for (gx in 0 until GRID_WIDTH) {
            val x0 = gx * scaleX
            val x1 = if (gx == GRID_WIDTH - 1) width.toDouble() else (gx + 1) * scaleX
            val sx = floor(x0).toInt().coerceIn(0, width - 1)
            val ex = max(sx, min(width - 1, ceil(x1).toInt() - 1))
            startXs[gx] = sx
            endXs[gx] = ex
            x0s[gx] = x0
            x1s[gx] = x1
        }

        for (gy in 0 until GRID_HEIGHT) {
            val y0 = gy * scaleY
            val y1 = if (gy == GRID_HEIGHT - 1) height.toDouble() else (gy + 1) * scaleY
            val startY = floor(y0).toInt().coerceIn(0, height - 1)
            val endY = max(startY, min(height - 1, ceil(y1).toInt() - 1))

            for (gx in 0 until GRID_WIDTH) {
                val startX = startXs[gx]
                val endX = endXs[gx]
                val x0 = x0s[gx]
                val x1 = x1s[gx]
                var weightedSum = 0.0
                var weightTotal = 0.0

                for (sy in startY..endY) {
                    val wy = min(y1, sy + 1.0) - max(y0, sy.toDouble())
                    if (wy <= 0.0) continue
                    val rowOffset = sy * width
                    var rowSum = 0.0
                    var rowW = 0.0
                    for (sx in startX..endX) {
                        val wx = min(x1, sx + 1.0) - max(x0, sx.toDouble())
                        if (wx <= 0.0) continue
                        val argb = pixels[rowOffset + sx]
                        val r = (argb ushr 16) and 0xFF
                        val g = (argb ushr 8) and 0xFF
                        val b = argb and 0xFF
                        val y = LUMA_R * r + LUMA_G * g + LUMA_B * b
                        rowSum += y * wx
                        rowW += wx
                    }
                    weightedSum += rowSum * wy
                    weightTotal += rowW * wy
                }

                grid[gy * GRID_WIDTH + gx] = if (weightTotal > 0.0) (weightedSum / weightTotal).toFloat() else 0f
            }
        }
        return grid
    }
}
