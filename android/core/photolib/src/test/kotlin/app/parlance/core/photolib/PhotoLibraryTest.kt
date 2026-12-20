package app.parlance.core.photolib

import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. Invented local handles, category labels and timestamps. */
class PhotoLibraryTest {
    private val daily = Category(CategoryType.EVERYDAY)
    private val trips = Category(CategoryType.TRAVEL)
    private val pets = Category(CategoryType.PETS)
    private val custom = Category(CategoryType.CUSTOM, "Test album")
    private val empty = PhotoLibrary.empty()
    private fun ref(id: String) = PhotoRef(id, Source.DEVICE, 123, 42)
    private fun library(size: Int) = (1..size).fold(empty) { lib, i ->
        lib.add(ref("test$i"), daily).library
    }
    private val one = library(1)
    private val pair = one.add(PhotoRef("edit", Source.CAMERA, 125), trips, "test1").library
    private fun PhotoLibrary.order(category: Category = daily) = photos(category).map { it.ref.id }

    @Test fun allBuiltInsExist() {
        assertEquals(CategoryType.entries.dropLast(1), empty.categories.map { it.type })
    }

    @Test fun defaultsToEight() {
        for (category in empty.categories) assertEquals(8, empty.limit(category))
    }

    @Test fun limitsAreIndependent() {
        val lib = empty.setLimit(daily, 5).library.setLimit(pets, 10).library
        assertEquals(5, lib.limit(daily))
        assertEquals(10, lib.limit(pets))
        assertEquals(8, lib.limit(trips))
    }

    @Test fun rejectsInvalidLimit() {
        for (bad in listOf(4, 11)) assertEquals(Refusal.INVALID_LIMIT, empty.setLimit(daily, bad).refusal)
    }

    @Test fun cannotShrinkBelowContents() {
        assertEquals(Refusal.FULL, library(6).setLimit(daily, 5).refusal)
    }

    @Test fun fullCategoryRefusesAdd() {
        val full = library(8)
        val edit = full.add(ref("more"), daily)
        assertEquals(Refusal.FULL, edit.refusal)
        assertSame(full, edit.library)
        assertNull(edit.change)
    }

    @Test fun raisingLimitMakesRoom() {
        val lib = library(8).setLimit(daily, 9).library.add(ref("more"), daily).library
        assertEquals(9, lib.photos(daily).size)
    }

    @Test fun customLimitsApply() {
        val lib = empty.addCategory(custom, 5).library
        val full = (1..5).fold(lib) { l, i -> l.add(ref("test$i"), custom).library }
        assertEquals(Refusal.FULL, full.add(ref("six"), custom).refusal)
    }

    @Test fun distinctCustomCategoriesCoexist() {
        val other = custom.copy(name = "Second")
        val lib = empty.addCategory(custom).library.addCategory(other).library
        assertTrue(lib.categories.containsAll(listOf(custom, other)))
        assertEquals(Refusal.DUPLICATE_CATEGORY, lib.addCategory(custom).refusal)
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankCategoryIsInvalid() { Category(CategoryType.CUSTOM, "  ") }

    @Test(expected = IllegalArgumentException::class)
    fun builtInsCannotBeRenamed() { Category(CategoryType.TRAVEL, "Other") }

    @Test(expected = IllegalArgumentException::class)
    fun blankIdIsInvalid() { ref("") }

    @Test fun missingCategoryIsRefused() {
        assertEquals(Refusal.UNKNOWN_CATEGORY, empty.add(ref("new"), custom).refusal)
    }

    @Test fun duplicateIdIsRefusedAcrossCategories() {
        assertEquals(Refusal.DUPLICATE_ID, one.add(ref("test1"), trips).refusal)
    }

    @Test fun multipleCategoriesShareOneReference() {
        val lib = one.file("test1", pets).library.favorite("test1", true).library
        assertEquals(lib.photos(daily), lib.photos(pets))
        assertTrue(lib.photos(pets).single().favorite)
        assertEquals(Refusal.ALREADY_IN_CATEGORY, lib.file("test1", pets).refusal)
    }

    @Test fun movePreservesOtherMemberships() {
        val lib = one.file("test1", pets).library.move("test1", daily, trips).library
        assertTrue(lib.order().isEmpty())
        assertEquals(listOf("test1"), lib.order(trips))
        assertEquals(lib.order(pets), lib.order(trips))
    }

    @Test fun fullTargetDoesNotLoseSource() {
        val full = library(8).add(ref("other"), trips).library
        val result = full.move("other", trips, daily)
        assertSame(full, result.library)
        assertEquals(Refusal.FULL, result.refusal)
        assertEquals(Refusal.FULL, full.file("other", daily).refusal)
    }

    @Test fun existingTargetDoesNotDuplicateOrReorder() {
        val lib = library(8).file("test1", trips).library
        val moved = lib.move("test1", trips, daily).library
        assertEquals(lib.order(), moved.order())
        assertTrue(moved.order(trips).isEmpty())
    }

    @Test fun moveChecksSource() {
        assertEquals(Refusal.NOT_IN_CATEGORY, one.move("test1", pets, daily).refusal)
        assertEquals(Refusal.UNKNOWN_PHOTO, one.move("absent", daily, pets).refusal)
    }

    @Test fun reorderCanMoveToEnd() {
        val changed = library(3).reorder(daily, "test1", 2)
        assertEquals(Change.REORDERED, changed.change)
        assertEquals(listOf("test2", "test3", "test1"), changed.library.order())
    }

    @Test fun reorderIsCategoryLocal() {
        val lib = library(2).file("test1", pets).library.file("test2", pets).library
        val moved = lib.reorder(pets, "test2", 0).library
        assertEquals(lib.order(), moved.order())
        assertEquals(lib.order().reversed(), moved.order(pets))
    }

    @Test fun reorderRejectsInvalidPositions() {
        for (bad in listOf(-1, 1)) assertEquals(Refusal.INVALID_POSITION, one.reorder(daily, "test1", bad).refusal)
    }

    @Test fun primaryStartsEmptyEvenInPrimaryCategory() {
        val lib = empty.add(ref("candidate"), Category(CategoryType.PRIMARY)).library
        assertNull(lib.primaryId)
    }

    @Test fun primaryIsReplacedAndCanBeCleared() {
        val lib = library(2).setPrimary("test1").library.setPrimary("test2").library
        assertEquals("test2", lib.primaryId)
        assertNull(lib.setPrimary(null).library.primaryId)
    }

    @Test fun unknownPrimaryIsRefused() {
        assertEquals(Refusal.UNKNOWN_PHOTO, one.setPrimary("missing").refusal)
    }

    @Test fun removingPrimaryClearsIt() {
        assertNull(one.setPrimary("test1").library.remove("test1").library.primaryId)
    }

    @Test fun removingAnotherKeepsPrimary() {
        assertEquals("test1", library(2).setPrimary("test1").library.remove("test2").library.primaryId)
    }

    @Test fun linksWorkBothWays() {
        assertEquals("test1", pair.photo("edit")!!.originalId)
        assertEquals("edit", pair.photo("test1")!!.enhancedId)
    }

    @Test fun unknownOriginalIsRefused() {
        assertEquals(Refusal.UNKNOWN_PHOTO, one.add(ref("edit"), trips, "missing").refusal)
    }

    @Test fun cannotReplaceOrChainVersions() {
        for (id in listOf("edit", "test1")) {
            assertEquals(Refusal.ALREADY_LINKED, pair.add(ref("more"), pets, id).refusal)
        }
    }

    @Test fun deletingEitherVersionRemovesBothEverywhere() {
        for (id in listOf("edit", "test1")) {
            val lib = pair.file("edit", pets).library.setPrimary("edit").library.remove(id).library
            assertNull(lib.primaryId)
            assertNull(lib.photo("edit"))
            assertNull(lib.photo("test1"))
            assertTrue(lib.categories.all { lib.photos(it).isEmpty() })
        }
    }

    @Test fun bothVersionsDefaultToPrivate() {
        assertFalse(pair.photo("test1")!!.submitted)
        assertFalse(pair.photo("edit")!!.submitted)
    }

    @Test fun submissionDoesNotSpreadToAnotherVersion() {
        val lib = one.markSubmitted("test1").library.add(ref("enhanced"), pets, "test1").library
        assertTrue(lib.photo("test1")!!.submitted)
        assertFalse(lib.photo("enhanced")!!.submitted)
    }

    @Test fun favoriteIsIndependentOfConsent() {
        val lib = pair.favorite("edit", true).library
        assertFalse(lib.photo("edit")!!.submitted)
        assertFalse(lib.photo("test1")!!.favorite)
        assertFalse(lib.favorite("edit", false).library.photo("edit")!!.favorite)
    }

    @Test fun comparisonKeepsOrder() {
        val ab = pair.compare("edit", "test1")!!
        assertEquals(pair.photo("edit"), ab.a)
        assertEquals(pair.photo("test1"), ab.b)
    }

    @Test fun comparisonRequiresTwoDistinctPresentPhotos() {
        assertNull(pair.compare("edit", "edit"))
        assertNull(pair.compare("test1", "none"))
        assertNull(pair.compare("none", "edit"))
    }

    @Test fun historyStopsAfterTenChanges() {
        var lib = one
        repeat(12) { lib = lib.favorite("test1", it % 2 == 0).library }
        assertEquals(10, lib.undoCount)
        repeat(10) { lib = lib.undo().library }
        assertNotNull(lib.photo("test1"))
        assertEquals(Refusal.NOTHING_TO_UNDO, lib.undo().refusal)
    }

    @Test fun noOpsPreserveHistory() {
        val result = one.favorite("test1", false)
        assertEquals(Refusal.UNCHANGED, result.refusal)
        assertSame(one, result.library)
        assertEquals(empty.toJson(), result.library.undo().library.toJson())
    }

    @Test fun undoRestoresVersionsOrderAndPrimary() {
        val before = pair.setPrimary("edit").library.markSubmitted("edit").library
        val after = before.remove("test1").library.undo()
        assertEquals(Change.UNDONE, after.change)
        assertEquals(before.toJson(), after.library.toJson())
    }

    @Test fun undoRestoresMembershipAndOrder() {
        val lib = library(3)
        val moved = lib.reorder(daily, "test3", 0).library.move("test1", daily, trips).library
        assertEquals(lib.toJson(), moved.undo().library.undo().library.toJson())
    }

    @Test fun exposedListsCannotMutateLibrary() {
        val lib = library(3)
        (lib.photos(daily) as MutableList).clear()
        (lib.categories as MutableList).clear()
        assertEquals(3, lib.photos(daily).size)
        assertEquals(11, lib.categories.size)
    }

    @Test fun roundTripPreservesOrderVersionsConsentAndMetadata() {
        val lib = pair.addCategory(custom, 7).library.add(PhotoRef("cloud", Source.GOOGLE_PHOTOS, 300), custom)
            .library.file("cloud", trips).library.reorder(trips, "cloud", 0).library.favorite("edit", true)
            .library.setPrimary("test1").library.markSubmitted("cloud").library
        val restored = PhotoLibrary.fromJson(lib.toJson())!!
        assertEquals(lib.toJson(), restored.toJson())
        assertEquals(lib.photos(trips), restored.photos(trips))
        assertEquals(42L, restored.photo("test1")!!.ref.takenAtMillis)
        assertNull(restored.photo("cloud")!!.ref.takenAtMillis)
        assertEquals(7, restored.limit(custom))
    }

    @Test fun removedIdsAndHistoryAreNotSaved() {
        val json = pair.remove("edit").library.toJson()
        assertFalse(json.contains("test1"))
        assertEquals(0, PhotoLibrary.fromJson(json)!!.undoCount)
    }

    @Test fun invalidJsonOrVersionFailsClosed() {
        assertNull(PhotoLibrary.fromJson("invalid"))
        assertNull(PhotoLibrary.fromJson(one.toJson().replace("\"version\":1", "\"version\":2")))
    }

    @Test fun invalidLinksAreRejected() {
        assertNull(PhotoLibrary.fromJson(pair.toJson().replace("\"originalId\":\"test1\"", "\"originalId\":\"none\"")))
    }

    @Test fun danglingMembershipIsRejected() {
        assertNull(PhotoLibrary.fromJson(one.toJson().replaceFirst("test1", "absent")))
    }

    @Test fun duplicateMembershipIsRejected() {
        assertNull(PhotoLibrary.fromJson(one.toJson().replace("[\"test1\"]", "[\"test1\",\"test1\"]")))
    }

    @Test fun sameOperationsProduceSameJson() {
        assertEquals(library(6).toJson(), library(6).toJson())
    }

    @Test fun descriptionsHideIdentifiersAndCategoryNames() {
        val items = listOf(pair, pair.photo("test1"), ref("test1"), custom, pair.compare("edit", "test1"))
        for (item in items) {
            assertFalse(item.toString().contains("test1"))
            assertFalse(item.toString().contains("Test album"))
        }
    }
}
