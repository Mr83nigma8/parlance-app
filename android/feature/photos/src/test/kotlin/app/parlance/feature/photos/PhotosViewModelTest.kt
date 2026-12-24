package app.parlance.feature.photos

import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.PhotoRatingOutcome
import app.parlance.core.photolib.Category
import app.parlance.core.photolib.CategoryType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the photos screen does, with real encrypted files. TEST DATA: every picture is generated. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotosViewModelTest {

    private val time = TestCoroutineScheduler()
    private lateinit var world: PhotosTestWorld

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher(time))
        world = PhotosTestWorld()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun opened(): PhotosViewModel = world.viewModel().also {
        it.open()
        assertEquals(PhotosAccess.OPEN, it.access)
    }

    /** What a restart would find. */
    private fun saved(): PhotosData = runBlocking { world.store().load()!! }

    private fun withPhotos(count: Int, category: Category = EVERYDAY): PhotosViewModel = opened().also { model ->
        model.add(category, List(count) { world.photo(it) })
        assertEquals(PhotosNotice.Added(count, 0, 0), model.notice)
    }

    // The library

    @Test
    fun addedPhotosAreCheckedAndSaved() {
        val photo = world.photo(1)
        world.decoder.taken[photo] = 1_700_000_000_000L
        val model = opened()
        model.add(TRAVEL, listOf(photo, photo))

        val id = model.idsIn(TRAVEL).single()
        assertEquals(1_700_000_000_000L, model.data.library.photo(id)!!.ref.takenAtMillis)
        assertNotNull(model.data.checks[id])
        assertEquals(listOf(id), saved().library.ids)
        assertNull(model.work)
        assertTrue("Adding sends nothing", world.sent.isEmpty())
    }

    @Test
    fun aFullCategoryTakesWhatFitsAndSaysSo() {
        val model = opened()
        model.add(TRAVEL, List(8) { world.photo(it) } + world.photo(8, "broken".toByteArray()))
        assertEquals(PhotosNotice.Added(8, leftOut = 1, unreadable = 0), model.notice)
        model.add(TRAVEL, listOf(world.photo(9)))
        assertEquals(PhotosNotice.CategoryFull, model.notice)

        model.onMakeRoom(TRAVEL)
        model.add(TRAVEL, listOf(world.photo(10), world.photo(11, "broken".toByteArray())))
        assertEquals(PhotosNotice.Added(1, leftOut = 0, unreadable = 1), model.notice)
        assertEquals(9, saved().library.photos(TRAVEL).size)
    }

    @Test
    fun favoritesOrderMainAndCategoriesAreKept() {
        val model = withPhotos(3)
        val (first, second, third) = model.idsIn(EVERYDAY)
        model.onSelect(third, EVERYDAY)
        model.onFavorite(third)
        model.onReorder(-1)
        model.onMainPhoto(third)
        model.onAlsoShowIn(TRAVEL)
        model.onAddCategory(" Kite days ")
        model.onAddCategory("kite DAYS")
        assertEquals(PhotosNotice.CategoryExists, model.notice)

        val library = saved().library
        assertEquals(listOf(first, third, second), library.photos(EVERYDAY).map { it.ref.id })
        assertEquals(listOf(third), library.photos(TRAVEL).map { it.ref.id })
        assertTrue(library.photo(third)!!.favorite)
        assertEquals(third, library.primaryId)
        assertEquals("Kite days", library.categories.last().name)

        model.onMainPhoto(third)
        assertNull(saved().library.primaryId)
    }

    @Test
    fun aMoveCanBeUndone() {
        val model = withPhotos(1)
        val id = model.idsIn(EVERYDAY).single()
        model.onSelect(id, EVERYDAY)
        model.onMove(TRAVEL)
        assertEquals(SelectedPhoto(id, TRAVEL), model.selected)
        assertEquals(listOf(id), saved().library.photos(TRAVEL).map { it.ref.id })

        model.onUndo()
        assertEquals(listOf(id), saved().library.photos(EVERYDAY).map { it.ref.id })
        assertNull(model.selected)
        assertNull(model.undo)
    }

    private fun removeOne(model: PhotosViewModel): String {
        val id = model.idsIn(EVERYDAY).first()
        model.onSelect(id, EVERYDAY)
        model.onRemove()
        assertEquals(UndoOffer.REMOVED, model.undo)
        assertNull(model.selected)
        return id
    }

    @Test
    fun aRemovedPhotoComesBackWithEverythingAboutIt() {
        val model = withPhotos(2)
        model.onTickUnrated()
        model.onRate()
        val before = model.idsIn(EVERYDAY)
        val id = removeOne(model)
        assertEquals(4, world.photoFiles().size)

        model.onUndo()
        time.advanceTimeBy(PhotosViewModel.UNDO_MILLIS * 2)

        assertEquals(before, model.idsIn(EVERYDAY))
        assertEquals(4, world.photoFiles().size)
        assertNotNull(model.data.checks[id])
        assertEquals(2, saved().ratings.size)
    }

    @Test
    fun itsFilesAreDeletedOnceUndoIsOver() {
        val model = withPhotos(3)
        val byTime = removeOne(model)
        time.advanceTimeBy(PhotosViewModel.UNDO_MILLIS + 1)
        assertNull(model.undo)
        assertFalse(world.photoFiles().any { byTime in it })
        assertNull(model.data.checks[byTime])

        val byNextChange = removeOne(model)
        assertTrue(world.photoFiles().any { byNextChange in it })
        model.onFavorite(model.idsIn(EVERYDAY).single())
        assertFalse(world.photoFiles().any { byNextChange in it })
        assertEquals(2, world.photoFiles().size)
    }

    @Test
    fun photosThatCantBeOpenedAreLeftAlone() {
        withPhotos(1)
        world.folder.resolve("index.bin").writeBytes(ByteArray(40))
        val model = world.viewModel()
        model.open()
        assertEquals(PhotosAccess.LOCKED, model.access)
        model.add(EVERYDAY, listOf(world.photo(5)))
        assertEquals(2, world.photoFiles().size)
    }

    // Checking

    @Test
    fun aBatchIsCheckedWithoutKeepingOrSendingAnything() {
        val model = opened()
        val sharp = world.photo(1)
        val copy = world.photo(1, generatedPhoto(1, quality = 80))
        val dark = world.photo(2, generatedPhoto(2, dark = true))
        model.onPickedToCheck(listOf(dark, sharp, copy, world.photo(3, "broken".toByteArray())))

        assertEquals(3, model.candidates.size)
        assertEquals("One of the two near copies", 1, model.candidates.count { it.nearCopy })
        assertTrue("Near copies come last", model.candidates.last().nearCopy)
        val darkOne = model.candidates.single { it.photo == dark }
        assertTrue("${darkOne.check.reasons}", "very dark" in darkOne.check.reasons)
        assertFalse(model.candidates.last().photo in model.chosen)
        assertEquals(PhotosNotice.Checked(leftOut = 0, unreadable = 1), model.notice)
        assertTrue(world.photoFiles().isEmpty() && world.sent.isEmpty())
    }

    @Test
    fun atMostAHundredAreChecked() {
        val small = generatedPhoto(1, width = 64, height = 48)
        val model = opened()
        model.onPickedToCheck(List(103) { world.photo(it, small) })
        assertEquals(100, model.candidates.size)
        assertEquals(PhotosNotice.Checked(leftOut = 3, unreadable = 0), model.notice)
    }

    @Test
    fun chosenOnesAreAddedAndLeaveTheList() {
        val model = opened()
        model.onPickedToCheck(List(3) { world.photo(it) })
        assertEquals(3, model.chosen.size)
        val left = model.candidates[1].photo
        model.onChoose(left)
        model.onAddChosen(MAIN)
        assertEquals(2, model.idsIn(MAIN).size)
        assertEquals(listOf(left), model.candidates.map { it.photo })
    }

    @Test
    fun checkingCanBeCancelled() {
        world = PhotosTestWorld(StandardTestDispatcher(time))
        val model = world.viewModel()
        model.open()
        time.advanceUntilIdle()
        model.onPickedToCheck(List(3) { world.photo(it) })
        assertEquals(Work(WorkKind.CHECKING, 0, 3), model.work)
        // One job at a time.
        model.onPickedToCheck(listOf(world.photo(9)))
        model.onCancel()
        time.advanceUntilIdle()
        assertNull(model.work)
        assertTrue(model.candidates.isEmpty())
    }

    // Scanning the whole phone

    @Test
    fun unreadableOversizedAndDeletedItemsDoNotKeepTheNextPhotoFromFinishing() {
        val photos = List(6) { world.phonePhoto(it) }
        world.onPhone = photos
        world.decoder.files[photos[0].photo] = "TEST DATA broken".toByteArray()
        world.decoder.files.remove(photos[1].photo)
        world.decoder.beforeScan = { uri ->
            when (uri) {
                photos[2].photo -> throw OutOfMemoryError("TEST DATA decoder refused size")
                photos[3].photo -> throw UnsatisfiedLinkError("TEST DATA codec unavailable")
                photos[4].photo -> throw SecurityException("TEST DATA access revoked")
                else -> Unit
            }
        }
        val model = opened()
        model.onScan()
        assertEquals(PhotosNotice.Scanned(6, suggested = 1, unreadable = 5, onlySome = false), model.notice)
        assertEquals(photos.last().photo, model.candidates.single().photo)
        assertEquals(setOf(photos.last().key), runBlocking { world.store().loadScan().keys })
        assertEquals(0, world.decoder.fileReads)
        assertTrue(world.sent.isEmpty())
        assertNull(model.work)
    }

    @Test
    fun deletionWhileBuildingTheShortlistDoesNotPoisonTheCache() {
        val first = world.phonePhoto(7)
        val second = world.phonePhoto(8)
        world.onPhone = listOf(first, second)
        var opens = 0
        world.decoder.beforeScan = { uri ->
            if (uri == first.photo && ++opens == 2) throw java.io.FileNotFoundException()
        }
        val model = opened()
        model.onScan()
        assertEquals(PhotosNotice.Scanned(2, suggested = 1, unreadable = 1, onlySome = false), model.notice)
        assertEquals(second.photo, model.candidates.single().photo)
        assertEquals(setOf(second.key), runBlocking { world.store().loadScan().keys })
    }

    @Test
    fun aScanSuggestsTheBestAndSendsAndCopiesNothing() {
        world.onPhone = listOf(
            world.phonePhoto(3),
            world.phonePhoto(2, generatedPhoto(2, dark = true)),
            world.phonePhoto(1),
            world.phonePhoto(4, generatedPhoto(1, quality = 80)),
            world.phonePhoto(5, "broken".toByteArray()),
        )
        val model = opened()
        model.onScan()

        assertEquals("One of the near copies, and not the dark one", 2, model.candidates.size)
        assertEquals(2, model.chosen.size)
        assertEquals(PhotosNotice.Scanned(5, suggested = 2, unreadable = 1, onlySome = false), model.notice)
        assertEquals("Not looked for in the dark one", 3, world.facesLookedFor)
        assertTrue(world.photoFiles().isEmpty() && world.sent.isEmpty())
        assertNull(model.work)
    }

    @Test
    fun theNextScanChecksOnlyNewPhotosAndLeavesOutWhatsInTheLibrary() {
        world.onPhone = List(3) { world.phonePhoto(it) }
        val model = opened()
        model.onScan()
        assertEquals(3, world.facesLookedFor)
        model.onAddChosen(EVERYDAY)

        world.onPhone = List(4) { world.phonePhoto(it) }
        val later = opened()
        later.onScan()
        assertEquals("Only the new one was scanned", 4, world.facesLookedFor)
        assertEquals(1, later.candidates.size)
    }

    @Test
    fun aCancelledScanGoesOnWhereItStopped() {
        world = PhotosTestWorld(StandardTestDispatcher(time))
        world.onPhone = List(12) { world.phonePhoto(it) }
        val model = world.viewModel()
        model.open()
        time.advanceUntilIdle()
        world.onFaceLookup = { if (world.facesLookedFor == 5) model.onCancel() }
        model.onScan()
        time.advanceUntilIdle()
        assertNull(model.work)
        assertTrue(model.candidates.isEmpty())
        assertTrue(world.facesLookedFor < 12)

        model.onScan()
        time.advanceUntilIdle()
        assertEquals(12, model.candidates.size)
        assertTrue("The first four weren't scanned again: ${world.facesLookedFor}", world.facesLookedFor < 17)
    }

    @Test
    fun withoutAccessNothingIsScanned() {
        world.phoneAccess = PhoneAccess.NONE
        world.onPhone = listOf(world.phonePhoto(1))
        val model = opened()
        model.onScan()
        assertEquals(PhotosNotice.NeedsAccess, model.notice)
        assertEquals(0, world.facesLookedFor)

        world.phoneAccess = PhoneAccess.SOME
        model.onScan()
        assertEquals(PhotosNotice.Scanned(1, suggested = 1, unreadable = 0, onlySome = true), model.notice)

        world.onPhone = null
        model.onScan()
        assertEquals(PhotosNotice.NotListed, model.notice)
    }

    // Ratings

    @Test
    fun onlyTickedPhotosAreSentTenAtATime() {
        val model = withPhotos(8)
        model.add(TRAVEL, List(5) { world.photo(20 + it) })
        val skipped = model.idsIn(EVERYDAY).first()
        model.onTickUnrated()
        assertEquals(13, model.toRate.size)
        model.onTickToRate(skipped)
        assertEquals(2, model.rateRequests)
        assertTrue("Ticking sends nothing", world.sent.isEmpty())

        model.onRate()

        assertEquals(listOf(10, 2), world.sent.map { it.size })
        assertEquals(setOf<String?>("everyday life", "travel"), world.sent.flatten().toSet())
        assertEquals(PhotosNotice.Rated(12, 0), model.notice)
        assertTrue(model.toRate.isEmpty())
        val ratings = saved().consensus()
        assertEquals(12, ratings.size)
        assertFalse(skipped in ratings)
    }

    @Test
    fun aProblemKeepsWhatWasRatedAndTheRestTicked() {
        val model = withPhotos(8)
        model.add(TRAVEL, List(4) { world.photo(20 + it) })
        world.answer = { request ->
            if (world.sent.size == 1) {
                PhotoRatingOutcome.Rated(request.photos.indices.map { rating(it) })
            } else {
                PhotoRatingOutcome.Failed(GeminiProblem.NoConnection)
            }
        }
        model.onTickUnrated()
        model.onRate()
        assertEquals(PhotosNotice.Gemini(GeminiProblem.NoConnection), model.notice)
        assertEquals(10, saved().ratings.size)
        assertEquals(2, model.toRate.size)
        assertEquals(1, model.rateRequests)
    }

    @Test
    fun aSkippedPhotoStaysTicked() {
        val model = withPhotos(2)
        world.answer = { PhotoRatingOutcome.Rated(listOf(rating(1))) }
        model.onTickUnrated()
        model.onRate()
        assertEquals(PhotosNotice.Rated(1, 1), model.notice)
        assertEquals(setOf(model.idsIn(EVERYDAY)[0]), model.toRate)
    }

    @Test
    fun ratingCanBeCancelledAndNothingIsRecorded() {
        val model = withPhotos(1)
        world.answer = { CompletableDeferred<PhotoRatingOutcome>().await() }
        model.onTickUnrated()
        model.onRate()
        assertEquals(WorkKind.RATING, model.work?.kind)
        model.onCancel()
        assertNull(model.work)
        assertTrue(model.data.ratings.isEmpty())
        assertEquals(1, model.toRate.size)
    }

    // The lineup

    @Test
    fun pinsAndTheMainPhotoShapeTheLineupAndAreKept() {
        val model = withPhotos(3)
        val (first, second, third) = model.idsIn(EVERYDAY)
        model.onPin(2, first)
        model.onPin(0, second)
        assertEquals(listOf(second, third, first), model.lineup().slots.map { it.photoId })
        assertEquals(second, saved().library.primaryId)

        // The main photo pinned elsewhere is no longer the main photo.
        model.onPin(1, second)
        assertNull(model.data.library.primaryId)
        assertEquals(mapOf(2 to first, 1 to second), model.data.pins)
        model.onUnpin(2)
        model.onSlots(PhotosData.MORE_SLOTS)
        assertEquals(mapOf(1 to second), saved().pins)
        assertEquals(9, saved().slots)
    }

    @Test
    fun anotherScreenSeesTheLineupWithoutPictures() {
        assertNull(runBlocking { LineupReader(world.store()).current() })
        val model = withPhotos(3)
        val main = model.idsIn(EVERYDAY)[1]
        model.onPin(0, main)

        val lineup = runBlocking { LineupReader(world.store()).current() }!!
        assertEquals(model.lineup().slots.map { it.photoId }, lineup.photos.map { it.id })
        assertEquals("Only the main photo is known to be him alone", listOf(main), lineup.photos.filter { it.clearAndAlone }.map { it.id })
        assertEquals(setOf("EVERYDAY"), lineup.photos.first().categories)
        assertTrue(lineup.needsFullBody)
        assertEquals("Reading deletes nothing", 6, world.photoFiles().size)
    }

    @Test
    fun theLineupGoesToTheGalleryOnlyOnTapAndInOrder() {
        val model = withPhotos(2)
        model.lineup()
        assertTrue(world.gallery.isEmpty())
        model.onSaveLineup()
        assertEquals(PhotosNotice.SavedToGallery(2, 2), model.notice)
        assertTrue(world.gallery[0].first.endsWith("_1.jpg") && world.gallery[1].first.endsWith("_2.jpg"))
        assertEquals("A real JPEG, not the encrypted file", 0xFF.toByte(), world.gallery[0].second[0])
    }

    @Test
    fun backStepsOutOneAtATime() {
        val model = withPhotos(1)
        model.onSelect(model.idsIn(EVERYDAY).single(), EVERYDAY)
        assertTrue(model.onBack())
        assertNull(model.selected)
        model.onTab(PhotosTab.LINEUP)
        model.onChooseForSlot(1)
        assertTrue(model.onBack())
        assertEquals(PhotosTab.LINEUP, model.tab)
        assertTrue(model.onBack())
        assertEquals(PhotosTab.LIBRARY, model.tab)
        assertFalse(model.onBack())
    }

    @Test
    fun aNewCategoryNeedsAName() {
        val model = opened()
        model.onAddCategory("   ")
        assertFalse(model.data.library.categories.any { it.type == CategoryType.CUSTOM })
    }
}
