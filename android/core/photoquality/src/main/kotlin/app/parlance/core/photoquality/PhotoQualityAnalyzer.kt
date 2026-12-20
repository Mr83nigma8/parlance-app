package app.parlance.core.photoquality

/**
 * Technical quality analysis for a single photo at zero-based [index].
 * If [duplicateOfIndex] is non-null, this photo is a near-duplicate of a sharper photo at that
 * zero-based index in the same batch.
 */
data class PhotoQualityResult(
    val index: Int,
    val metrics: PhotoMetrics,
    val dHash: Long,
    val score: Int,
    val reasons: List<String>,
    val duplicateOfIndex: Int? = null,
)

/**
 * Batch analysis output for a list of photos: per-photo results in input order, detected
 * near-duplicate groups, and the deduplicated indices keeping the sharpest photo from each group.
 */
data class BatchQualityReport(
    val results: List<PhotoQualityResult>,
    val duplicateGroups: List<DuplicateGroup>,
    val uniqueBestIndices: List<Int>,
)

/**
 * On-device photo-quality analyzer for X Discover.
 *
 * Downscales large images to [maxLongSide] pixels on the longest side, measures technical image
 * properties, computes a 64-bit dHash, groups near-duplicates within [maxDuplicateDistance] bits,
 * and produces a 0–100 score with plain reasons. Never evaluates people or attractiveness.
 */
class PhotoQualityAnalyzer(
    val maxLongSide: Int = ImageDownscaler.DEFAULT_MAX_LONG_SIDE,
    val maxDuplicateDistance: Int = DuplicateGrouper.DEFAULT_MAX_HAMMING_DISTANCE,
    val weights: ScoringWeights = ScoringWeights(),
) {
    init {
        require(maxLongSide > 0) { "maxLongSide must be positive." }
        require(maxDuplicateDistance in 0..64) { "maxDuplicateDistance must be in 0..64." }
    }

    fun analyze(width: Int, height: Int, pixels: IntArray): PhotoQualityResult =
        analyze(ArgbImage(width, height, pixels))

    fun analyze(image: ArgbImage): PhotoQualityResult = analyzeSingle(index = 0, image = image)

    fun analyzeBatch(images: List<ArgbImage>): BatchQualityReport {
        if (images.isEmpty()) {
            return BatchQualityReport(
                results = emptyList(),
                duplicateGroups = emptyList(),
                uniqueBestIndices = emptyList(),
            )
        }

        val initial = images.mapIndexed { index, image -> analyzeSingle(index, image) }
        val fingerprints = initial.map { result ->
            PhotoFingerprint(
                index = result.index,
                dHash = result.dHash,
                sharpness = result.metrics.sharpness,
                tieBreakerScore = result.score,
            )
        }

        val groups = DuplicateGrouper.group(fingerprints, maxDuplicateDistance)
        val duplicateOf = HashMap<Int, Int>()
        for (group in groups) {
            for (member in group.memberIndices) {
                if (member != group.sharpestIndex) {
                    duplicateOf[member] = group.sharpestIndex
                }
            }
        }

        val finalResults = initial.map { base ->
            val keeper = duplicateOf[base.index]
            if (keeper == null) {
                base
            } else {
                val adjusted = QualityScorer.score(
                    metrics = base.metrics,
                    weights = weights,
                    duplicateOfIndex = keeper,
                )
                base.copy(
                    score = adjusted.score,
                    reasons = adjusted.reasons,
                    duplicateOfIndex = keeper,
                )
            }
        }

        val uniqueBest = finalResults
            .filter { it.duplicateOfIndex == null }
            .map { it.index }

        return BatchQualityReport(
            results = finalResults,
            duplicateGroups = groups,
            uniqueBestIndices = uniqueBest,
        )
    }

    private fun analyzeSingle(index: Int, image: ArgbImage): PhotoQualityResult {
        val scaled = ImageDownscaler.downscale(image, maxLongSide)
        val analysis = PhotoMetricsCalculator.measureWithLuma(scaled)
        val dHash = DifferenceHash.computeFromLuma(analysis.width, analysis.height, analysis.luma)
        val assessment = QualityScorer.score(analysis.metrics, weights)
        return PhotoQualityResult(
            index = index,
            metrics = analysis.metrics,
            dHash = dHash,
            score = assessment.score,
            reasons = assessment.reasons,
            duplicateOfIndex = null,
        )
    }
}
