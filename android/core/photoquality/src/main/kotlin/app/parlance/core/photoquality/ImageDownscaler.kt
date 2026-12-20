package app.parlance.core.photoquality

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Area-averaging downscaler that brings an image's longest side down to [DEFAULT_MAX_LONG_SIDE]
 * (or a caller-chosen limit) while preserving aspect ratio. Images already within the limit are
 * returned unchanged without copying.
 */
object ImageDownscaler {
    const val DEFAULT_MAX_LONG_SIDE = 512

    fun downscale(
        width: Int,
        height: Int,
        pixels: IntArray,
        maxLongSide: Int = DEFAULT_MAX_LONG_SIDE,
    ): ArgbImage = downscale(ArgbImage(width, height, pixels), maxLongSide)

    fun downscale(
        image: ArgbImage,
        maxLongSide: Int = DEFAULT_MAX_LONG_SIDE,
    ): ArgbImage {
        require(maxLongSide > 0) { "maxLongSide must be positive." }
        val srcW = image.width
        val srcH = image.height
        if (max(srcW, srcH) <= maxLongSide) return image

        val dstW: Int
        val dstH: Int
        if (srcW >= srcH) {
            dstW = maxLongSide
            dstH = max(1, (srcH.toDouble() * maxLongSide / srcW).roundToInt())
        } else {
            dstH = maxLongSide
            dstW = max(1, (srcW.toDouble() * maxLongSide / srcH).roundToInt())
        }

        return resizeArea(image, dstW, dstH)
    }

    /**
     * Exact separable 2-pass area averaging using streaming row buffers so large phone photos
     * never allocate a full-height intermediate array.
     */
    internal fun resizeArea(image: ArgbImage, dstW: Int, dstH: Int): ArgbImage {
        val srcW = image.width
        val srcH = image.height
        val src = image.pixels
        if (srcW == dstW && srcH == dstH) return image

        val scaleX = srcW.toDouble() / dstW
        val scaleY = srcH.toDouble() / dstH

        val startXs = IntArray(dstW)
        val endXs = IntArray(dstW)
        val leftWeights = FloatArray(dstW)
        val rightWeights = FloatArray(dstW)
        val invWeightSumsX = FloatArray(dstW)

        for (dx in 0 until dstW) {
            val x0 = dx * scaleX
            val x1 = if (dx == dstW - 1) srcW.toDouble() else (dx + 1) * scaleX
            val startIx = floor(x0).toInt().coerceIn(0, srcW - 1)
            val endIx = max(startIx, min(srcW - 1, ceil(x1).toInt() - 1))
            startXs[dx] = startIx
            endXs[dx] = endIx
            if (startIx == endIx) {
                leftWeights[dx] = 1f
                rightWeights[dx] = 0f
                invWeightSumsX[dx] = 1f
            } else {
                val lw = (startIx + 1.0 - x0).toFloat()
                val rw = (x1 - endIx).toFloat()
                val middleCount = endIx - startIx - 1
                leftWeights[dx] = lw
                rightWeights[dx] = rw
                invWeightSumsX[dx] = 1f / (lw + middleCount + rw)
            }
        }

        val dst = IntArray(dstW * dstH)
        val accum = FloatArray(dstW * 4)
        val rowBuf = FloatArray(dstW * 4)
        var cachedRow = -1

        for (dy in 0 until dstH) {
            val y0 = dy * scaleY
            val y1 = if (dy == dstH - 1) srcH.toDouble() else (dy + 1) * scaleY
            val startIy = floor(y0).toInt().coerceIn(0, srcH - 1)
            val endIy = max(startIy, min(srcH - 1, ceil(y1).toInt() - 1))

            accum.fill(0f)
            var totalWy = 0f

            for (sy in startIy..endIy) {
                val wy = (min(y1, sy + 1.0) - max(y0, sy.toDouble())).toFloat()
                if (wy <= 0f) continue
                totalWy += wy

                if (sy != cachedRow) {
                    downsampleRow(
                        src = src,
                        rowOffset = sy * srcW,
                        dstW = dstW,
                        startXs = startXs,
                        endXs = endXs,
                        leftWeights = leftWeights,
                        rightWeights = rightWeights,
                        invWeightSumsX = invWeightSumsX,
                        out = rowBuf,
                    )
                    cachedRow = sy
                }

                for (i in 0 until dstW * 4) {
                    accum[i] += rowBuf[i] * wy
                }
            }

            val invWy = if (totalWy > 0f) 1f / totalWy else 0f
            val dstRowOffset = dy * dstW
            for (dx in 0 until dstW) {
                val base = dx * 4
                val a = (accum[base] * invWy).roundToInt().coerceIn(0, 255)
                val r = (accum[base + 1] * invWy).roundToInt().coerceIn(0, 255)
                val g = (accum[base + 2] * invWy).roundToInt().coerceIn(0, 255)
                val b = (accum[base + 3] * invWy).roundToInt().coerceIn(0, 255)
                dst[dstRowOffset + dx] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        return ArgbImage(dstW, dstH, dst)
    }

    private fun downsampleRow(
        src: IntArray,
        rowOffset: Int,
        dstW: Int,
        startXs: IntArray,
        endXs: IntArray,
        leftWeights: FloatArray,
        rightWeights: FloatArray,
        invWeightSumsX: FloatArray,
        out: FloatArray,
    ) {
        for (dx in 0 until dstW) {
            val startIx = startXs[dx]
            val endIx = endXs[dx]
            val base = dx * 4
            if (startIx == endIx) {
                val argb = src[rowOffset + startIx]
                out[base] = ((argb ushr 24) and 0xFF).toFloat()
                out[base + 1] = ((argb ushr 16) and 0xFF).toFloat()
                out[base + 2] = ((argb ushr 8) and 0xFF).toFloat()
                out[base + 3] = (argb and 0xFF).toFloat()
                continue
            }

            val lw = leftWeights[dx]
            val first = src[rowOffset + startIx]
            var aSum = ((first ushr 24) and 0xFF) * lw
            var rSum = ((first ushr 16) and 0xFF) * lw
            var gSum = ((first ushr 8) and 0xFF) * lw
            var bSum = (first and 0xFF) * lw

            var midA = 0
            var midR = 0
            var midG = 0
            var midB = 0
            for (ix in (startIx + 1) until endIx) {
                val argb = src[rowOffset + ix]
                midA += (argb ushr 24) and 0xFF
                midR += (argb ushr 16) and 0xFF
                midG += (argb ushr 8) and 0xFF
                midB += argb and 0xFF
            }

            val rw = rightWeights[dx]
            val last = src[rowOffset + endIx]
            aSum += midA + ((last ushr 24) and 0xFF) * rw
            rSum += midR + ((last ushr 16) and 0xFF) * rw
            gSum += midG + ((last ushr 8) and 0xFF) * rw
            bSum += midB + (last and 0xFF) * rw

            val invW = invWeightSumsX[dx]
            out[base] = aSum * invW
            out[base + 1] = rSum * invW
            out[base + 2] = gSum * invW
            out[base + 3] = bSum * invW
        }
    }
}
