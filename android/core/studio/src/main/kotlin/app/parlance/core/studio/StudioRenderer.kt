package app.parlance.core.studio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fast CPU reference renderer for [EditStack] on [StudioImage] (ARGB IntArray).
 * Uses precomputed tonal lookup tables, clamped channel math, exact 90° rotations/flips/crops,
 * and luma-only detail passes so a 1024 px image renders well under 150 ms.
 */
object StudioRenderer {

    fun render(source: StudioImage, stack: EditStack): StudioImage {
        if (stack.isIdentity) {
            return StudioImage(source.width, source.height, source.pixels.copyOf())
        }

        // 1. Geometry: 90° turns + flips, exact crop, optional small straighten.
        var working = applyTurnAndFlip(source, stack.rotationTurns, stack.flipHorizontal, stack.flipVertical)
        if (!stack.crop.isFull) {
            working = applyCrop(working, stack.crop)
        }
        val straighten = stack.effectiveStraightenDeg
        if (abs(straighten) > 1e-3f) {
            working = applyStraighten(working, straighten)
        } else if (working === source) {
            // Ensure we never mutate caller's pixel buffer in place.
            working = StudioImage(source.width, source.height, source.pixels.copyOf())
        }

        // 2. Light & color (LUT + white balance + saturation/vibrance).
        if (stack.hasTonalOrColorEdits) {
            applyLightAndColorInPlace(working.pixels, stack)
        }

        // 3. Detail (light noise reduction & luma unsharp mask).
        if (stack.hasDetailEdits && working.width >= 3 && working.height >= 3) {
            applyDetailInPlace(
                pixels = working.pixels,
                width = working.width,
                height = working.height,
                noiseReduction = stack.effectiveNoiseReduction,
                sharpness = stack.effectiveSharpness,
            )
        }

        return working
    }

    private fun applyTurnAndFlip(
        src: StudioImage,
        turns: Int,
        flipH: Boolean,
        flipV: Boolean,
    ): StudioImage {
        if (turns == 0 && !flipH && !flipV) return src

        val srcW = src.width
        val srcH = src.height
        val srcPx = src.pixels
        val swapDims = turns == 1 || turns == 3
        val dstW = if (swapDims) srcH else srcW
        val dstH = if (swapDims) srcW else srcH
        val dstPx = IntArray(dstW * dstH)

        for (sy in 0 until srcH) {
            val srcRow = sy * srcW
            for (sx in 0 until srcW) {
                // Step 1: clockwise 90° rotation
                var dx: Int
                var dy: Int
                when (turns) {
                    1 -> {
                        dx = srcH - 1 - sy
                        dy = sx
                    }
                    2 -> {
                        dx = srcW - 1 - sx
                        dy = srcH - 1 - sy
                    }
                    3 -> {
                        dx = sy
                        dy = srcW - 1 - sx
                    }
                    else -> {
                        dx = sx
                        dy = sy
                    }
                }
                // Step 2: horizontal & vertical flips in rotated frame
                if (flipH) dx = dstW - 1 - dx
                if (flipV) dy = dstH - 1 - dy
                dstPx[dy * dstW + dx] = srcPx[srcRow + sx]
            }
        }
        return StudioImage(dstW, dstH, dstPx)
    }

    private fun applyCrop(src: StudioImage, crop: CropRect): StudioImage {
        val x0 = (crop.left * src.width).roundToInt().coerceIn(0, src.width - 1)
        val y0 = (crop.top * src.height).roundToInt().coerceIn(0, src.height - 1)
        val x1 = (crop.right * src.width).roundToInt().coerceIn(x0 + 1, src.width)
        val y1 = (crop.bottom * src.height).roundToInt().coerceIn(y0 + 1, src.height)
        val outW = x1 - x0
        val outH = y1 - y0
        val out = IntArray(outW * outH)
        val srcPx = src.pixels
        for (y in 0 until outH) {
            System.arraycopy(srcPx, (y0 + y) * src.width + x0, out, y * outW, outW)
        }
        return StudioImage(outW, outH, out)
    }

    /**
     * Rotates by a small [angleDeg] around the image center and auto-zooms to the inscribed
     * rectangle so no blank corners appear.
     */
    private fun applyStraighten(src: StudioImage, angleDeg: Float): StudioImage {
        val w = src.width
        val h = src.height
        val srcPx = src.pixels
        val out = IntArray(w * h)

        val rad = angleDeg.toDouble() * PI / 180.0
        val absSin = abs(sin(rad))
        val absCos = abs(cos(rad))
        val zoom = max(
            absCos + absSin * (h.toDouble() / w.toDouble()),
            absCos + absSin * (w.toDouble() / h.toDouble()),
        )
        val invZoom = 1.0 / zoom
        val cosA = (cos(-rad) * invZoom).toFloat()
        val sinA = (sin(-rad) * invZoom).toFloat()
        val cx = (w - 1) * 0.5f
        val cy = (h - 1) * 0.5f
        val maxX = w - 1
        val maxY = h - 1

        for (y in 0 until h) {
            val dy = y - cy
            val row = y * w
            val baseX = -dy * sinA + cx
            val baseY = dy * cosA + cy
            for (x in 0 until w) {
                val dx = x - cx
                val sx = (dx * cosA + baseX).coerceIn(0f, maxX.toFloat())
                val sy = (dx * sinA + baseY).coerceIn(0f, maxY.toFloat())
                val x0 = sx.toInt()
                val y0 = sy.toInt()
                val x1 = min(maxX, x0 + 1)
                val y1 = min(maxY, y0 + 1)
                val fx = sx - x0
                val fy = sy - y0
                val w00 = (1f - fx) * (1f - fy)
                val w10 = fx * (1f - fy)
                val w01 = (1f - fx) * fy
                val w11 = fx * fy

                val p00 = srcPx[y0 * w + x0]
                val p10 = srcPx[y0 * w + x1]
                val p01 = srcPx[y1 * w + x0]
                val p11 = srcPx[y1 * w + x1]

                val a = (
                    ((p00 ushr 24) and 0xFF) * w00 + ((p10 ushr 24) and 0xFF) * w10 +
                        ((p01 ushr 24) and 0xFF) * w01 + ((p11 ushr 24) and 0xFF) * w11
                    ).roundToInt().coerceIn(0, 255)
                val r = (
                    ((p00 ushr 16) and 0xFF) * w00 + ((p10 ushr 16) and 0xFF) * w10 +
                        ((p01 ushr 16) and 0xFF) * w01 + ((p11 ushr 16) and 0xFF) * w11
                    ).roundToInt().coerceIn(0, 255)
                val g = (
                    ((p00 ushr 8) and 0xFF) * w00 + ((p10 ushr 8) and 0xFF) * w10 +
                        ((p01 ushr 8) and 0xFF) * w01 + ((p11 ushr 8) and 0xFF) * w11
                    ).roundToInt().coerceIn(0, 255)
                val b = (
                    (p00 and 0xFF) * w00 + (p10 and 0xFF) * w10 +
                        (p01 and 0xFF) * w01 + (p11 and 0xFF) * w11
                    ).roundToInt().coerceIn(0, 255)

                out[row + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return StudioImage(w, h, out)
    }

    private fun applyLightAndColorInPlace(pixels: IntArray, stack: EditStack) {
        val exposureScale = 2.0.pow(stack.effectiveExposureEv.toDouble()).toFloat()
        val contrastSlope = 1f + stack.effectiveContrast * 0.8f
        val highlights = stack.effectiveHighlights
        val shadows = stack.effectiveShadows
        val temp = stack.effectiveTemperature
        val tint = stack.effectiveTint
        val sat = stack.effectiveSaturation
        val vib = stack.effectiveVibrance

        // Precompute 256-entry tonal + white-balance channel LUTs.
        val rGain = (1f + temp * 0.18f + tint * 0.08f).coerceIn(0.6f, 1.4f)
        val gGain = (1f - tint * 0.16f).coerceIn(0.6f, 1.4f)
        val bGain = (1f - temp * 0.18f + tint * 0.08f).coerceIn(0.6f, 1.4f)

        val lutR = FloatArray(256)
        val lutG = FloatArray(256)
        val lutB = FloatArray(256)
        for (i in 0..255) {
            val base = toneCurve(i / 255f, exposureScale, highlights, shadows, contrastSlope)
            lutR[i] = (base * rGain).coerceIn(0f, 1f) * 255f
            lutG[i] = (base * gGain).coerceIn(0f, 1f) * 255f
            lutB[i] = (base * bGain).coerceIn(0f, 1f) * 255f
        }

        val needsColorSaturation = abs(sat) > 1e-4f || abs(vib) > 1e-4f
        if (!needsColorSaturation) {
            val intR = IntArray(256) { lutR[it].roundToInt().coerceIn(0, 255) }
            val intG = IntArray(256) { lutG[it].roundToInt().coerceIn(0, 255) }
            val intB = IntArray(256) { lutB[it].roundToInt().coerceIn(0, 255) }
            for (i in pixels.indices) {
                val argb = pixels[i]
                val a = argb and -0x1000000
                val r = intR[(argb ushr 16) and 0xFF]
                val g = intG[(argb ushr 8) and 0xFF]
                val b = intB[argb and 0xFF]
                pixels[i] = a or (r shl 16) or (g shl 8) or b
            }
            return
        }

        for (i in pixels.indices) {
            val argb = pixels[i]
            val a = argb and -0x1000000
            var r = lutR[(argb ushr 16) and 0xFF]
            var g = lutG[(argb ushr 8) and 0xFF]
            var b = lutB[argb and 0xFF]

            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val chroma = (maxC - minC) / 255f
            // Vibrance boosts muted colors more than already-saturated tones (preserving natural skin).
            val vibranceScale = vib * (1f - chroma) * 0.75f
            val satFactor = (1f + sat + vibranceScale).coerceAtLeast(0f)

            r = (luma + (r - luma) * satFactor).coerceIn(0f, 255f)
            g = (luma + (g - luma) * satFactor).coerceIn(0f, 255f)
            b = (luma + (b - luma) * satFactor).coerceIn(0f, 255f)

            pixels[i] = a or (r.roundToInt() shl 16) or (g.roundToInt() shl 8) or b.roundToInt()
        }
    }

    private fun toneCurve(
        v: Float,
        exposureScale: Float,
        highlights: Float,
        shadows: Float,
        contrastSlope: Float,
    ): Float {
        var t = (v * exposureScale).coerceIn(0f, 1f)
        if (abs(shadows) > 1e-4f) {
            val shadowWeight = (1f - t) * (1f - t)
            t = (t + shadows * 0.30f * shadowWeight).coerceIn(0f, 1f)
        }
        if (abs(highlights) > 1e-4f) {
            val highlightWeight = t * t
            t = (t + highlights * 0.30f * highlightWeight).coerceIn(0f, 1f)
        }
        if (abs(contrastSlope - 1f) > 1e-4f) {
            t = ((t - 0.5f) * contrastSlope + 0.5f).coerceIn(0f, 1f)
        }
        return t
    }

    private fun applyDetailInPlace(
        pixels: IntArray,
        width: Int,
        height: Int,
        noiseReduction: Float,
        sharpness: Float,
    ) {
        val count = width * height
        val luma = FloatArray(count)
        for (i in 0 until count) {
            val argb = pixels[i]
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            luma[i] = 0.2126f * r + 0.7152f * g + 0.0722f * b
        }

        val workingLuma = if (noiseReduction > 1e-4f) {
            val denoised = luma.copyOf()
            val edgeThreshold = 14f + noiseReduction * 24f
            val blend = noiseReduction * 0.65f
            for (y in 1 until height - 1) {
                val row = y * width
                for (x in 1 until width - 1) {
                    val idx = row + x
                    val c = luma[idx]
                    var sum = c
                    var w = 1f
                    val n1 = luma[idx - 1]
                    if (abs(n1 - c) < edgeThreshold) { sum += n1; w += 1f }
                    val n2 = luma[idx + 1]
                    if (abs(n2 - c) < edgeThreshold) { sum += n2; w += 1f }
                    val n3 = luma[idx - width]
                    if (abs(n3 - c) < edgeThreshold) { sum += n3; w += 1f }
                    val n4 = luma[idx + width]
                    if (abs(n4 - c) < edgeThreshold) { sum += n4; w += 1f }
                    val avg = sum / w
                    denoised[idx] = c + (avg - c) * blend
                }
            }
            denoised
        } else {
            luma
        }

        val sharpAmount = sharpness * 0.85f
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val idx = row + x
                val c = workingLuma[idx]
                var target = c
                if (sharpAmount > 1e-4f) {
                    val blur = 0.25f * (
                        workingLuma[idx - 1] + workingLuma[idx + 1] +
                            workingLuma[idx - width] + workingLuma[idx + width]
                        )
                    target = (c + (c - blur) * sharpAmount).coerceIn(0f, 255f)
                }
                val delta = (target - luma[idx]).roundToInt()
                if (delta != 0) {
                    val argb = pixels[idx]
                    val a = argb and -0x1000000
                    val r = (((argb ushr 16) and 0xFF) + delta).coerceIn(0, 255)
                    val g = (((argb ushr 8) and 0xFF) + delta).coerceIn(0, 255)
                    val b = ((argb and 0xFF) + delta).coerceIn(0, 255)
                    pixels[idx] = a or (r shl 16) or (g shl 8) or b
                }
            }
        }
    }
}

/**
 * Suggests a subtle, conservative starting [EditStack] from simple brightness, clipping, contrast
 * and color-cast measurements.
 */
object AutoEnhancer {
    fun suggest(image: StudioImage): EditStack {
        val pixels = image.pixels
        val step = max(1, pixels.size / 16_384)
        var samples = 0
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumLuma = 0.0
        var sumLumaSq = 0.0
        var shadowClips = 0
        var highlightClips = 0
        var sumChroma = 0.0

        var i = 0
        while (i < pixels.size) {
            val argb = pixels[i]
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            val y = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
            sumR += r
            sumG += g
            sumB += b
            sumLuma += y
            sumLumaSq += y * y
            if (y <= 0.03) shadowClips++
            if (y >= 0.97) highlightClips++
            sumChroma += (max(r, max(g, b)) - min(r, min(g, b))) / 255.0
            samples++
            i += step
        }

        if (samples == 0) return EditStack.DEFAULT

        val meanY = sumLuma / samples
        val stdY = sqrt(max(0.0, sumLumaSq / samples - meanY * meanY))
        val shadowShare = shadowClips.toDouble() / samples
        val highlightShare = highlightClips.toDouble() / samples
        val meanR = sumR / samples
        val meanG = sumG / samples
        val meanB = sumB / samples
        val avgChroma = sumChroma / samples

        val exposureEv = when {
            meanY < 0.36 -> ((0.44 - meanY) * 2.2).toFloat().coerceIn(0.10f, 0.95f)
            meanY > 0.68 -> ((0.56 - meanY) * 2.2).toFloat().coerceIn(-0.95f, -0.10f)
            else -> 0f
        }

        val shadows = when {
            shadowShare > 0.15 || meanY < 0.32 -> 0.30f
            shadowShare > 0.06 -> 0.15f
            else -> 0f
        }

        val highlights = when {
            highlightShare > 0.15 || meanY > 0.72 -> -0.35f
            highlightShare > 0.06 -> -0.15f
            else -> 0f
        }

        val contrast = when {
            stdY < 0.10 -> 0.28f
            stdY < 0.15 -> 0.14f
            else -> 0f
        }

        // Counter-balance color cast gently (only when mean brightness isn't clipped black/white).
        val temperature = if (meanY in 0.08..0.92) {
            val warmBias = (meanR - meanB) / 255.0
            if (abs(warmBias) > 0.06) (-warmBias * 1.4).toFloat().coerceIn(-0.45f, 0.45f) else 0f
        } else 0f

        val tint = if (meanY in 0.08..0.92) {
            val greenBias = (meanG - 0.5 * (meanR + meanB)) / 255.0
            if (abs(greenBias) > 0.05) (greenBias * 1.4).toFloat().coerceIn(-0.40f, 0.40f) else 0f
        } else 0f

        val vibrance = if (avgChroma < 0.10 && meanY in 0.12..0.88) 0.15f else 0f

        return EditStack(
            exposureEv = exposureEv,
            contrast = contrast,
            highlights = highlights,
            shadows = shadows,
            temperature = temperature,
            tint = tint,
            vibrance = vibrance,
        )
    }
}
