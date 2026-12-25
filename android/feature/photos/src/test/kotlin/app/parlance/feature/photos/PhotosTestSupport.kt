package app.parlance.feature.photos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import app.parlance.core.gateway.CapRecord
import app.parlance.core.gateway.CapStorage
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.PhotoRater
import app.parlance.core.gateway.PhotoRating
import app.parlance.core.gateway.PhotoRatingOutcome
import app.parlance.core.gateway.PhotoRatingRequest
import app.parlance.core.photolib.Category
import app.parlance.core.photolib.CategoryType
import app.parlance.core.security.AesGcmKeyWrapper
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import javax.crypto.KeyGenerator
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.robolectric.RuntimeEnvironment

internal val EVERYDAY = Category(CategoryType.EVERYDAY)
internal val TRAVEL = Category(CategoryType.TRAVEL)
internal val MAIN = Category(CategoryType.PRIMARY)

/** TEST DATA: a generated picture of colored blocks, never a real photo. The same [seed] gives the same blocks. */
internal fun generatedPhoto(seed: Int, width: Int = 640, height: Int = 480, dark: Boolean = false, quality: Int = 92): ByteArray {
    val random = Random(seed)
    val brightest = if (dark) 25 else 256
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint()
    val block = width / 16
    for (y in 0 until height step block) for (x in 0 until width step block) {
        paint.color = Color.rgb(random.nextInt(brightest), random.nextInt(brightest), random.nextInt(brightest))
        canvas.drawRect(x.toFloat(), y.toFloat(), (x + block).toFloat(), (y + block).toFloat(), paint)
    }
    return bitmap.toJpeg(quality)
}

/** TEST FAKE of the photo picker's files; the pictures are decoded for real, by BitmapFactory. */
internal class TestDecoder : PhotoDecoder {
    val files = HashMap<Uri, ByteArray>()
    val taken = HashMap<Uri, Long>()
    val sizesDecoded = mutableListOf<Int>()

    var fileReads = 0
    var beforeScan: (Uri) -> Unit = {}

    override fun read(photo: Uri): ByteArray? {
        fileReads++
        return files[photo]
    }

    override fun decodeForScan(photo: Uri): Bitmap? {
        beforeScan(photo)
        // TEST DATA files are already in memory. Run the same header and size checks.
        val source = ImageDecoder.createSource(ByteBuffer.wrap(files[photo] ?: return null))
        return PhonePhotoDecoder(RuntimeEnvironment.getApplication()).decodeScanSource(source)
    }

    override fun takenAt(photo: Uri): Long? = taken[photo]

    override fun decode(file: ByteArray, maxSide: Int): Bitmap? {
        sizesDecoded += maxSide
        return BitmapFactory.decodeByteArray(file, 0, file.size)?.scaledTo(maxSide)
    }
}

/**
 * TEST FAKES around the photos screen's real logic and real encrypted files, with an in-memory key in
 * the Android Keystore's place. With the default [io], everything a test starts finishes at once.
 */
internal class PhotosTestWorld(private val io: CoroutineDispatcher = Dispatchers.Unconfined) {
    val folder = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "photos-test-${UUID.randomUUID()}")
    val decoder = TestDecoder()
    private val keystoreStandIn = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private var record: CapRecord? = null
    val cap = DailyRequestCap(
        object : CapStorage {
            override fun read(): CapRecord? = record

            override fun write(record: CapRecord) {
                this@PhotosTestWorld.record = record
            }
        },
    )

    /** What Gemini was asked to rate: the category given with each photo, by request. */
    val sent = mutableListOf<List<String?>>()
    var answer: suspend (PhotoRatingRequest) -> PhotoRatingOutcome = { request ->
        PhotoRatingOutcome.Rated(request.photos.indices.map { rating(it) })
    }
    /** What the stand-in face finder says about every photo. */
    var faces: Int? = 0
    var facesLookedFor = 0
    var onFaceLookup: () -> Unit = {}

    /** TEST FAKE of the phone's own photos. */
    var phoneAccess = PhoneAccess.ALL
    var onPhone: List<PhonePhoto>? = emptyList()
    val gallery = mutableListOf<Pair<String, ByteArray>>()

    fun store() = PhotoStore(
        folder = { folder },
        keyWrapper = AesGcmKeyWrapper(PHOTO_KEY_PURPOSE, { keystoreStandIn }, { keystoreStandIn }),
        decoder = decoder,
        faceFinder = object : FaceFinder {
            override fun faces(photo: Bitmap): Int? {
                facesLookedFor++
                onFaceLookup()
                return faces
            }
        },
        io = io,
    )

    fun viewModel(photoStore: PhotoStore = store()) = PhotosViewModel(
        store = photoStore,
        rater = object : PhotoRater {
            override suspend fun ratePhotos(request: PhotoRatingRequest): PhotoRatingOutcome {
                sent += request.photos.map { it.category }
                return answer(request)
            }
        },
        cap = cap,
        gallery = object : PhotoGallery {
            override suspend fun save(jpeg: ByteArray, name: String): Boolean {
                gallery += name to jpeg
                return true
            }
        },
        phone = object : PhonePhotos {
            override fun access(): PhoneAccess = phoneAccess

            override suspend fun list(): List<PhonePhoto>? = onPhone
        },
    )

    /** A generated photo on the phone, taken at [seed]. */
    fun phonePhoto(seed: Int, file: ByteArray = generatedPhoto(seed)) = PhonePhoto(photo(seed, file), "$seed:1", seed.toLong())

    /** A generated photo in the picker. */
    fun photo(seed: Int, file: ByteArray = generatedPhoto(seed)): Uri =
        Uri.parse("content://test.photos/$seed-${decoder.files.size}").also { decoder.files[it] = file }

    fun photoFiles(): List<String> = folder.list().orEmpty().filter { it.endsWith(".photo") || it.endsWith(".thumbnail") }.sorted()
}

internal fun rating(photo: Int, clearFace: Int = 8, fits: Int? = null) = PhotoRating(photo, clearFace, 7, 7, 7, fits)

internal fun PhotosViewModel.add(category: Category, photos: List<Uri>) {
    onAddTo(category)
    onPickedToAdd(photos)
}

internal fun PhotosViewModel.idsIn(category: Category): List<String> = data.library.photos(category).map { it.ref.id }
