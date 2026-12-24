package app.parlance.feature.photos

import android.graphics.Bitmap
import android.net.Uri
import app.parlance.core.gateway.PhotoRater
import app.parlance.core.gateway.PhotoRatingOutcome
import app.parlance.core.gateway.PhotoRatingRequest
import app.parlance.core.security.AesGcmKeyWrapper
import java.io.File
import java.util.UUID
import javax.crypto.KeyGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** TEST DATA only. Regression tests for Photo scan access loss, mid-scan deletion, and Cancel -> Scan again. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoScanBugHuntTest {

    private lateinit var folder: File
    private lateinit var world: PhotosTestWorld
    private lateinit var store: PhotoStore
    private lateinit var vm: PhotosViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        world = PhotosTestWorld(io = Dispatchers.Unconfined)
        folder = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "photos-hunt-${UUID.randomUUID()}")
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        store = PhotoStore(
            folder = { folder },
            keyWrapper = AesGcmKeyWrapper(PHOTO_KEY_PURPOSE, { key }, { key }),
            decoder = world.decoder,
            faceFinder = object : FaceFinder {
                override fun faces(photo: Bitmap): Int? = 1
            },
            io = Dispatchers.Unconfined,
            // Single worker makes exact photo-by-photo revocation and cancellation deterministic.
            scanBudget = { ScanBudget(cores = 2) },
        )
        vm = PhotosViewModel(
            store = store,
            rater = object : PhotoRater {
                override suspend fun ratePhotos(request: PhotoRatingRequest): PhotoRatingOutcome =
                    PhotoRatingOutcome.Rated(emptyList())
            },
            cap = world.cap,
            gallery = object : PhotoGallery {
                override suspend fun save(jpeg: ByteArray, name: String): Boolean = true
            },
            phone = object : PhonePhotos {
                override fun access(): PhoneAccess = world.phoneAccess
                override suspend fun list(): List<PhonePhoto>? = world.onPhone
            },
        )
        vm.open()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
        world.folder.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun accessRevokedHalfwayStopsPromptlyPreservesCacheAndShowsNeedsAccess() = runBlocking {
        val photos = (1..6).map { world.phonePhoto(it) }
        world.onPhone = photos
        val attempted = mutableListOf<Uri>()
        world.decoder.beforeScan = { uri ->
            attempted += uri
            if (attempted.size == 3) {
                // Revoke access halfway: remaining files become unreadable.
                world.phoneAccess = PhoneAccess.NONE
                photos.drop(2).forEach { world.decoder.files.remove(it.photo) }
            }
        }

        vm.onScan()

        assertEquals(PhotosNotice.NeedsAccess, vm.notice)
        assertEquals("Scan must stop as soon as access is lost instead of hammering all remaining photos", 3, attempted.size)
        val cached = store.loadScan()
        assertEquals("Already-scanned progress must be saved and preserved", 2, cached.size)
        assertTrue(photos[0].key in cached)
        assertTrue(photos[1].key in cached)
    }

    @Test
    fun accessRevokedDuringPreviewDoesNotWipeCachedScan() = runBlocking {
        val photos = (1..3).map { world.phonePhoto(it) }
        world.onPhone = photos
        var scanCalls = 0
        world.decoder.beforeScan = { uri ->
            scanCalls++
            // First 3 calls are scan(), 4th call is scanPreview() on the first ranked photo.
            if (scanCalls == 4) {
                world.phoneAccess = PhoneAccess.NONE
                world.decoder.files.remove(uri)
            }
        }

        vm.onScan()

        assertEquals(PhotosNotice.NeedsAccess, vm.notice)
        val cached = store.loadScan()
        assertEquals("Valid cached scan entries must not be deleted when permission is revoked", 3, cached.size)
    }

    @Test
    fun photosDeletedDuringScanAreSkippedWithoutCrashing() = runBlocking {
        val photos = (1..4).map { world.phonePhoto(it) }
        world.onPhone = photos
        var seen = 0
        world.decoder.beforeScan = { uri ->
            seen++
            // Photo #2 disappears before scan reaches it.
            if (seen == 1) world.decoder.files.remove(photos[1].photo)
            // Photo #1 disappears after scan finishes, right before preview opens it.
            if (seen == 4 && uri == photos[0].photo) world.decoder.files.remove(photos[0].photo)
        }

        vm.onScan()

        val notice = vm.notice as PhotosNotice.Scanned
        assertEquals(4, notice.photos)
        assertTrue("Deleted photos must not prevent remaining valid photos from being suggested", notice.suggested >= 2)
        assertFalse(vm.candidates.any { it.photo == photos[1].photo })
        assertTrue(store.loadScan().containsKey(photos[2].key))
    }

    @Test
    fun cancelThenScanAgainReusesSavedProgressWithoutRescanning() = runBlocking {
        val photos = (1..5).map { world.phonePhoto(it) }
        world.onPhone = photos
        val firstPass = mutableListOf<Uri>()
        world.decoder.beforeScan = { uri ->
            firstPass += uri
            if (firstPass.size == 3) {
                vm.onCancel()
            }
        }

        vm.onScan()

        val cachedAfterCancel = store.loadScan()
        assertTrue("Cancelled scan must keep progress already measured", cachedAfterCancel.size >= 2)

        // Second scan must reuse cached photos and scan only the remaining ones.
        val secondPass = mutableListOf<Uri>()
        world.decoder.beforeScan = { uri -> secondPass += uri }
        vm.onScan()

        val notice = vm.notice as PhotosNotice.Scanned
        assertEquals(5, notice.photos)
        assertEquals(5, store.loadScan().size)
        // Only the remaining uncached photos (plus preview opens) should be decoded on pass 2.
        assertTrue(
            "Cached photos from before cancel must not be rescanned before ranking",
            secondPass.count { it == photos[0].photo } <= 1,
        )
    }
}
