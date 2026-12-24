package app.parlance.feature.photos

import android.app.Application
import android.net.Uri
import app.parlance.core.gateway.PhotoRatingLimits
import app.parlance.core.photolib.PhotoRef
import app.parlance.core.photolib.Source
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The encrypted photo files and Android's photo decoder, on Android 17 with Robolectric. Pictures are generated. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoStoreTest {

    private val world = PhotosTestWorld()

    private suspend fun PhotoStore.addAndSave(photo: Uri): String {
        val new = add(photo)!!
        assertTrue(save(PhotosData(PhotosData().library.add(PhotoRef(new.id, Source.DEVICE, 1L), TRAVEL).library, mapOf(new.id to new.check))))
        return new.id
    }

    @Test
    fun aPhotoIsStoredEncryptedAndOpensAgainAfterARestart() = runBlocking {
        val id = world.store().addAndSave(world.photo(1))

        assertEquals(listOf("$id.photo", "$id.thumbnail"), world.photoFiles())
        for (file in world.folder.listFiles()!!) {
            val text = String(file.readBytes(), Charsets.ISO_8859_1)
            assertFalse("${file.name} is readable", "JFIF" in text || "TRAVEL" in text || id in text)
        }
        val again = world.store()
        assertEquals(listOf(id), again.load()!!.library.ids)
        assertEquals(PhotoStore.THUMBNAIL_SIDE, again.thumbnail(id)!!.width)
        assertEquals(640, again.picture(id)!!.width)
    }

    @Test
    fun aBigPhotoIsMadeSmallerWhenItsDecoded() = runBlocking {
        val id = world.store().addAndSave(world.photo(2, generatedPhoto(2, width = 4000, height = 3000)))
        assertEquals("Never decoded larger than it's kept", PhotoStore.STORED_SIDE, world.decoder.sizesDecoded.max())
        assertTrue(world.store().jpegForGemini(id)!!.size <= PhotoRatingLimits.MAX_PHOTO_BYTES)
    }

    @Test
    fun filesNoPhotoUsesAreDeletedAtTheNextStart() = runBlocking {
        val store = world.store()
        val id = store.addAndSave(world.photo(3))
        // Added, but the app stopped before it was recorded.
        store.add(world.photo(4))
        assertEquals(4, world.photoFiles().size)

        assertNotNull(world.store().load())

        assertEquals(listOf("$id.photo", "$id.thumbnail"), world.photoFiles())
    }

    @Test
    fun aLostKeyLocksThePhotosAndDeletesNothing() = runBlocking {
        world.store().addAndSave(world.photo(5))
        assertTrue(File(world.folder, "key.bin").delete())

        val store = world.store()

        assertNull(store.load())
        assertFalse(store.save(PhotosData()))
        assertEquals(2, world.photoFiles().size)
    }

    @Test
    fun onePhotosFileCantStandInForAnothers() = runBlocking {
        val store = world.store()
        val first = store.add(world.photo(6))!!.id
        val second = store.add(world.photo(7))!!.id
        File(world.folder, "$first.photo").copyTo(File(world.folder, "$second.photo"), overwrite = true)
        assertNull(store.jpeg(second))
        assertNotNull(store.jpeg(first))
    }

    @Test
    fun deletingRemovesBothFiles() = runBlocking {
        val store = world.store()
        val id = store.add(world.photo(8))!!.id
        store.deleteSoon(setOf(id))
        assertTrue(world.photoFiles().isEmpty())
        assertNull(store.thumbnail(id))
    }

    @Test
    fun whatIsntAPhotoIsRefused() = runBlocking {
        val store = world.store()
        assertNull(store.add(world.photo(9, "not a photo".toByteArray())))
        assertNull(store.check(Uri.parse("content://test.photos/missing")))
        assertTrue(world.photoFiles().isEmpty())
    }

    @Test
    fun theAppsOwnStoreStartsEmptyWithoutTouchingTheKeystore() = runBlocking {
        assertTrue(phonePhotoStore(RuntimeEnvironment.getApplication()).load()!!.library.ids.isEmpty())
    }

    // Android's decoder

    private val phone = PhonePhotoDecoder(RuntimeEnvironment.getApplication())

    /** The generated photo with an EXIF block saying the camera was turned a quarter. */
    private fun sideways(jpeg: ByteArray): ByteArray {
        val tiff = byteArrayOf(
            0x4D, 0x4D, 0, 0x2A, 0, 0, 0, 8, // big-endian, first directory at 8
            0, 1, // one entry
            0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, // orientation 6
            0, 0, 0, 0, // no more directories
        )
        val body = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff
        val length = body.size + 2
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + body
        return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
    }

    @Test
    fun photosAreTurnedUprightAndMadeToFit() {
        val upright = phone.decode(generatedPhoto(10), 320)!!
        assertEquals(320 to 240, upright.width to upright.height)
        val turned = phone.decode(sideways(generatedPhoto(10)), 320)!!
        assertEquals(240 to 320, turned.width to turned.height)
        assertEquals("Small photos aren't made bigger", 640, phone.decode(generatedPhoto(10), 5_000)!!.width)
    }

    @Test
    fun directScanOpensAnAddressAtReducedSizeAndRespectsOrientation() {
        val file = File.createTempFile("test-photo-", ".jpg", world.folder.apply { mkdirs() })
        try {
            val uri = Uri.fromFile(file)
            file.writeBytes(sideways(generatedPhoto(12, width = 1600, height = 1200)))
            val rotated = phone.decodeForScan(uri)
            assertEquals(384 to 512, rotated.width to rotated.height)
            rotated.recycle()
            file.writeBytes(generatedPhoto(13, width = 480, height = 400))
            val small = phone.decodeForScan(uri)
            assertEquals(240 to 200, small.width to small.height)
            small.recycle()
        } finally {
            file.delete()
        }
    }

    @Test
    fun scoringAndPreviewUseTheSamePixelsWithoutReadingTheWholeFile() = runBlocking {
        val store = world.store()
        val uri = world.photo(15)
        val scan = checkNotNull(store.scan(uri))
        val preview = checkNotNull(store.scanPreview(uri))
        assertEquals(scan.hash, preview.check.hash)
        assertEquals(scan.score, preview.check.score)
        assertFalse(preview.thumbnail.isRecycled)
        assertEquals(0, world.decoder.fileReads)
    }

    @Test
    fun aPickedPhotoIsReadFromItsAddress() {
        val photo = Uri.parse("content://test.photos/picked")
        val file = generatedPhoto(11)
        val application: Application = RuntimeEnvironment.getApplication()
        shadowOf(application.contentResolver).registerInputStream(photo, file.inputStream())
        assertArrayEquals(file, phone.read(photo))
        assertNull("The picker didn't say when", phone.takenAt(photo))
        assertNull(file.inputStream().readUpTo(file.size - 1))
    }
}
