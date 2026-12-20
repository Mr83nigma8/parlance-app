package app.parlance.core.photoquality

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Technical quality measurements computed on-device from an image's pixels.
 * Every field describes the image itself (focus, lighting, grain, color), never a person.
 */
data class PhotoMetrics(
    /** Variance of the 4-neighbor Laplacian on 0..255 Rec. 709 luma. Higher means sharper edges. */
    val sharpness: Double,
    /** Mean Rec. 709 luma normalized to 0.0 (black) .. 1.0 (white). */
    val meanBrightness: Double,
    /** Share of pixels at or below the shadow clipping threshold (0.0 .. 1.0). */
    val clippedShadows: Double,
    /** Share of pixels at or above the highlight clipping threshold (0.0 .. 1.0). */
    val clippedHighlights: Double,
    /** Standard deviation of normalized brightness (0.0 .. 0.5). */
    val contrast: Double,
    /** Immerkaer estimated additive noise standard deviation on 0..255 luma. */
    val noise: Double,
    /** Hasler-Süsstrunk colorfulness metric (0.0 for grayscale; ~30–80 for natural color). */
    val colorfulness: Double,
)

internal class BrightnessAnalysis(
    val width: Int,
    val height: Int,
    val luma: FloatArray,
    val metrics: PhotoMetrics,
)

/**
 * Computes technical photo quality metrics directly from an ARGB pixel buffer.
 */
object PhotoMetricsCalculator {
    /** Bottom ~2% of 0..255 luma counts as clipped shadows. */
    internal const val SHADOW_CLIP_LUMA = 5.0f

    /** Top ~2% of 0..255 luma counts as clipped highlights. */
    internal const val HIGHLIGHT_CLIP_LUMA = 250.0f

    private const val LUMA_R = 0.2126f
    private const val LUMA_G = 0.7152f
    private const val LUMA_B = 0.0722f

    // Immerkaer (1996) constant: sqrt(pi / 2) / 6.
    private val IMMERKAER_SCALE = sqrt(PI / 2.0) / 6.0

    fun measure(width: Int, height: Int, pixels: IntArray): PhotoMetrics =
        measure(ArgbImage(width, height, pixels))

    fun measure(image: ArgbImage): PhotoMetrics = measureWithLuma(image).metrics

    internal fun measureWithLuma(image: ArgbImage): BrightnessAnalysis {
        val width = image.width
        val height = image.height
        val pixels = image.pixels
        val count = pixels.size
        val luma = FloatArray(count)

        var sumLuma = 0.0
        var sumLumaSq = 0.0
        var shadowClipCount = 0
        var highlightClipCount = 0

        var sumRg = 0.0
        var sumRgSq = 0.0
        var sumYb = 0.0
        var sumYbSq = 0.0

        for (i in 0 until count) {
            val argb = pixels[i]
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF

            val y = LUMA_R * r + LUMA_G * g + LUMA_B * b
            luma[i] = y
            val yd = y.toDouble()
            sumLuma += yd
            sumLumaSq += yd * yd

            if (y <= SHADOW_CLIP_LUMA) shadowClipCount++
            if (y >= HIGHLIGHT_CLIP_LUMA) highlightClipCount++

            val rg = (r - g).toDouble()
            val yb = 0.5 * (r + g) - b
            sumRg += rg
            sumRgSq += rg * rg
            sumYb += yb
            sumYbSq += yb * yb
        }

        val invCount = 1.0 / count
        val meanLuma = sumLuma * invCount
        val varLuma = max(0.0, sumLumaSq * invCount - meanLuma * meanLuma)
        val meanBrightness = (meanLuma / 255.0).coerceIn(0.0, 1.0)
        val contrast = sqrt(varLuma) / 255.0
        val clippedShadows = shadowClipCount * invCount
        val clippedHighlights = highlightClipCount * invCount

        val meanRg = sumRg * invCount
        val meanYb = sumYb * invCount
        val varRg = max(0.0, sumRgSq * invCount - meanRg * meanRg)
        val varYb = max(0.0, sumYbSq * invCount - meanYb * meanYb)
        val colorfulness = sqrt(varRg + varYb) + 0.3 * sqrt(meanRg * meanRg + meanYb * meanYb)

        var sharpness = 0.0
        var noise = 0.0

        if (width >= 3 && height >= 3) {
            var sumLap = 0.0
            var sumLapSq = 0.0
            var sumNoiseAbs = 0.0
            val interiorCount = (width - 2).toLong() * (height - 2).toLong()

            for (y in 1 until height - 1) {
                val row = y * width
                val prevRow = row - width
                val nextRow = row + width
                for (x in 1 until width - 1) {
                    val c = luma[row + x]
                    val top = luma[prevRow + x]
                    val bottom = luma[nextRow + x]
                    val left = luma[row + x - 1]
                    val right = luma[row + x + 1]

                    val lap = (top + bottom + left + right - 4f * c).toDouble()
                    sumLap += lap
                    sumLapSq += lap * lap

                    // Immerkaer 3x3 cross-difference mask:
                    // [ 1, -2,  1 ]
                    // [-2,  4, -2 ]
                    // [ 1, -2,  1 ]
                    val corners = luma[prevRow + x - 1] +
                        luma[prevRow + x + 1] +
                        luma[nextRow + x - 1] +
                        luma[nextRow + x + 1]
                    val edges = top + bottom + left + right
                    val n = corners - 2f * edges + 4f * c
                    sumNoiseAbs += abs(n.toDouble())
                }
            }

            val invInterior = 1.0 / interiorCount
            val meanLap = sumLap * invInterior
            sharpness = max(0.0, sumLapSq * invInterior - meanLap * meanLap)
            noise = IMMERKAER_SCALE * (sumNoiseAbs * invInterior)
        }

        val metrics = PhotoMetrics(
            sharpness = sharpness,
            meanBrightness = meanBrightness,
            clippedShadows = clippedShadows,
            clippedHighlights = clippedHighlights,
            contrast = contrast,
            noise = noise,
            colorfulness = colorfulness,
        )
        return BrightnessAnalysis(width, height, luma, metrics)
    }
}
