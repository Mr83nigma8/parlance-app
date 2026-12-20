package app.parlance.core.lineup

import app.parlance.core.lineup.PhotoCategory.CUSTOM
import app.parlance.core.lineup.PhotoCategory.EVERYDAY
import app.parlance.core.lineup.PhotoCategory.FULL_BODY
import app.parlance.core.lineup.PhotoCategory.HOBBIES
import app.parlance.core.lineup.PhotoCategory.OUTDOORS
import app.parlance.core.lineup.PhotoCategory.PETS
import app.parlance.core.lineup.PhotoCategory.PRIMARY
import app.parlance.core.lineup.PhotoCategory.PROFESSIONAL_FORMAL
import app.parlance.core.lineup.PhotoCategory.SOCIAL
import app.parlance.core.lineup.PhotoCategory.SPORTS_FITNESS
import app.parlance.core.lineup.PhotoCategory.TRAVEL
import app.parlance.core.lineup.PhotoCategory.VIBE
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TEST DATA. Every photo ID, score and timestamp below is synthetic test data.
 */
class LineupPlannerTest {

    private val now: Instant = Instant.parse("2026-12-19T12:00:00Z")
    private val recent: Instant = Instant.parse("2026-11-15T12:00:00Z")
    private val old: Instant = Instant.parse("2022-05-01T12:00:00Z")

    private fun photo(
        id: String,
        categories: Set<PhotoCategory> = setOf(EVERYDAY),
        quality: Int? = 80,
        dup: String? = null,
        faces: Int? = 1,
        clearFace: Boolean? = true,
        takenAt: Instant? = recent,
        favorite: Boolean = false,
        aiRating: Double? = null,
    ) = LineupPhoto(
        id = id,
        categories = categories,
        qualityScore = quality,
        duplicateGroup = dup,
        faceCount = faces,
        faceClearlyVisible = clearFace,
        takenAt = takenAt,
        favorite = favorite,
        aiRating = aiRating,
    )

    // ---- 1. Validation & empty/tiny libraries ----

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroSlotCount() {
        LineupPlanner.plan(emptyList(), slotCount = 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicatePhotoIds() {
        LineupPlanner.plan(listOf(photo("p1"), photo("p1")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPinnedSlotOutOfRange() {
        LineupPlanner.plan(listOf(photo("p1")), slotCount = 3, pinnedSlots = mapOf(3 to "p1"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPinnedUnknownPhotoId() {
        LineupPlanner.plan(listOf(photo("p1")), slotCount = 3, pinnedSlots = mapOf(0 to "missing"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSamePhotoPinnedTwice() {
        LineupPlanner.plan(listOf(photo("p1")), slotCount = 3, pinnedSlots = mapOf(0 to "p1", 1 to "p1"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankPhotoId() {
        LineupPhoto(id = "   ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsQualityAbove100() {
        LineupPhoto(id = "p1", qualityScore = 105)
    }

    @Test fun emptyLibraryProducesEmptySlotsAndMissingSuggestions() {
        val plan = LineupPlanner.plan(emptyList(), slotCount = 6)
        assertTrue(plan.slots.isEmpty())
        assertTrue(plan.unused.isEmpty())
        assertTrue(MissingCategory.CLEAR_SOLO_MAIN in plan.missingCategories)
        assertTrue(MissingCategory.FULL_BODY in plan.missingCategories)
    }

    @Test fun tinyOnePhotoLibraryFillsMainSlotAndSuggestsMissingCategories() {
        val plan = LineupPlanner.plan(listOf(photo("solo-1", setOf(PRIMARY), quality = 90)), slotCount = 6)
        assertEquals(1, plan.slots.size)
        assertEquals("solo-1", plan.slots[0].photoId)
        assertEquals(0, plan.slots[0].slotIndex)
        assertEquals(SlotReason.STRONG_MAIN_FACE, plan.slots[0].reason)
        assertTrue(MissingCategory.FULL_BODY in plan.missingCategories)
    }

    // ---- 2. Main slot selection ----

    @Test fun firstSlotPicksClearSoloHighQualityFacePhoto() {
        val library = listOf(
            photo("group-1", setOf(SOCIAL), quality = 95, faces = 3, clearFace = true),
            photo("obscured-1", setOf(OUTDOORS), quality = 92, faces = 1, clearFace = false),
            photo("solo-good", setOf(PRIMARY), quality = 88, faces = 1, clearFace = true),
            photo("solo-mid", setOf(EVERYDAY), quality = 70, faces = 1, clearFace = true),
        )
        val plan = LineupPlanner.plan(library, slotCount = 4)
        assertEquals("solo-good", plan.slots.first().photoId)
        assertEquals(SlotReason.STRONG_MAIN_FACE, plan.slots.first().reason)
    }

    @Test fun groupPhotoIsNeverPlacedFirst() {
        val library = listOf(
            photo("group-high", setOf(SOCIAL), quality = 99, faces = 4, clearFace = true),
            photo("solo-ok", setOf(EVERYDAY), quality = 65, faces = 1, clearFace = true),
        )
        val plan = LineupPlanner.plan(library, slotCount = 2)
        assertEquals("solo-ok", plan.slots[0].photoId)
        assertEquals("group-high", plan.slots[1].photoId)
    }

    @Test fun libraryWithOnlyGroupPhotosLeavesFirstSlotUnfilledAndWarns() {
        val library = listOf(
            photo("g1", setOf(SOCIAL), quality = 90, faces = 3),
            photo("g2", setOf(TRAVEL), quality = 88, faces = 2),
        )
        val plan = LineupPlanner.plan(library, slotCount = 4)
        assertTrue("Slot 0 must not be a group photo", plan.slots.none { it.slotIndex == 0 })
        assertEquals(1, plan.slots.size) // at most one group photo total in later slot
        assertTrue(MissingCategory.CLEAR_SOLO_MAIN in plan.missingCategories)
    }

    @Test fun libraryWithOnlyGroupPhotosAndOneSlotReturnsNoSlotsAndExplainsUnused() {
        val library = listOf(photo("g1", setOf(SOCIAL), quality = 90, faces = 3))
        val plan = LineupPlanner.plan(library, slotCount = 1)
        assertTrue(plan.slots.isEmpty())
        assertEquals(UnusedReason.GROUP_PHOTO_NOT_FOR_MAIN, plan.unused.single().reason)
    }

    @Test fun noSoloPhotosFallsBackToNoFacePhotoWithMissingMainSuggestion() {
        val library = listOf(
            photo("scenic", setOf(TRAVEL), quality = 85, faces = 0, clearFace = false),
            photo("pet", setOf(PETS), quality = 82, faces = 0, clearFace = false),
        )
        val plan = LineupPlanner.plan(library, slotCount = 2)
        assertEquals("scenic", plan.slots[0].photoId)
        assertEquals(SlotReason.FALLBACK_MAIN, plan.slots[0].reason)
        assertTrue(MissingCategory.CLEAR_SOLO_MAIN in plan.missingCategories)
    }

    // ---- 3. Full-body early placement ----

    @Test fun fullBodyPhotoPlacedEarlyInSlot1Or2() {
        val library = listOf(
            photo("main", setOf(PRIMARY), quality = 92),
            photo("travel", setOf(TRAVEL), quality = 90),
            photo("hobby", setOf(HOBBIES), quality = 89),
            photo("full", setOf(FULL_BODY), quality = 78),
            photo("outdoors", setOf(OUTDOORS), quality = 87),
        )
        val plan = LineupPlanner.plan(library, slotCount = 5)
        val fullSlot = plan.slots.first { it.photoId == "full" }
        assertTrue("Full body should be in slot 1 or 2, was ${fullSlot.slotIndex}", fullSlot.slotIndex in 1..2)
        assertEquals(SlotReason.EARLY_FULL_BODY, fullSlot.reason)
        assertFalse(MissingCategory.FULL_BODY in plan.missingCategories)
    }

    @Test fun missingFullBodyTriggersMissingCategorySuggestion() {
        val library = listOf(
            photo("p1", setOf(PRIMARY), quality = 90),
            photo("p2", setOf(TRAVEL), quality = 85),
            photo("p3", setOf(HOBBIES), quality = 82),
        )
        val plan = LineupPlanner.plan(library, slotCount = 6)
        assertTrue(MissingCategory.FULL_BODY in plan.missingCategories)
        assertTrue(MissingCategory.FULL_BODY.suggestion.contains("full-body", ignoreCase = true))
    }

    @Test fun mainPhotoWithFullBodyCategorySatisfiesEarlyFullBodyRequirement() {
        val library = listOf(
            photo("main-full", setOf(PRIMARY, FULL_BODY), quality = 95),
            photo("travel", setOf(TRAVEL), quality = 90),
            photo("full-2", setOf(FULL_BODY), quality = 75),
        )
        val plan = LineupPlanner.plan(library, slotCount = 3)
        assertEquals("main-full", plan.slots[0].photoId)
        assertEquals("travel", plan.slots[1].photoId)
    }

    // ---- 4. Duplicate groups ----

    @Test fun atMostOnePhotoPerDuplicateGroupIsPicked() {
        val library = listOf(
            photo("burst-low", setOf(TRAVEL), quality = 72, dup = "g1"),
            photo("burst-high", setOf(TRAVEL), quality = 92, dup = "g1"),
            photo("burst-mid", setOf(TRAVEL), quality = 84, dup = "g1"),
            photo("other", setOf(HOBBIES), quality = 80),
        )
        val plan = LineupPlanner.plan(library, slotCount = 4)
        assertEquals(2, plan.slots.size)
        assertTrue(plan.slots.any { it.photoId == "burst-high" })
        val unusedById = plan.unused.associateBy { it.photoId }
        assertEquals(UnusedReason.DUPLICATE, unusedById.getValue("burst-low").reason)
        assertEquals(UnusedReason.DUPLICATE, unusedById.getValue("burst-mid").reason)
    }

    @Test fun allDuplicatesLibrarySelectsOnlySingleBestPhoto() {
        val library = (1..10).map { i ->
            photo("d$i", setOf(PRIMARY), quality = 50 + i * 4, dup = "same-burst")
        }
        val plan = LineupPlanner.plan(library, slotCount = 6)
        assertEquals(1, plan.slots.size)
        assertEquals("d10", plan.slots.single().photoId)
        assertEquals(9, plan.unused.size)
        assertTrue(plan.unused.all { it.reason == UnusedReason.DUPLICATE })
    }

    // ---- 5. Category spread & group-photo limit ----

    @Test fun atMostOneGroupPhotoSelectedAcrossEntireLineup() {
        val library = listOf(
            photo("main", setOf(PRIMARY), quality = 90, faces = 1),
            photo("full", setOf(FULL_BODY), quality = 85, faces = 1),
            photo("g1", setOf(SOCIAL), quality = 92, faces = 3),
            photo("g2", setOf(TRAVEL), quality = 91, faces = 4),
            photo("g3", setOf(OUTDOORS), quality = 89, faces = 2),
        )
        val plan = LineupPlanner.plan(library, slotCount = 5)
        val groupIds = setOf("g1", "g2", "g3")
        val pickedGroups = plan.slots.count { it.photoId in groupIds }
        assertEquals(1, pickedGroups)
        assertTrue(plan.unused.any { it.reason == UnusedReason.GROUP_PHOTO_LIMIT })
    }

    @Test fun spreadsOutDistinctCategoriesOverRepeatingSameCategory() {
        val library = listOf(
            photo("main", setOf(PRIMARY), quality = 90),
            photo("full", setOf(FULL_BODY), quality = 85),
            photo("t1", setOf(TRAVEL), quality = 86),
            photo("t2", setOf(TRAVEL), quality = 85),
            photo("t3", setOf(TRAVEL), quality = 84),
            photo("hobby", setOf(HOBBIES), quality = 80),
            photo("pet", setOf(PETS), quality = 79),
            photo("out", setOf(OUTDOORS), quality = 78),
        )
        val plan = LineupPlanner.plan(library, slotCount = 6)
        val pickedIds = plan.slots.map { it.photoId }.toSet()
        assertTrue("hobby" in pickedIds)
        assertTrue("pet" in pickedIds)
        assertTrue("out" in pickedIds)
        assertTrue("t1" in pickedIds)
    }

    @Test fun avoidsAdjacentSameCategoryWhenAlternativesExist() {
        val library = listOf(
            photo("main", setOf(PRIMARY), quality = 90),
            photo("full", setOf(FULL_BODY), quality = 85),
            photo("t1", setOf(TRAVEL), quality = 86),
            photo("t2", setOf(TRAVEL), quality = 84),
            photo("h1", setOf(HOBBIES), quality = 83),
            photo("o1", setOf(OUTDOORS), quality = 82),
        )
        val plan = LineupPlanner.plan(library, slotCount = 6)
        val byId = library.associateBy { it.id }
        val cats = plan.slots.map { byId.getValue(it.photoId).categories }
        assertFalse("Two TRAVEL shots should not sit back-to-back", cats[2] == setOf(TRAVEL) && cats[3] == setOf(TRAVEL))
    }

    // ---- 6. Recency, favorites & optional AI rating ----

    @Test fun favoritePhotoOutranksEqualNonFavoritePhoto() {
        val library = listOf(
            photo("a-plain", setOf(PRIMARY), quality = 85, favorite = false),
            photo("z-fav", setOf(PRIMARY), quality = 85, favorite = true),
        )
        val plan = LineupPlanner.plan(library, slotCount = 1, now = now)
        assertEquals("z-fav", plan.slots.single().photoId)
    }

    @Test fun recentPhotoOutranksEqualOldPhoto() {
        val library = listOf(
            photo("a-old", setOf(PRIMARY), quality = 85, takenAt = old),
            photo("z-recent", setOf(PRIMARY), quality = 85, takenAt = recent),
        )
        val plan = LineupPlanner.plan(library, slotCount = 1, now = now)
        assertEquals("z-recent", plan.slots.single().photoId)
    }

    @Test fun aiPhotoCraftRatingInfluencesRankingAlongsideQuality() {
        val library = listOf(
            photo("a-lower-ai", setOf(PRIMARY), quality = 84, aiRating = 60.0),
            photo("b-higher-ai", setOf(PRIMARY), quality = 82, aiRating = 96.0),
        )
        val plan = LineupPlanner.plan(library, slotCount = 1, now = now)
        assertEquals("b-higher-ai", plan.slots.single().photoId)
    }

    @Test fun worksWhenOptionalFieldsAreAllNull() {
        val minimal = listOf(
            LineupPhoto(id = "m1"),
            LineupPhoto(id = "m2"),
            LineupPhoto(id = "m3"),
        )
        val plan = LineupPlanner.plan(minimal, slotCount = 3)
        assertEquals(3, plan.slots.size)
    }

    // ---- 7. Pins ----

    @Test fun pinnedSlotKeepsOwnerPhotoExactlyWherePinned() {
        val library = listOf(
            photo("main", setOf(PRIMARY), quality = 95),
            photo("full", setOf(FULL_BODY), quality = 90),
            photo("pinned-vibe", setOf(VIBE), quality = 60),
            photo("travel", setOf(TRAVEL), quality = 88),
        )
        val plan = LineupPlanner.plan(library, slotCount = 4, pinnedSlots = mapOf(0 to "pinned-vibe"))
        assertEquals("pinned-vibe", plan.slots[0].photoId)
        assertEquals(SlotReason.PINNED_BY_OWNER, plan.slots[0].reason)
        assertEquals("full", plan.slots[1].photoId)
    }

    @Test fun pinnedPhotoInMiddleSlotStillBlocksDuplicatesFromItsGroup() {
        val library = listOf(
            photo("main", setOf(PRIMARY), quality = 92),
            photo("dup-pinned", setOf(TRAVEL), quality = 70, dup = "trip"),
            photo("dup-better", setOf(TRAVEL), quality = 95, dup = "trip"),
            photo("hobby", setOf(HOBBIES), quality = 82),
        )
        val plan = LineupPlanner.plan(library, slotCount = 3, pinnedSlots = mapOf(2 to "dup-pinned"))
        assertEquals("dup-pinned", plan.slots.first { it.slotIndex == 2 }.photoId)
        assertTrue(plan.slots.none { it.photoId == "dup-better" })
        assertEquals(UnusedReason.DUPLICATE, plan.unused.single { it.photoId == "dup-better" }.reason)
    }

    @Test fun pinnedGroupPhotoCountsTowardMaxGroupPhotoLimit() {
        val library = listOf(
            photo("main", setOf(PRIMARY), quality = 90),
            photo("pinned-group", setOf(SOCIAL), quality = 75, faces = 3),
            photo("other-group", setOf(TRAVEL), quality = 92, faces = 4),
            photo("solo-hobby", setOf(HOBBIES), quality = 80, faces = 1),
        )
        val plan = LineupPlanner.plan(library, slotCount = 3, pinnedSlots = mapOf(2 to "pinned-group"))
        assertTrue(plan.slots.none { it.photoId == "other-group" })
        assertEquals(UnusedReason.GROUP_PHOTO_LIMIT, plan.unused.single { it.photoId == "other-group" }.reason)
    }

    @Test fun pinningEverySlotReturnsExactPinnedOrder() {
        val library = listOf(photo("p1"), photo("p2"), photo("p3"))
        val plan = LineupPlanner.plan(library, slotCount = 3, pinnedSlots = mapOf(0 to "p3", 1 to "p1", 2 to "p2"))
        assertEquals(listOf("p3", "p1", "p2"), plan.slots.map { it.photoId })
        assertTrue(plan.slots.all { it.reason == SlotReason.PINNED_BY_OWNER })
    }

    // ---- 8. Low-quality filtering & unused explanations ----

    @Test fun lowQualityPhotosExcludedWithLowQualityReason() {
        val library = listOf(
            photo("good", setOf(PRIMARY), quality = 85),
            photo("blurry-dark", setOf(FULL_BODY), quality = 18),
        )
        val plan = LineupPlanner.plan(library, slotCount = 4)
        assertEquals(listOf("good"), plan.slots.map { it.photoId })
        assertEquals(UnusedReason.LOW_QUALITY, plan.unused.single().reason)
    }

    @Test fun extraGoodPhotosMarkedLineupFull() {
        val library = (1..8).map { i -> photo("p$i", setOf(EVERYDAY), quality = 70 + i) }
        val plan = LineupPlanner.plan(library, slotCount = 4)
        assertEquals(4, plan.slots.size)
        assertEquals(4, plan.unused.size)
        assertTrue(plan.unused.all { it.reason == UnusedReason.LINEUP_FULL })
    }

    // ---- 9. Large libraries, slot counts & determinism ----

    @Test fun handlesLargeLibraryWithNineSlotsCleanly() {
        val allCats = PhotoCategory.entries
        val library = (1..150).map { i ->
            photo(
                id = "photo-%03d".format(i),
                categories = setOf(allCats[i % allCats.size]),
                quality = 40 + (i * 7) % 60,
                dup = if (i % 5 == 0) "dup-${i / 5}" else null,
                faces = if (i % 9 == 0) 3 else 1,
                clearFace = i % 4 != 0,
                favorite = i % 17 == 0,
            )
        }
        val plan = LineupPlanner.plan(library, slotCount = 9, now = now)
        assertEquals(9, plan.slots.size)
        assertEquals(141, plan.unused.size)
        assertEquals((0..8).toList(), plan.slots.map { it.slotIndex })
        assertEquals(9, plan.slots.map { it.photoId }.distinct().size)

        val byId = library.associateBy { it.id }
        assertFalse(byId.getValue(plan.slots[0].photoId).isGroupPhoto)
        assertTrue(plan.slots.count { byId.getValue(it.photoId).isGroupPhoto } <= 1)
    }

    @Test fun deterministicRegardlessOfInputOrder() {
        val library = listOf(
            photo("p1", setOf(PRIMARY), quality = 88),
            photo("p2", setOf(FULL_BODY), quality = 85),
            photo("p3", setOf(TRAVEL), quality = 85),
            photo("p4", setOf(HOBBIES), quality = 85),
            photo("p5", setOf(OUTDOORS), quality = 85),
            photo("p6", setOf(SOCIAL), quality = 85, faces = 2),
            photo("p7", setOf(PETS), quality = 85),
        )
        val forward = LineupPlanner.plan(library, slotCount = 6, now = now)
        val reversed = LineupPlanner.plan(library.reversed(), slotCount = 6, now = now)
        val rotated = LineupPlanner.plan(library.drop(3) + library.take(3), slotCount = 6, now = now)
        assertEquals(forward, reversed)
        assertEquals(forward, rotated)
    }

    @Test fun supportsAllTwelveSpecCategories() {
        assertEquals(
            setOf(
                PRIMARY, EVERYDAY, FULL_BODY, HOBBIES, TRAVEL, SPORTS_FITNESS,
                PETS, OUTDOORS, PROFESSIONAL_FORMAL, SOCIAL, VIBE, CUSTOM,
            ),
            PhotoCategory.entries.toSet(),
        )
    }

    @Test fun balancedSixSlotSetProducesNoMissingCategorySuggestions() {
        val library = listOf(
            photo("p1", setOf(PRIMARY), quality = 92, faces = 1, clearFace = true),
            photo("p2", setOf(FULL_BODY), quality = 88, faces = 1),
            photo("p3", setOf(HOBBIES), quality = 86, faces = 1),
            photo("p4", setOf(EVERYDAY), quality = 85, faces = 1),
            photo("p5", setOf(SOCIAL), quality = 84, faces = 2),
            photo("p6", setOf(TRAVEL), quality = 83, faces = 1),
        )
        val plan = LineupPlanner.plan(library, slotCount = 6, now = now)
        assertEquals(6, plan.slots.size)
        assertTrue("Expected no missing suggestions, got ${plan.missingCategories}", plan.missingCategories.isEmpty())
    }

    // ---- 10. Respect & privacy ----

    @Test fun explanationsNeverJudgePersonLooks() {
        val banned = listOf("attractive", "handsome", "pretty", "ugly", "hot", "sexy", "looks", "worth", "match rate")
            .map { Regex("\\b$it\\b", RegexOption.IGNORE_CASE) }
        val allTexts = SlotReason.entries.map { it.explanation } +
            MissingCategory.entries.map { it.suggestion } +
            UnusedReason.entries.map { it.explanation }

        for (text in allTexts) {
            for (pattern in banned) {
                assertFalse("Text '$text' must not match ${pattern.pattern}", pattern.containsMatchIn(text))
            }
        }
    }

    @Test fun toStringRevealsIdsAndCountsOnly() {
        val p = photo("opaque-42", setOf(PRIMARY, TRAVEL), quality = 91, favorite = true)
        assertEquals("LineupPhoto(id=opaque-42)", p.toString())
        val plan = LineupPlanner.plan(listOf(p), slotCount = 3)
        assertTrue(plan.toString().startsWith("LineupPlan(slots=1"))
    }

    @Test fun customMinQualityConfigRespected() {
        val library = listOf(photo("p1", setOf(PRIMARY), quality = 50))
        val strict = LineupPlanner.plan(library, slotCount = 1, config = LineupConfig(minQualityScore = 60))
        val relaxed = LineupPlanner.plan(library, slotCount = 1, config = LineupConfig(minQualityScore = 40))
        assertTrue(strict.slots.isEmpty())
        assertEquals(1, relaxed.slots.size)
    }

    @Test fun customMaxGroupPhotosZeroExcludesAllGroupPhotos() {
        val library = listOf(
            photo("solo", setOf(PRIMARY), quality = 85, faces = 1),
            photo("group", setOf(SOCIAL), quality = 90, faces = 3),
        )
        val plan = LineupPlanner.plan(library, slotCount = 2, config = LineupConfig(maxGroupPhotos = 0))
        assertEquals(listOf("solo"), plan.slots.map { it.photoId })
        assertEquals(UnusedReason.GROUP_PHOTO_LIMIT, plan.unused.single().reason)
    }

    @Test fun everyInputPhotoAppearsInExactlySlotsOrUnused() {
        val library = listOf(
            photo("a", setOf(PRIMARY), quality = 90),
            photo("b", setOf(FULL_BODY), quality = 85),
            photo("c", setOf(TRAVEL), quality = 20),
            photo("d", setOf(TRAVEL), quality = 80, dup = "x"),
            photo("e", setOf(TRAVEL), quality = 75, dup = "x"),
        )
        val plan = LineupPlanner.plan(library, slotCount = 3)
        val slotIds = plan.slots.map { it.photoId }.toSet()
        val unusedIds = plan.unused.map { it.photoId }.toSet()
        assertTrue((slotIds intersect unusedIds).isEmpty())
        assertEquals(library.map { it.id }.toSet(), slotIds union unusedIds)
    }
}
