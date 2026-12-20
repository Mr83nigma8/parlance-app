package app.parlance.core.photoquality

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * All photo-quality scoring weights in one place. Metric weights are normalized by their sum so
 * callers can adjust individual components while keeping the resulting score in 0..100.
 */
data class ScoringWeights(
    val sharpness: Double = 0.35,
    val exposure: Double = 0.25,
    val contrast: Double = 0.15,
    val noise: Double = 0.15,
    val colorfulness: Double = 0.10,
    /** Points subtracted when a photo is a non-sharpest near-duplicate in a batch. */
    val duplicatePenalty: Double = 15.0,
) {
    init {
        require(sharpness.isFinite() && sharpness >= 0.0) { "sharpness weight must be non-negative." }
        require(exposure.isFinite() && exposure >= 0.0) { "exposure weight must be non-negative." }
        require(contrast.isFinite() && contrast >= 0.0) { "contrast weight must be non-negative." }
        require(noise.isFinite() && noise >= 0.0) { "noise weight must be non-negative." }
        require(colorfulness.isFinite() && colorfulness >= 0.0) { "colorfulness weight must be non-negative." }
        require(totalMetricWeight > 0.0) { "At least one metric weight must be positive." }
        require(duplicatePenalty.isFinite() && duplicatePenalty in 0.0..100.0) {
            "duplicatePenalty must be in 0..100."
        }
    }

    val totalMetricWeight: Double
        get() = sharpness + exposure + contrast + noise + colorfulness
}

/**
 * Technical 0–100 photo quality score with plain-language reasons describing image issues only.
 */
data class QualityAssessment(
    val score: Int,
    val reasons: List<String>,
)

/**
 * Turns [PhotoMetrics] into a 0–100 technical quality score and plain reasons.
 * Judges the photo's technical quality only (focus, lighting, contrast, grain, color, duplicates).
 */
object QualityScorer {
    // 4-neighbor Laplacian kernel [0,1,0; 1,-4,1; 0,1,0] has squared-weight sum 20, so additive
    // noise of std dev sigma inflates Laplacian variance by ~20 * sigma^2. A slight margin (22)
    // ramped in above the clean-texture floor keeps clean photos untouched while preventing
    // noisy flat frames from scoring as sharp.
    private const val LAPLACIAN_NOISE_VARIANCE_FACTOR = 22.0
    private const val NOISE_ADJUST_START = 3.0
    private const val NOISE_ADJUST_RAMP = 5.0
    private const val SHARPNESS_CURVE_SCALE = 140.0

    internal const val VERY_BLURRY_SHARPNESS = 45.0
    internal const val SLIGHTLY_BLURRY_SHARPNESS = 120.0

    internal const val VERY_DARK_BRIGHTNESS = 0.18
    internal const val SLIGHTLY_DARK_BRIGHTNESS = 0.28
    internal const val SLIGHTLY_BRIGHT_BRIGHTNESS = 0.72
    internal const val VERY_BRIGHT_BRIGHTNESS = 0.82

    internal const val IDEAL_BRIGHTNESS_MIN = 0.30
    internal const val IDEAL_BRIGHTNESS_MAX = 0.70
    internal const val FREE_CLIP_FRACTION = 0.03
    internal const val FULL_CLIP_PENALTY_RANGE = 0.40
    internal const val CLIPPED_HIGHLIGHTS_REASON_THRESHOLD = 0.15
    internal const val CLIPPED_SHADOWS_REASON_THRESHOLD = 0.25

    internal const val TARGET_CONTRAST = 0.16
    internal const val VERY_LOW_CONTRAST = 0.08
    internal const val LOW_CONTRAST = 0.13

    internal const val CLEAN_NOISE = 4.0
    internal const val NOISE_PENALTY_RANGE = 24.0
    internal const val SLIGHTLY_GRAINY_NOISE = 10.0
    internal const val VERY_GRAINY_NOISE = 18.0

    internal const val TARGET_COLORFULNESS = 35.0
    internal const val LOW_COLORFULNESS = 12.0

    /**
     * Scores [metrics] using [weights]. Pass [duplicateOfIndex] (zero-based index of the sharpest
     * photo in its duplicate group) when the photo is a redundant near-duplicate in a batch.
     */
    fun score(
        metrics: PhotoMetrics,
        weights: ScoringWeights = ScoringWeights(),
        duplicateOfIndex: Int? = null,
    ): QualityAssessment {
        require(duplicateOfIndex == null || duplicateOfIndex >= 0) {
            "duplicateOfIndex must be non-negative."
        }

        val noiseRamp = ((metrics.noise - NOISE_ADJUST_START) / NOISE_ADJUST_RAMP).coerceIn(0.0, 1.0)
        val effectiveSharpness = max(
            0.0,
            metrics.sharpness - noiseRamp * LAPLACIAN_NOISE_VARIANCE_FACTOR * metrics.noise * metrics.noise,
        )
        val sharpnessScore = (1.0 - exp(-effectiveSharpness / SHARPNESS_CURVE_SCALE)).coerceIn(0.0, 1.0)

        val brightnessScore = when {
            metrics.meanBrightness < IDEAL_BRIGHTNESS_MIN ->
                metrics.meanBrightness / IDEAL_BRIGHTNESS_MIN
            metrics.meanBrightness > IDEAL_BRIGHTNESS_MAX ->
                (1.0 - metrics.meanBrightness) / (1.0 - IDEAL_BRIGHTNESS_MAX)
            else -> 1.0
        }.coerceIn(0.0, 1.0)

        val excessClip = max(0.0, metrics.clippedShadows - FREE_CLIP_FRACTION) +
            max(0.0, metrics.clippedHighlights - FREE_CLIP_FRACTION)
        val clipPenalty = min(1.0, excessClip / FULL_CLIP_PENALTY_RANGE)
        val exposureScore = (0.6 * brightnessScore + 0.4 * (1.0 - clipPenalty)).coerceIn(0.0, 1.0)

        val contrastScore = (metrics.contrast / TARGET_CONTRAST).coerceIn(0.0, 1.0)
        val noiseScore = (1.0 - (metrics.noise - CLEAN_NOISE) / NOISE_PENALTY_RANGE).coerceIn(0.0, 1.0)
        val colorfulnessScore = (metrics.colorfulness / TARGET_COLORFULNESS).coerceIn(0.0, 1.0)

        val weighted = (
            sharpnessScore * weights.sharpness +
                exposureScore * weights.exposure +
                contrastScore * weights.contrast +
                noiseScore * weights.noise +
                colorfulnessScore * weights.colorfulness
            ) / weights.totalMetricWeight

        val rawScore = weighted * 100.0 - if (duplicateOfIndex != null) weights.duplicatePenalty else 0.0
        val finalScore = rawScore.roundToInt().coerceIn(0, 100)

        val reasons = buildList {
            when {
                effectiveSharpness < VERY_BLURRY_SHARPNESS -> add("very blurry")
                effectiveSharpness < SLIGHTLY_BLURRY_SHARPNESS -> add("a little blurry")
            }

            when {
                metrics.meanBrightness < VERY_DARK_BRIGHTNESS -> add("very dark")
                metrics.meanBrightness < SLIGHTLY_DARK_BRIGHTNESS -> add("a little dark")
                metrics.meanBrightness > VERY_BRIGHT_BRIGHTNESS -> add("very bright")
                metrics.meanBrightness > SLIGHTLY_BRIGHT_BRIGHTNESS -> add("a little bright")
            }

            if (metrics.clippedHighlights >= CLIPPED_HIGHLIGHTS_REASON_THRESHOLD &&
                metrics.meanBrightness <= VERY_BRIGHT_BRIGHTNESS
            ) {
                add("bright areas lost detail")
            }
            if (metrics.clippedShadows >= CLIPPED_SHADOWS_REASON_THRESHOLD &&
                metrics.meanBrightness >= VERY_DARK_BRIGHTNESS
            ) {
                add("dark areas lost detail")
            }

            when {
                metrics.contrast < VERY_LOW_CONTRAST -> add("very low contrast")
                metrics.contrast < LOW_CONTRAST -> add("low contrast")
            }

            when {
                metrics.noise >= VERY_GRAINY_NOISE -> add("very grainy")
                metrics.noise >= SLIGHTLY_GRAINY_NOISE -> add("a little grainy")
            }

            if (metrics.colorfulness < LOW_COLORFULNESS && metrics.meanBrightness in 0.05..0.95) {
                add("little color")
            }

            if (duplicateOfIndex != null) {
                add("nearly the same as photo ${duplicateOfIndex + 1}")
            }
        }

        return QualityAssessment(score = finalScore, reasons = reasons)
    }
}
