package app.parlance.core.lineup

import java.time.Instant

/**
 * Photo library categories from §14.
 */
enum class PhotoCategory {
    PRIMARY,
    EVERYDAY,
    FULL_BODY,
    HOBBIES,
    TRAVEL,
    SPORTS_FITNESS,
    PETS,
    OUTDOORS,
    PROFESSIONAL_FORMAL,
    SOCIAL,
    VIBE,
    CUSTOM,
}

/**
 * Standalone input photo record so `:core:lineup` depends on no other module.
 * All scores reflect photo quality and composition only, never a person's looks.
 * [toString] prints only the opaque [id].
 */
data class LineupPhoto(
    val id: String,
    val categories: Set<PhotoCategory> = emptySet(),
    val qualityScore: Int? = null,
    val duplicateGroup: String? = null,
    val faceCount: Int? = null,
    val faceClearlyVisible: Boolean? = null,
    val takenAt: Instant? = null,
    val favorite: Boolean = false,
    val aiRating: Double? = null,
) {
    init {
        require(id.isNotBlank()) { "Photo id must not be blank." }
        require(qualityScore == null || qualityScore in 0..100) { "qualityScore must be in 0..100." }
        require(faceCount == null || faceCount >= 0) { "faceCount must be non-negative." }
        require(aiRating == null || (aiRating.isFinite() && aiRating in 0.0..100.0)) {
            "aiRating must be finite and in 0..100."
        }
    }

    internal val isGroupPhoto: Boolean get() = (faceCount ?: 0) >= 2
    internal val isSoloPhoto: Boolean get() = faceCount == 1

    override fun toString(): String = "LineupPhoto(id=$id)"
}

enum class SlotReason(val explanation: String) {
    PINNED_BY_OWNER("Pinned in this slot by you."),
    STRONG_MAIN_FACE("Clear solo face photo with strong technical quality for the main slot."),
    FALLBACK_MAIN("Best available solo or non-group photo for the opening slot."),
    EARLY_FULL_BODY("Adds a full-body shot early to balance the lineup."),
    ADDS_CATEGORY_VARIETY("Brings a new category and strong photo quality to the set."),
    HIGH_QUALITY_FILL("Strong photo quality and composition for this slot."),
}

data class LineupSlot(
    val slotIndex: Int,
    val photoId: String,
    val reason: SlotReason,
) {
    val explanation: String get() = reason.explanation

    override fun toString(): String = "LineupSlot(slotIndex=$slotIndex, photoId=$photoId, reason=$reason)"
}

enum class MissingCategory(val suggestion: String) {
    CLEAR_SOLO_MAIN("Add a clear, well-lit solo face photo for your main slot."),
    FULL_BODY("Add a full-body photo."),
    LIFESTYLE_VARIETY("Add a hobby, travel, or outdoor photo to show more variety."),
    EVERYDAY_OR_CANDID("Add an everyday or candid photo to round out the set."),
    SOCIAL("Consider adding one social photo."),
}

enum class UnusedReason(val explanation: String) {
    DUPLICATE("Skipped because another photo from the same duplicate group was chosen."),
    LOW_QUALITY("Skipped because the photo's technical quality score is too low."),
    GROUP_PHOTO_LIMIT("Skipped because the lineup already includes one group photo."),
    GROUP_PHOTO_NOT_FOR_MAIN("Skipped because group photos are not placed in the opening slot."),
    LINEUP_FULL("Not needed because higher-scoring or more varied photos filled the lineup."),
}

data class UnusedPhoto(
    val photoId: String,
    val reason: UnusedReason,
) {
    val explanation: String get() = reason.explanation

    override fun toString(): String = "UnusedPhoto(photoId=$photoId, reason=$reason)"
}

data class LineupConfig(
    val minQualityScore: Int = 35,
    val maxGroupPhotos: Int = 1,
    val favoriteBonus: Double = 5.0,
    val recentBonus: Double = 6.0,
    val newCategoryBonus: Double = 18.0,
    val repeatCategoryPenalty: Double = 12.0,
    val adjacentCategoryPenalty: Double = 10.0,
) {
    init {
        require(minQualityScore in 0..100) { "minQualityScore must be in 0..100." }
        require(maxGroupPhotos >= 0) { "maxGroupPhotos must be non-negative." }
    }
}

/**
 * Planned lineup output. [toString] reports counts only.
 */
data class LineupPlan(
    val slots: List<LineupSlot>,
    val missingCategories: List<MissingCategory>,
    val unused: List<UnusedPhoto>,
) {
    override fun toString(): String =
        "LineupPlan(slots=${slots.size}, missing=${missingCategories.size}, unused=${unused.size})"
}
