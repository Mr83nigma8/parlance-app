package app.parlance.core.photoquality

/**
 * In-memory ARGB_8888 image represented as [width], [height] and row-major [pixels].
 *
 * [toString] reports dimensions only and never dumps pixel data.
 */
class ArgbImage(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    init {
        require(width > 0) { "Image width must be positive." }
        require(height > 0) { "Image height must be positive." }
        require(width.toLong() * height.toLong() == pixels.size.toLong()) {
            "Pixel array length must match width * height."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ArgbImage) return false
        return width == other.width && height == other.height && pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + pixels.contentHashCode()
        return result
    }

    override fun toString(): String = "ArgbImage(width=$width, height=$height)"
}
