package app.parlance.core.framepick

import app.parlance.core.photoquality.ArgbImage

/** TEST DATA. Procedural bands and marks only. No messages, images from a phone or user data. */
internal object GeneratedScreens {
    const val WIDTH = 112
    const val HEIGHT = 192
    const val VIEW = HEIGHT - 2 * (HEIGHT / 16)
    const val STEP = 130

    fun gray(level: Int): Int = 0xff000000.toInt() or (level * 0x010101)

    fun flat(level: Int = 110) = ArgbImage(WIDTH, HEIGHT, IntArray(WIDTH * HEIGHT) { gray(level) })

    /** A long feed of blocks with variable alignment, line lengths and brightness. Fixed system bars. */
    fun feed(
        offset: Int = 0,
        width: Int = WIDTH,
        height: Int = HEIGHT,
        seed: Int = 7,
        dark: Boolean = false,
    ): ArgbImage {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val worldY = y + offset + 100_000
            val block = worldY / 21
            val line = worldY % 21
            val value = mix(block + seed)
            val left = if (value and 1 == 0) width / 16 else width / 3
            val length = width / 3 + (value ushr 1) % (width / 4)
            val shade = 125 + value % 85
            for (x in 0 until width) {
                val local = x - left
                val brightness = when {
                    y < height / 16 || y >= height - height / 16 -> 88
                    line < 3 || local !in 0 until length -> 244
                    line in 6..7 && local in 4 until length - 5 && (local + value % 4) % 5 != 0 -> 23
                    line in 12..13 && local in 4 until length * 2 / 3 -> 48
                    line == 17 && local in 4 until length / 2 -> 32
                    else -> shade
                }
                pixels[y * width + x] = gray(if (dark) 255 - brightness else brightness)
            }
        }
        return ArgbImage(width, height, pixels)
    }

    private fun mix(n: Int): Int {
        var value = n * 1103515245 + 12345
        value = (value xor (value ushr 13)) * 1664525
        return (value xor (value ushr 16)) and Int.MAX_VALUE
    }

    fun patch(image: ArgbImage, x: Int, y: Int, width: Int, height: Int, value: Int): ArgbImage {
        val copy = image.pixels.copyOf()
        for (row in y until y + height) {
            val start = row * image.width + x
            copy.fill(gray(value), start, start + width)
        }
        return ArgbImage(image.width, image.height, copy)
    }

    fun fade(image: ArgbImage, percent: Int): ArgbImage =
        ArgbImage(image.width, image.height, IntArray(image.pixels.size) {
            gray((image.pixels[it] and 255) * percent / 100)
        })

    fun soften(image: ArgbImage, strength: Int): ArgbImage {
        val width = image.width
        val output = image.pixels.copyOf()
        for (y in 1 until image.height - 1) {
            for (x in 1 until width - 1) {
                val index = y * width + x
                var sum = 0
                for (row in -1..1) {
                    for (col in -1..1) sum += image.pixels[index + row * width + col] and 255
                }
                val original = image.pixels[index] and 255
                output[index] = gray(((100 - strength) * original + strength * sum / 9) / 100)
            }
        }
        return ArgbImage(width, image.height, output)
    }
}
