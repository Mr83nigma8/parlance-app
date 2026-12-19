package app.parlance.core.photoquality

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * TEST DATA. Purely mathematical synthetic image generators for unit and performance tests.
 * Never uses real photos.
 */
internal object SyntheticImages {
    fun rgb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    fun gray(value: Int, a: Int = 255): Int = rgb(value, value, value, a)

    fun solid(width: Int, height: Int, color: Int): ArgbImage =
        ArgbImage(width, height, IntArray(width * height) { color })

    fun checkerboard(
        width: Int,
        height: Int,
        cellSize: Int,
        light: Int = gray(230),
        dark: Int = gray(25),
    ): ArgbImage {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val cy = y / cellSize
            val row = y * width
            for (x in 0 until width) {
                val cx = x / cellSize
                pixels[row + x] = if (((cx + cy) and 1) == 0) light else dark
            }
        }
        return ArgbImage(width, height, pixels)
    }

    fun horizontalGrayGradient(
        width: Int,
        height: Int,
        startGray: Int = 0,
        endGray: Int = 255,
    ): ArgbImage {
        val pixels = IntArray(width * height)
        val denom = max(1, width - 1)
        for (x in 0 until width) {
            val v = (startGray + (endGray - startGray) * (x.toDouble() / denom)).roundToInt().coerceIn(0, 255)
            val color = gray(v)
            for (y in 0 until height) {
                pixels[y * width + x] = color
            }
        }
        return ArgbImage(width, height, pixels)
    }

    fun colorfulGradient(width: Int, height: Int): ArgbImage {
        val pixels = IntArray(width * height)
        val denomX = max(1, width - 1).toDouble()
        val denomY = max(1, height - 1).toDouble()
        for (y in 0 until height) {
            val ty = y / denomY
            val row = y * width
            for (x in 0 until width) {
                val tx = x / denomX
                val r = (40 + 190 * tx).roundToInt().coerceIn(0, 255)
                val g = (40 + 180 * (1.0 - ty)).roundToInt().coerceIn(0, 255)
                val b = (50 + 170 * (1.0 - tx) * ty).roundToInt().coerceIn(0, 255)
                pixels[row + x] = rgb(r, g, b)
            }
        }
        return ArgbImage(width, height, pixels)
    }

    /**
     * Generates a structured, colorful synthetic landscape with clear low-frequency layout and
     * crisp edges (sky gradient, bright disc, geometric towers, foreground stripes).
     * Different [variant] values produce structurally unrelated layouts.
     */
    fun structuredScene(width: Int, height: Int, variant: Int = 0): ArgbImage {
        val pixels = IntArray(width * height)
        val w = width.toDouble()
        val h = height.toDouble()

        for (y in 0 until height) {
            val ny = y / h
            val row = y * width
            for (x in 0 until width) {
                val nx = x / w
                var r: Int
                var g: Int
                var b: Int

                if (variant == 0) {
                    // Sunlit sky (brighter on left, deeper blue on right) over rolling hills
                    if (ny < 0.55) {
                        r = (215 - 140 * nx - 25 * (ny / 0.55)).roundToInt()
                        g = (220 - 95 * nx - 20 * (ny / 0.55)).roundToInt()
                        b = (240 - 30 * nx + 10 * (ny / 0.55)).roundToInt()
                    } else {
                        val hill = 0.08 * sin(nx * PI * 2.0)
                        r = (35 + 100 * nx + if (ny > 0.75 + hill) 20 else 0).roundToInt()
                        g = (65 + 75 * (1.0 - nx) + if (ny < 0.75 + hill) 20 else -15).roundToInt()
                        b = (35 + 45 * nx).roundToInt()
                    }
                    // Bright warm disc in upper-left
                    val dx = nx - 0.22
                    val dy = ny - 0.22
                    if (dx * dx + dy * dy < 0.015) {
                        r = 242; g = 212; b = 72
                    }
                    // Crisp coral and charcoal architectural block on right
                    if (nx in 0.62..0.86 && ny in 0.28..0.72) {
                        val window = (((x / max(4, width / 40)) + (y / max(4, height / 30))) and 1) == 0
                        if (window) {
                            r = 232; g = 118; b = 88
                        } else {
                            r = 58; g = 30; b = 42
                        }
                    }
                    // Crisp teal and cream tile block on lower-left
                    if (nx in 0.10..0.40 && ny in 0.62..0.84) {
                        val tile = (((x / max(4, width / 40)) + (y / max(4, height / 30))) and 1) == 0
                        if (tile) {
                            r = 42; g = 185; b = 190
                        } else {
                            r = 215; g = 228; b = 220
                        }
                    }
                } else {
                    // Structurally opposite layout: dark left, bright diagonal right, purple grid
                    if (nx < 0.45) {
                        r = (35 + 45 * ny + 30 * nx).roundToInt()
                        g = (30 + 50 * nx + 20 * ny).roundToInt()
                        b = (85 + 110 * (1.0 - ny)).roundToInt()
                    } else {
                        r = (225 - 80 * ny - 25 * (nx - 0.45)).roundToInt()
                        g = (190 - 70 * (nx - 0.45)).roundToInt()
                        b = (70 + 120 * ny).roundToInt()
                    }
                    // Bright circle in bottom-right
                    val dx = nx - 0.78
                    val dy = ny - 0.76
                    if (dx * dx + dy * dy < 0.018) {
                        r = 238; g = 240; b = 210
                    }
                    // Checker pillar on left
                    if (nx in 0.10..0.34 && ny in 0.18..0.68) {
                        val check = (((x / max(4, width / 36)) + (y / max(4, height / 36))) and 1) == 0
                        if (check) {
                            r = 230; g = 140; b = 55
                        } else {
                            r = 45; g = 55; b = 120
                        }
                    }
                }

                pixels[row + x] = rgb(
                    r.coerceIn(0, 255),
                    g.coerceIn(0, 255),
                    b.coerceIn(0, 255),
                )
            }
        }
        return ArgbImage(width, height, pixels)
    }

    /** Separable box blur repeated [passes] times (approximates Gaussian blur for passes >= 2). */
    fun boxBlur(image: ArgbImage, radius: Int, passes: Int = 1): ArgbImage {
        require(radius >= 1 && passes >= 1)
        var current = image.pixels.copyOf()
        val temp = IntArray(current.size)
        val w = image.width
        val h = image.height
        val kernelSize = 2 * radius + 1

        repeat(passes) {
            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var a = 0
                    for (k in -radius..radius) {
                        val sx = (x + k).coerceIn(0, w - 1)
                        val p = current[row + sx]
                        a += (p ushr 24) and 0xFF
                        r += (p ushr 16) and 0xFF
                        g += (p ushr 8) and 0xFF
                        b += p and 0xFF
                    }
                    temp[row + x] = rgb(r / kernelSize, g / kernelSize, b / kernelSize, a / kernelSize)
                }
            }
            // Vertical pass
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var a = 0
                    for (k in -radius..radius) {
                        val sy = (y + k).coerceIn(0, h - 1)
                        val p = temp[sy * w + x]
                        a += (p ushr 24) and 0xFF
                        r += (p ushr 16) and 0xFF
                        g += (p ushr 8) and 0xFF
                        b += p and 0xFF
                    }
                    current[row + x] = rgb(r / kernelSize, g / kernelSize, b / kernelSize, a / kernelSize)
                }
            }
        }
        return ArgbImage(w, h, current)
    }

    /** Adds deterministic zero-mean Gaussian luminance noise of standard deviation [sigma]. */
    fun addGaussianNoise(image: ArgbImage, sigma: Double, seed: Long = 42L): ArgbImage {
        val random = Random(seed)
        val src = image.pixels
        val out = IntArray(src.size)
        var i = 0
        while (i < src.size) {
            val u1 = max(1e-12, random.nextDouble())
            val u2 = random.nextDouble()
            val mag = sigma * sqrt(-2.0 * ln(u1))
            val z0 = mag * cos(2.0 * PI * u2)
            val z1 = mag * sin(2.0 * PI * u2)

            out[i] = offsetPixel(src[i], z0)
            if (i + 1 < src.size) {
                out[i + 1] = offsetPixel(src[i + 1], z1)
            }
            i += 2
        }
        return ArgbImage(image.width, image.height, out)
    }

    private fun offsetPixel(argb: Int, delta: Double): Int {
        val d = delta.roundToInt()
        val a = (argb ushr 24) and 0xFF
        val r = (((argb ushr 16) and 0xFF) + d).coerceIn(0, 255)
        val g = (((argb ushr 8) and 0xFF) + d).coerceIn(0, 255)
        val b = ((argb and 0xFF) + d).coerceIn(0, 255)
        return rgb(r, g, b, a)
    }

    /** Shifts an image by ([dx], [dy]) pixels, clamping edge pixels to fill the border. */
    fun shift(image: ArgbImage, dx: Int, dy: Int): ArgbImage {
        val w = image.width
        val h = image.height
        val src = image.pixels
        val out = IntArray(src.size)
        for (y in 0 until h) {
            val sy = (y - dy).coerceIn(0, h - 1)
            val srcRow = sy * w
            val dstRow = y * w
            for (x in 0 until w) {
                val sx = (x - dx).coerceIn(0, w - 1)
                out[dstRow + x] = src[srcRow + sx]
            }
        }
        return ArgbImage(w, h, out)
    }

    /** Rescales an image to ([newWidth], [newHeight]) via bilinear sampling. */
    fun rescaleBilinear(image: ArgbImage, newWidth: Int, newHeight: Int): ArgbImage {
        val srcW = image.width
        val srcH = image.height
        val src = image.pixels
        val out = IntArray(newWidth * newHeight)
        for (y in 0 until newHeight) {
            val sy = (y + 0.5) * srcH / newHeight - 0.5
            val y0 = sy.toInt().coerceIn(0, srcH - 1)
            val y1 = min(srcH - 1, y0 + 1)
            val fy = (sy - y0).coerceIn(0.0, 1.0)
            val dstRow = y * newWidth
            for (x in 0 until newWidth) {
                val sx = (x + 0.5) * srcW / newWidth - 0.5
                val x0 = sx.toInt().coerceIn(0, srcW - 1)
                val x1 = min(srcW - 1, x0 + 1)
                val fx = (sx - x0).coerceIn(0.0, 1.0)

                val p00 = src[y0 * srcW + x0]
                val p10 = src[y0 * srcW + x1]
                val p01 = src[y1 * srcW + x0]
                val p11 = src[y1 * srcW + x1]

                fun interp(shift: Int): Int {
                    val c00 = (p00 ushr shift) and 0xFF
                    val c10 = (p10 ushr shift) and 0xFF
                    val c01 = (p01 ushr shift) and 0xFF
                    val c11 = (p11 ushr shift) and 0xFF
                    val top = c00 + (c10 - c00) * fx
                    val bottom = c01 + (c11 - c01) * fx
                    return (top + (bottom - top) * fy).roundToInt().coerceIn(0, 255)
                }

                out[dstRow + x] = rgb(interp(16), interp(8), interp(0), interp(24))
            }
        }
        return ArgbImage(newWidth, newHeight, out)
    }
}
