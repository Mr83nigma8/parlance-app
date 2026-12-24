package app.parlance.feature.makeover

import app.parlance.core.makeover.PhotoCategory
import app.parlance.core.makeover.PhotoGap

/**
 * Non-image summary of one slot in the owner's photo lineup (issue #190).
 * Holds only categories and quality scores — never image bytes, file paths, or URIs.
 */
data class ProfilePhotoSummary(
    val slotId: String,
    val categories: Set<PhotoCategory>,
    val craftScore: Int,
    val clearSoloFace: Boolean,
    val inDuplicateGroup: Boolean = false,
) {
    override fun toString(): String =
        "ProfilePhotoSummary(categories=${categories.size}, craftScore=$craftScore, clearSoloFace=$clearSoloFace)"
}

/**
 * Summary of the owner's photo lineup without any pictures (issue #190).
 *
 * @property slots ordered slots carrying only categories and craft/clarity scores.
 * @property missing categories or gaps identified by the lineup planner.
 */
data class ProfilePhotoLineup(
    val slots: List<ProfilePhotoSummary>,
    val missing: Set<PhotoGap> = emptySet(),
) {
    override fun toString(): String =
        "ProfilePhotoLineup(slots=${slots.size}, missing=${missing.size})"
}

/**
 * Public interface supplying the owner's photo lineup categories and scores without the pictures
 * (issue #190). The coordinator binds this to `:feature:photos`; until bound (or when it returns
 * null), X Makeover keeps its manual lineup summary form.
 */
interface ProfilePhotos {
    suspend fun currentLineup(): ProfilePhotoLineup?
}
