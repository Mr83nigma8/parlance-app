package app.parlance.feature.photos

import app.parlance.core.gateway.PhotoRating
import app.parlance.core.lineup.LineupConfig
import app.parlance.core.lineup.LineupPhoto
import app.parlance.core.lineup.LineupPlanner
import app.parlance.core.lineup.LineupSlot
import app.parlance.core.lineup.MissingCategory
import app.parlance.core.lineup.PhotoCategory
import app.parlance.core.photolib.Category
import app.parlance.core.photolib.CategoryType
import app.parlance.core.photolib.Edit
import app.parlance.core.photolib.PhotoLibrary
import app.parlance.core.photolib.PhotoRef
import app.parlance.core.photolib.Source
import app.parlance.core.photoquality.DuplicateGrouper
import app.parlance.core.photoquality.PhotoFingerprint
import app.parlance.core.ratings.PhotoConsensus
import app.parlance.core.ratings.PhotoRatingRun
import app.parlance.core.ratings.RatingCriterion
import app.parlance.core.ratings.RatingsEngine
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the phone measured about a photo: how it's made, never who is in it. */
@Serializable
internal data class PhotoCheck(val score: Int, val reasons: List<String>, val hash: Long, val sharpness: Double)

/** One rating from Gemini. [category] is the kind of photo it was rated as, by [CategoryType] name. */
@Serializable
internal data class SavedRating(val photoId: String, val category: String?, val scores: Map<String, Double>)

/**
 * Everything Parlance keeps about his photos besides the pictures. It's stored encrypted as a whole.
 * [toString] shows only counts.
 *
 * @property pins photos he pinned, by slot from 1. Slot 0 is the library's main photo.
 */
internal data class PhotosData(
    val library: PhotoLibrary = PhotoLibrary.empty(),
    val checks: Map<String, PhotoCheck> = emptyMap(),
    val ratings: List<SavedRating> = emptyList(),
    val pins: Map<Int, String> = emptyMap(),
    val slots: Int = FEWER_SLOTS,
) {
    override fun toString(): String = "PhotosData(${library.ids.size} photos, ${ratings.size} ratings)"

    /** Without anything about photos that are gone. */
    fun trimmed(): PhotosData {
        val ids = library.ids.toSet()
        return copy(
            checks = checks.filterKeys { it in ids },
            ratings = ratings.filter { it.photoId in ids },
            pins = pins.filterValues { it in ids },
        )
    }

    fun toJson(): String = Json.encodeToString(
        StoredPhotos.serializer(),
        StoredPhotos(VERSION, library.toJson(), checks, ratings, pins, slots),
    )

    companion object {
        const val FEWER_SLOTS = 6
        const val MORE_SLOTS = 9
        private const val VERSION = 1

        /** Null if this version can't read it. The text never reaches an exception. */
        fun fromJson(json: String): PhotosData? {
            val stored = try {
                Json.decodeFromString(StoredPhotos.serializer(), json)
            } catch (unreadable: IllegalArgumentException) {
                return null
            }
            val library = PhotoLibrary.fromJson(stored.library) ?: return null
            if (stored.version != VERSION || stored.slots !in setOf(FEWER_SLOTS, MORE_SLOTS)) return null
            return PhotosData(library, stored.checks, stored.ratings, stored.pins, stored.slots).trimmed()
        }
    }
}

@Serializable
private class StoredPhotos(
    val version: Int,
    val library: String,
    val checks: Map<String, PhotoCheck>,
    val ratings: List<SavedRating>,
    val pins: Map<Int, String>,
    val slots: Int,
)

/** Every photo once, in the order the categories show them. */
internal val PhotoLibrary.ids: List<String>
    get() = categories.flatMap { photos(it) }.map { it.ref.id }.distinct()

internal fun PhotoLibrary.categoriesOf(id: String): List<Category> =
    categories.filter { category -> photos(category).any { it.ref.id == id } }

internal fun PhotoLibrary.roomIn(category: Category): Int = (limit(category) ?: 0) - photos(category).size

/** Where a picture from the photo editor or the camera goes: beside the photo it's an edit of, or under Everyday. Null when there's no room. */
internal fun PhotoLibrary.placeFor(editOf: String?): Category? {
    val beside = editOf?.let { categoriesOf(it) }.orEmpty()
    return (beside + categories.filter { it.type == CategoryType.EVERYDAY }).firstOrNull { roomIn(it) > 0 }
}

/**
 * It's a photo of its own, not linked to the one it's an edit of: the library removes linked photos
 * together, and removing an edit must never take the original with it.
 */
internal fun PhotoLibrary.addFinished(new: NewPhoto, category: Category, editOf: String?): Edit =
    add(PhotoRef(new.id, if (editOf == null) Source.CAMERA else Source.DEVICE, System.currentTimeMillis(), new.takenAtMillis), category)

/** With [new] filed, or null when there's no room. */
internal fun PhotosData.filing(new: NewPhoto, editOf: String?): PhotosData? {
    val edit = library.addFinished(new, library.placeFor(editOf) ?: return null, editOf)
    return if (edit.refusal != null) null else copy(library = edit.library, checks = checks + (new.id to new.check))
}

/** The first built-in category a photo is in: what it's rated as. A category he named himself is never sent. */
internal fun PhotoLibrary.ratedAs(id: String): CategoryType? =
    categoriesOf(id).map { it.type }.firstOrNull { it != CategoryType.CUSTOM }

/** Parlance's own words for Gemini. */
internal fun CategoryType.forGemini(): String? = when (this) {
    CategoryType.PRIMARY -> "main profile photo"
    CategoryType.EVERYDAY -> "everyday life"
    CategoryType.FULL_BODY -> "full-length photo"
    CategoryType.HOBBIES -> "hobbies"
    CategoryType.TRAVEL -> "travel"
    CategoryType.SPORTS_FITNESS -> "sports and fitness"
    CategoryType.PETS -> "pets"
    CategoryType.OUTDOORS -> "outdoors"
    CategoryType.PROFESSIONAL_FORMAL -> "professional or formal"
    CategoryType.SOCIAL -> "social, with other people"
    CategoryType.VIBE -> "mood or atmosphere"
    CategoryType.CUSTOM -> null
}

/** Nearly identical photos: [ids] are all of them, [best] the sharpest. */
internal class NearCopies<T>(val ids: List<T>, val best: T)

internal fun <T> nearCopies(checks: List<Pair<T, PhotoCheck>>): List<NearCopies<T>> =
    DuplicateGrouper.group(
        checks.mapIndexed { index, (_, check) -> PhotoFingerprint(index, check.hash, check.sharpness, check.score) },
    ).map { group -> NearCopies(group.memberIndices.map { checks[it].first }, checks[group.sharpestIndex].first) }

/** The photos that nearly repeat a sharper one. */
internal fun <T> List<NearCopies<T>>.spares(): Set<T> = flatMap { group -> group.ids.filter { it != group.best } }.toSet()

internal fun PhotoRating.toSaved(photoId: String, ratedAs: CategoryType?): SavedRating {
    val scores = mutableMapOf(
        RatingCriterion.CLEAR_FACE to clearFace,
        RatingCriterion.LIGHTING to lighting,
        RatingCriterion.COMPOSITION to composition,
        RatingCriterion.AUTHENTICITY to authenticity,
    )
    fitsCategory?.let { scores[RatingCriterion.FITS_CATEGORY] = it }
    return SavedRating(photoId, ratedAs?.name, scores.entries.associate { (criterion, score) -> criterion.name to score.toDouble() })
}

/** What Gemini's ratings of each photo come to. A category score stops counting once the photo has left that category. */
internal fun PhotosData.consensus(): Map<String, PhotoConsensus> {
    val runs = ratings.mapNotNull { rating ->
        val now = library.categoriesOf(rating.photoId).map { it.type.name }
        val scores = RatingCriterion.entries.mapNotNull { criterion ->
            val score = rating.scores[criterion.name]?.takeIf { it in 1.0..10.0 }
            if (score == null || (criterion == RatingCriterion.FITS_CATEGORY && rating.category !in now)) null else criterion to score
        }.toMap()
        if (scores.isEmpty()) null else PhotoRatingRun(rating.photoId, scores, rating.category)
    }
    return RatingsEngine.analyze(runs).consensusByPhoto.filterValues { it.runCount > 0 }
}

/** What would make a lineup better. */
internal enum class LineupGap { NO_CLEAR_MAIN, MAIN_NOT_RATED, FULL_BODY, LIFESTYLE, EVERYDAY, SOCIAL }

internal class Lineup(val slots: List<LineupSlot>, val gaps: List<LineupGap>)

/**
 * The suggested lineup. Parlance never looks for faces itself: Gemini's clear-face score says whether
 * a face is easy to see, and his own filing says who is in a photo. One under Social counts as a
 * group photo; one under Main, or picked as the main photo, counts as him alone.
 */
internal fun PhotosData.lineup(now: Instant): Lineup {
    val ids = library.ids
    val ratings = consensus()
    val copies = nearCopies(ids.mapNotNull { id -> checks[id]?.let { id to it } })
    val faces = ids.associateWith { id ->
        ratings[id]?.criteria?.get(RatingCriterion.CLEAR_FACE)?.let { it.median >= RatingsEngine.FEEDBACK_IMPROVE_THRESHOLD }
    }
    val categories = ids.associateWith { id -> library.categoriesOf(id).map { PhotoCategory.valueOf(it.type.name) }.toSet() }
    val photos = ids.map { id ->
        val photo = checkNotNull(library.photo(id))
        val filed = categories.getValue(id)
        LineupPhoto(
            id = id,
            categories = filed,
            qualityScore = checks[id]?.score,
            duplicateGroup = copies.indexOfFirst { id in it.ids }.takeIf { it >= 0 }?.let { "copies-$it" },
            faceCount = when {
                PhotoCategory.SOCIAL in filed -> 2
                PhotoCategory.PRIMARY in filed || id == library.primaryId -> 1
                else -> null
            },
            faceClearlyVisible = faces[id],
            takenAt = photo.ref.takenAtMillis?.let(Instant::ofEpochMilli),
            favorite = photo.favorite,
            aiRating = ratings[id]?.overallScore?.let { it * 10 },
        )
    }
    val main = library.primaryId
    val pinned = pins.filter { (slot, id) -> slot in 1 until slots && id in categories && id != main }
    val plan = LineupPlanner.plan(photos, slots, if (main != null) pinned + (0 to main) else pinned, now)

    val first = plan.slots.firstOrNull { it.slotIndex == 0 }?.photoId
    val gaps = plan.missingCategories.mapNotNull { missing ->
        when (missing) {
            MissingCategory.CLEAR_SOLO_MAIN -> when {
                first == null || PhotoCategory.SOCIAL in categories.getValue(first) || faces[first] == false -> LineupGap.NO_CLEAR_MAIN
                faces[first] == null -> LineupGap.MAIN_NOT_RATED
                else -> null
            }
            MissingCategory.FULL_BODY -> LineupGap.FULL_BODY
            MissingCategory.LIFESTYLE_VARIETY -> LineupGap.LIFESTYLE
            MissingCategory.EVERYDAY_OR_CANDID -> LineupGap.EVERYDAY
            MissingCategory.SOCIAL -> LineupGap.SOCIAL
        }
    }
    return Lineup(plan.slots, gaps)
}

/** Below this a photo is too poor technically for a lineup, so it isn't suggested in a shortlist either. */
internal val LOWEST_USABLE_SCORE: Int = LineupConfig().minQualityScore
