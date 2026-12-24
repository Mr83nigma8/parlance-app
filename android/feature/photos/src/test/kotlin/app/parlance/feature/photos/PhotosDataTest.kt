package app.parlance.feature.photos

import app.parlance.core.lineup.SlotReason
import app.parlance.core.photolib.Category
import app.parlance.core.photolib.CategoryType
import app.parlance.core.photolib.PhotoLibrary
import app.parlance.core.photolib.PhotoRef
import app.parlance.core.photolib.Source
import app.parlance.core.ratings.RatingCriterion
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What's kept about photos, and the lineup made from it. TEST DATA throughout. */
class PhotosDataTest {

    private val now = Instant.parse("2026-12-23T12:00:00Z")

    private fun library(vararg photos: Pair<String, CategoryType>): PhotoLibrary =
        photos.fold(PhotoLibrary.empty()) { library, (id, type) ->
            library.add(PhotoRef(id, Source.DEVICE, 1L), Category(type)).library
        }

    /** Hashes far apart, so these aren't near copies unless a test says so. */
    private fun check(score: Int, hash: Long) = PhotoCheck(score, listOf("a little dark"), hash, sharpness = score.toDouble())

    private fun rated(id: String, face: Double, category: CategoryType? = null, fits: Double? = null) = SavedRating(
        id,
        category?.name,
        listOfNotNull(
            RatingCriterion.CLEAR_FACE.name to face,
            fits?.let { RatingCriterion.FITS_CATEGORY.name to it },
        ).toMap(),
    )

    @Test
    fun everythingSurvivesSavingAndNothingAboutGonePhotosDoes() {
        val data = PhotosData(
            library = library("a" to CategoryType.TRAVEL, "b" to CategoryType.PETS),
            checks = mapOf("a" to check(80, 0L), "gone" to check(10, -1L)),
            ratings = listOf(rated("a", 7.0, CategoryType.TRAVEL, 9.0), rated("gone", 2.0)),
            pins = mapOf(2 to "b", 3 to "gone"),
            slots = PhotosData.MORE_SLOTS,
        )

        val read = PhotosData.fromJson(data.toJson())!!

        assertEquals(listOf("a", "b"), read.library.ids)
        assertEquals(mapOf("a" to check(80, 0L)), read.checks)
        assertEquals(listOf(rated("a", 7.0, CategoryType.TRAVEL, 9.0)), read.ratings)
        assertEquals(mapOf(2 to "b"), read.pins)
        assertEquals(9, read.slots)
        assertNull(PhotosData.fromJson("{}"))
        assertNull(PhotosData.fromJson("not json"))
    }

    @Test
    fun aCategoryScoreStopsCountingOnceThePhotoMoves() {
        val travel = Category(CategoryType.TRAVEL)
        val data = PhotosData(library("a" to CategoryType.TRAVEL), ratings = listOf(rated("a", 7.0, CategoryType.TRAVEL, 9.0)))
        assertTrue(RatingCriterion.FITS_CATEGORY in data.consensus().getValue("a").criteria)

        val moved = data.copy(library = data.library.move("a", travel, Category(CategoryType.PETS)).library)
        assertEquals(setOf(RatingCriterion.CLEAR_FACE), moved.consensus().getValue("a").criteria.keys)
    }

    @Test
    fun aGroupPhotoIsNeverSuggestedFirstAndMissingKindsAreNamed() {
        val data = PhotosData(
            library("group" to CategoryType.SOCIAL, "me" to CategoryType.PRIMARY),
            checks = mapOf("group" to check(95, 0L), "me" to check(60, -1L)),
        )
        val lineup = data.lineup(now)
        assertEquals(listOf("me", "group"), lineup.slots.map { it.photoId })
        assertEquals(listOf(LineupGap.MAIN_NOT_RATED, LineupGap.FULL_BODY, LineupGap.LIFESTYLE, LineupGap.EVERYDAY), lineup.gaps)

        val clear = data.copy(ratings = listOf(rated("me", 8.0))).lineup(now)
        assertFalse(LineupGap.MAIN_NOT_RATED in clear.gaps || LineupGap.NO_CLEAR_MAIN in clear.gaps)
        val hidden = data.copy(ratings = listOf(rated("me", 2.0))).lineup(now)
        assertTrue(LineupGap.NO_CLEAR_MAIN in hidden.gaps)
    }

    @Test
    fun hisMainPhotoAndPinsStayWhereHePutThem() {
        val library = library("a" to CategoryType.TRAVEL, "b" to CategoryType.PETS, "c" to CategoryType.PRIMARY)
        val data = PhotosData(
            library.setPrimary("b").library,
            checks = mapOf("a" to check(50, 0L), "b" to check(40, -1L), "c" to check(90, 0x5555555555555555L)),
            // The second pin is for a slot that a lineup of six doesn't have.
            pins = mapOf(1 to "a", 8 to "c"),
        )
        val lineup = data.lineup(now)
        assertEquals(listOf("b", "a", "c"), lineup.slots.map { it.photoId })
        assertEquals(listOf(SlotReason.PINNED_BY_OWNER, SlotReason.PINNED_BY_OWNER), lineup.slots.take(2).map { it.reason })
    }

    @Test
    fun onlyOneOfTwoNearCopiesIsSuggested() {
        val data = PhotosData(
            library("a" to CategoryType.TRAVEL, "b" to CategoryType.TRAVEL),
            checks = mapOf("a" to check(80, 1L), "b" to check(70, 3L)),
        )
        assertEquals(listOf("a"), data.lineup(now).slots.map { it.photoId })
        assertEquals(setOf("b"), nearCopies(data.checks.toList()).spares())
    }

    @Test
    fun aCategoryHeNamedIsNeverForGemini() {
        val named = Category(CategoryType.CUSTOM, "Aunt Petra's garden")
        val library = PhotoLibrary.empty().addCategory(named).library.add(PhotoRef("a", Source.DEVICE, 1L), named).library
        assertNull(library.ratedAs("a"))
        assertNull(CategoryType.CUSTOM.forGemini())
        assertFalse("Petra" in PhotosData(library).toString())
    }

    @Test
    fun anEmptyLibraryHasAnEmptyLineup() {
        assertTrue(PhotosData().lineup(now).slots.isEmpty())
    }
}
