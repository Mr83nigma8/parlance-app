package app.parlance.feature.photos

import app.parlance.core.lineup.PhotoCategory
import app.parlance.core.ratings.RatingCriterion
import app.parlance.core.ratings.RatingsEngine
import java.time.Instant
import javax.inject.Inject

/** One photo of the lineup without the picture. [categories] are X Discover's category names. */
class LineupPhotoSummary(val id: String, val categories: Set<String>, val score: Int, val clearAndAlone: Boolean) {
    override fun toString(): String = "LineupPhotoSummary(score=$score)"
}

/** The lineup as Photos suggests it, and what it's missing. */
class LineupSummary(
    val photos: List<LineupPhotoSummary>,
    val needsFullBody: Boolean,
    val needsLifestyle: Boolean,
    val needsEveryday: Boolean,
    val needsSocial: Boolean,
) {
    override fun toString(): String = "LineupSummary(${photos.size} photos)"
}

/** Reads the current lineup for Profile makeover (issue #190). No picture is opened. */
class LineupReader @Inject constructor(private val store: PhotoStore) {
    /** Null when there's no lineup, or the photo list can't be opened. */
    suspend fun current(): LineupSummary? = store.peek()?.summary(Instant.now())
}

internal fun PhotosData.summary(now: Instant): LineupSummary? {
    val lineup = lineup(now)
    val ratings = consensus()
    val photos = lineup.slots.sortedBy { it.slotIndex }.mapNotNull { slot ->
        val check = checks[slot.photoId] ?: return@mapNotNull null
        val filed = library.categoriesOf(slot.photoId).map { it.type.name }.toSet()
        val face = ratings[slot.photoId]?.criteria?.get(RatingCriterion.CLEAR_FACE)
            ?.let { it.median >= RatingsEngine.FEEDBACK_IMPROVE_THRESHOLD }
        // Without a rating, his own filing says it: Main is him alone.
        val filedAlone = PhotoCategory.PRIMARY.name in filed || slot.photoId == library.primaryId
        LineupPhotoSummary(
            id = slot.photoId,
            categories = filed,
            score = check.score.coerceIn(0, 100),
            clearAndAlone = PhotoCategory.SOCIAL.name !in filed && (face ?: filedAlone),
        )
    }
    if (photos.isEmpty()) return null
    return LineupSummary(
        photos = photos,
        needsFullBody = LineupGap.FULL_BODY in lineup.gaps,
        needsLifestyle = LineupGap.LIFESTYLE in lineup.gaps,
        needsEveryday = LineupGap.EVERYDAY in lineup.gaps,
        needsSocial = LineupGap.SOCIAL in lineup.gaps,
    )
}
