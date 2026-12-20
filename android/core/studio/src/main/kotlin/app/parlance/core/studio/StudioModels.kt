package app.parlance.core.studio

import kotlin.math.abs
import kotlin.math.min
import kotlinx.serialization.Serializable

/**
 * Minimal standalone ARGB_8888 pixel buffer for the CPU reference renderer.
 * [toString] reports dimensions only and never dumps pixel data.
 */
class StudioImage(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "Image dimensions must be positive." }
        require(width.toLong() * height.toLong() == pixels.size.toLong()) {
            "Pixel count must match width * height."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StudioImage) return false
        return width == other.width && height == other.height && pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + pixels.contentHashCode()
        return result
    }

    override fun toString(): String = "StudioImage(width=$width, height=$height)"
}

enum class AspectPreset(val ratio: Float?) {
    FREE(null),
    SQUARE_1_1(1f),
    PORTRAIT_4_5(4f / 5f),
    PORTRAIT_3_4(3f / 4f),
    LANDSCAPE_4_3(4f / 3f),
    WIDESCREEN_16_9(16f / 9f),
}

/**
 * Normalized crop rectangle in `[0, 1]` image coordinates.
 */
@Serializable
data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    init {
        require(left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite()) {
            "Crop bounds must be finite."
        }
        require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f) {
            "Crop bounds must be in 0..1."
        }
        require(left < right && top < bottom) { "Crop rect must have positive width and height." }
    }

    val isFull: Boolean
        get() = left == 0f && top == 0f && right == 1f && bottom == 1f

    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        val FULL = CropRect(0f, 0f, 1f, 1f)

        /** Computes the largest centered crop inside an image of ([imageWidth], [imageHeight]) matching [preset]. */
        fun centeredForAspect(imageWidth: Int, imageHeight: Int, preset: AspectPreset): CropRect {
            require(imageWidth > 0 && imageHeight > 0) { "Image dimensions must be positive." }
            val target = preset.ratio ?: return FULL
            val current = imageWidth.toFloat() / imageHeight.toFloat()
            return if (current > target) {
                val normW = min(1f, target / current)
                val pad = (1f - normW) * 0.5f
                CropRect(left = pad, top = 0f, right = 1f - pad, bottom = 1f)
            } else {
                val normH = min(1f, current / target)
                val pad = (1f - normH) * 0.5f
                CropRect(left = 0f, top = pad, right = 1f, bottom = 1f - pad)
            }
        }
    }
}

enum class AdjustmentKind(val min: Float, val max: Float, val defaultValue: Float) {
    EXPOSURE_EV(-2f, 2f, 0f),
    CONTRAST(-1f, 1f, 0f),
    HIGHLIGHTS(-1f, 1f, 0f),
    SHADOWS(-1f, 1f, 0f),
    TEMPERATURE(-1f, 1f, 0f),
    TINT(-1f, 1f, 0f),
    SATURATION(-1f, 1f, 0f),
    VIBRANCE(-1f, 1f, 0f),
    SHARPNESS(0f, 1f, 0f),
    NOISE_REDUCTION(0f, 1f, 0f),
    STRAIGHTEN_DEG(-15f, 15f, 0f),
    INTENSITY(0f, 1f, 1f),
    CROP(0f, 1f, 0f),
    ROTATION(0f, 3f, 0f),
    FLIP_HORIZONTAL(0f, 1f, 0f),
    FLIP_VERTICAL(0f, 1f, 0f),
}

/**
 * Immutable non-destructive edit stack for X Studio (§16).
 *
 * Preserves authentic appearance: geometry consists strictly of crop, 90° turns, flips and a small
 * straighten angle — never warps, liquify or facial/body reshaping.
 *
 * [intensity] scales all light, color, detail and straighten adjustments uniformly while keeping
 * explicit framing choices (crop, 90° rotation, flips) intact.
 */
@Serializable
data class EditStack(
    val exposureEv: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val sharpness: Float = 0f,
    val noiseReduction: Float = 0f,
    val crop: CropRect = CropRect.FULL,
    val rotationTurns: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val straightenDeg: Float = 0f,
    val intensity: Float = 1f,
) {
    init {
        checkRange(exposureEv, AdjustmentKind.EXPOSURE_EV)
        checkRange(contrast, AdjustmentKind.CONTRAST)
        checkRange(highlights, AdjustmentKind.HIGHLIGHTS)
        checkRange(shadows, AdjustmentKind.SHADOWS)
        checkRange(temperature, AdjustmentKind.TEMPERATURE)
        checkRange(tint, AdjustmentKind.TINT)
        checkRange(saturation, AdjustmentKind.SATURATION)
        checkRange(vibrance, AdjustmentKind.VIBRANCE)
        checkRange(sharpness, AdjustmentKind.SHARPNESS)
        checkRange(noiseReduction, AdjustmentKind.NOISE_REDUCTION)
        checkRange(straightenDeg, AdjustmentKind.STRAIGHTEN_DEG)
        checkRange(intensity, AdjustmentKind.INTENSITY)
        require(rotationTurns in 0..3) { "rotationTurns must be in 0..3." }
    }

    val effectiveExposureEv: Float get() = exposureEv * intensity
    val effectiveContrast: Float get() = contrast * intensity
    val effectiveHighlights: Float get() = highlights * intensity
    val effectiveShadows: Float get() = shadows * intensity
    val effectiveTemperature: Float get() = temperature * intensity
    val effectiveTint: Float get() = tint * intensity
    val effectiveSaturation: Float get() = saturation * intensity
    val effectiveVibrance: Float get() = vibrance * intensity
    val effectiveSharpness: Float get() = sharpness * intensity
    val effectiveNoiseReduction: Float get() = noiseReduction * intensity
    val effectiveStraightenDeg: Float get() = straightenDeg * intensity

    val hasTonalOrColorEdits: Boolean
        get() = abs(effectiveExposureEv) > EPS ||
            abs(effectiveContrast) > EPS ||
            abs(effectiveHighlights) > EPS ||
            abs(effectiveShadows) > EPS ||
            abs(effectiveTemperature) > EPS ||
            abs(effectiveTint) > EPS ||
            abs(effectiveSaturation) > EPS ||
            abs(effectiveVibrance) > EPS

    val hasDetailEdits: Boolean
        get() = effectiveSharpness > EPS || effectiveNoiseReduction > EPS

    val hasGeometryEdits: Boolean
        get() = !crop.isFull ||
            rotationTurns != 0 ||
            flipHorizontal ||
            flipVertical ||
            abs(effectiveStraightenDeg) > EPS

    /** True when rendering this stack leaves every pixel identical to the original. */
    val isIdentity: Boolean
        get() = !hasTonalOrColorEdits && !hasDetailEdits && !hasGeometryEdits

    fun rotatedClockwise(turns: Int = 1): EditStack =
        copy(rotationTurns = Math.floorMod(rotationTurns + turns, 4))

    fun resetAdjustment(kind: AdjustmentKind): EditStack = when (kind) {
        AdjustmentKind.EXPOSURE_EV -> copy(exposureEv = 0f)
        AdjustmentKind.CONTRAST -> copy(contrast = 0f)
        AdjustmentKind.HIGHLIGHTS -> copy(highlights = 0f)
        AdjustmentKind.SHADOWS -> copy(shadows = 0f)
        AdjustmentKind.TEMPERATURE -> copy(temperature = 0f)
        AdjustmentKind.TINT -> copy(tint = 0f)
        AdjustmentKind.SATURATION -> copy(saturation = 0f)
        AdjustmentKind.VIBRANCE -> copy(vibrance = 0f)
        AdjustmentKind.SHARPNESS -> copy(sharpness = 0f)
        AdjustmentKind.NOISE_REDUCTION -> copy(noiseReduction = 0f)
        AdjustmentKind.STRAIGHTEN_DEG -> copy(straightenDeg = 0f)
        AdjustmentKind.INTENSITY -> copy(intensity = 1f)
        AdjustmentKind.CROP -> copy(crop = CropRect.FULL)
        AdjustmentKind.ROTATION -> copy(rotationTurns = 0)
        AdjustmentKind.FLIP_HORIZONTAL -> copy(flipHorizontal = false)
        AdjustmentKind.FLIP_VERTICAL -> copy(flipVertical = false)
    }

    companion object {
        private const val EPS = 1e-5f
        val DEFAULT = EditStack()

        private fun checkRange(value: Float, kind: AdjustmentKind) {
            require(value.isFinite() && value in kind.min..kind.max) {
                "${kind.name} must be finite and in ${kind.min}..${kind.max}."
            }
        }
    }
}

/**
 * Bounded undo/redo history of immutable [EditStack] snapshots.
 */
class EditHistory(
    initial: EditStack = EditStack.DEFAULT,
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    init {
        require(maxEntries >= 1) { "maxEntries must be at least 1." }
    }

    private val undoStack = ArrayDeque<EditStack>()
    private val redoStack = ArrayDeque<EditStack>()

    var current: EditStack = initial
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    fun snapshot(): EditStack = current

    fun apply(next: EditStack): EditStack {
        if (next == current) return current
        undoStack.addLast(current)
        while (undoStack.size > maxEntries) undoStack.removeFirst()
        redoStack.clear()
        current = next
        return current
    }

    fun update(transform: (EditStack) -> EditStack): EditStack = apply(transform(current))

    fun undo(): EditStack {
        if (undoStack.isEmpty()) return current
        redoStack.addLast(current)
        current = undoStack.removeLast()
        return current
    }

    fun redo(): EditStack {
        if (redoStack.isEmpty()) return current
        undoStack.addLast(current)
        while (undoStack.size > maxEntries) undoStack.removeFirst()
        current = redoStack.removeLast()
        return current
    }

    fun resetAll(): EditStack = apply(EditStack.DEFAULT)

    fun resetOne(kind: AdjustmentKind): EditStack = apply(current.resetAdjustment(kind))

    override fun toString(): String =
        "EditHistory(undoCount=$undoCount, redoCount=$redoCount, isIdentity=${current.isIdentity})"

    companion object {
        const val DEFAULT_MAX_ENTRIES = 50
    }
}
