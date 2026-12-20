package app.parlance.core.ratings

/**
 * Photo-craft criteria scored 1–10 by Gemini in X Lab (§18). Never evaluates a person's looks.
 */
enum class RatingCriterion {
    CLEAR_FACE,
    LIGHTING,
    COMPOSITION,
    AUTHENTICITY,
    FITS_CATEGORY,
}

/**
 * One AI rating run for a photo, with per-criterion scores in 1.0..10.0.
 * [toString] prints only the opaque [photoId] and criterion count.
 */
data class PhotoRatingRun(
    val photoId: String,
    val scores: Map<RatingCriterion, Double>,
    val category: String? = null,
) {
    init {
        require(photoId.isNotBlank()) { "photoId must not be blank." }
        require(scores.isNotEmpty()) { "Rating run must include at least one criterion score." }
        for ((criterion, value) in scores) {
            require(value.isFinite() && value in 1.0..10.0) {
                "Score for $criterion must be finite and in 1.0..10.0."
            }
        }
    }

    override fun toString(): String = "PhotoRatingRun(photoId=$photoId, criteria=${scores.size})"
}

/**
 * One head-to-head comparison where [winnerPhotoId] was preferred over [loserPhotoId] for photo
 * suitability in an optional [category]. [toString] prints opaque IDs only.
 */
data class HeadToHeadPick(
    val winnerPhotoId: String,
    val loserPhotoId: String,
    val category: String? = null,
) {
    init {
        require(winnerPhotoId.isNotBlank() && loserPhotoId.isNotBlank()) { "Photo IDs must not be blank." }
        require(winnerPhotoId != loserPhotoId) { "A photo cannot be compared against itself." }
    }

    override fun toString(): String = "HeadToHeadPick(winner=$winnerPhotoId, loser=$loserPhotoId)"
}

/**
 * Consensus summary for a single criterion on one photo.
 */
data class CriterionConsensus(
    val criterion: RatingCriterion,
    val median: Double,
    /** Spread (max - min) across the effective runs (after trimming 1 low & 1 high when runCount >= 5). */
    val spread: Double,
    val runCount: Int,
    val trimmedOutliers: Boolean,
    val disagreement: Boolean,
)

/**
 * Constructive photo-craft feedback notes per criterion. Never comments on looks or human worth.
 */
enum class PhotoFeedbackNote(val criterion: RatingCriterion?, val message: String) {
    FACE_COULD_BE_CLEARER(
        RatingCriterion.CLEAR_FACE,
        "Your face is a bit hard to see clearly; brighter focus or fewer obstructions could help.",
    ),
    LIGHTING_COULD_BE_BETTER(
        RatingCriterion.LIGHTING,
        "Lighting could be more even; facing soft natural light usually helps.",
    ),
    COMPOSITION_COULD_BE_STRONGER(
        RatingCriterion.COMPOSITION,
        "Framing or background distractions could be cleaner; a tighter crop might help.",
    ),
    COULD_FEEL_MORE_NATURAL(
        RatingCriterion.AUTHENTICITY,
        "This feels a little posed or heavily filtered; a more candid moment could come across warmer.",
    ),
    CATEGORY_FIT_IS_WEAK(
        RatingCriterion.FITS_CATEGORY,
        "This shot may fit a different profile category better.",
    ),
    CLEAR_FACE_STRENGTH(
        RatingCriterion.CLEAR_FACE,
        "Clear, easy-to-see face framing.",
    ),
    STRONG_LIGHTING(
        RatingCriterion.LIGHTING,
        "Clean, well-balanced lighting.",
    ),
    STRONG_COMPOSITION(
        RatingCriterion.COMPOSITION,
        "Strong framing and clean background.",
    ),
    NATURAL_AND_AUTHENTIC(
        RatingCriterion.AUTHENTICITY,
        "Feels natural and relaxed.",
    ),
    GREAT_CATEGORY_FIT(
        RatingCriterion.FITS_CATEGORY,
        "Fits this category well.",
    ),
    RUNS_DISAGREED_CONSIDER_RERATING(
        null,
        "Repeated rating runs disagreed noticeably; one more pass or a head-to-head comparison could clarify.",
    ),
}

/**
 * Combined consensus across all rated criteria for one photo.
 */
data class PhotoConsensus(
    val photoId: String,
    val criteria: Map<RatingCriterion, CriterionConsensus>,
    val overallScore: Double?,
    val runCount: Int,
    val hasDisagreement: Boolean,
    val feedback: List<PhotoFeedbackNote>,
) {
    override fun toString(): String =
        "PhotoConsensus(photoId=$photoId, runCount=$runCount, hasDisagreement=$hasDisagreement)"
}

enum class RankingStatus {
    RANKED,
    NOT_ENOUGH_DATA,
}

data class RankedPhoto(
    val rank: Int,
    val photoId: String,
    val combinedScore: Double,
    val aiScore: Double?,
    val headToHeadScore: Double?,
    val confidence: Double,
    val comparisonCount: Int,
    val ratingRunCount: Int,
    val hasDisagreement: Boolean,
    val feedback: List<PhotoFeedbackNote>,
) {
    override fun toString(): String =
        "RankedPhoto(rank=$rank, photoId=$photoId, confidence=$confidence)"
}

/**
 * Recommended pair of photos to compare next in order to resolve the closest ratings with the
 * fewest Gemini calls.
 */
data class ComparisonSuggestion(
    val photoA: String,
    val photoB: String,
    val existingComparisons: Int,
    val scoreGap: Double,
) {
    override fun toString(): String =
        "ComparisonSuggestion(photoA=$photoA, photoB=$photoB, existing=$existingComparisons)"
}

data class RatingsReport(
    val status: RankingStatus,
    val consensusByPhoto: Map<String, PhotoConsensus>,
    val rankedPhotos: List<RankedPhoto>,
    val nextComparisons: List<ComparisonSuggestion>,
) {
    override fun toString(): String =
        "RatingsReport(status=$status, photos=${consensusByPhoto.size}, ranked=${rankedPhotos.size}, nextComparisons=${nextComparisons.size})"
}
