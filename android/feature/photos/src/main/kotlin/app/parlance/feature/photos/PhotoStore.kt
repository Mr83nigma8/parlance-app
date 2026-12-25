package app.parlance.feature.photos

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import app.parlance.core.gateway.PhotoRatingLimits
import app.parlance.core.photoquality.ArgbImage
import app.parlance.core.photoquality.PhotoQualityAnalyzer
import app.parlance.core.photoquality.PhotoQualityResult
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.security.AndroidKeystoreKey
import app.parlance.core.security.KeyWrapper
import app.parlance.core.security.WrappingKeyUnavailableException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The folder for his photos, in the app's no-backup folder: Android backup and device transfer never copy it. */
internal const val PHOTOS_FOLDER = "parlance-photos"

/** The purpose bound to the wrapped photo key. It must never change: saved photos would no longer open. */
internal const val PHOTO_KEY_PURPOSE = "parlance.photos.key.v1"

/** The Android Keystore key that wraps it; every other secret has its own. */
internal const val PHOTO_KEY_ALIAS = "parlance.photos.key-wrapper"

/** A picked photo as the phone measured it, with a small picture to show. */
internal class CheckedPhoto(val check: PhotoCheck, val thumbnail: Bitmap)

/** A photo that was just added. */
internal class NewPhoto(val id: String, val takenAtMillis: Long?, val check: PhotoCheck)

/**
 * The store the app uses.
 *
 * Awaiting physical-device verification: the Keystore only runs on the phone, so tests use an
 * in-memory stand-in for its key.
 */
internal fun phonePhotoStore(context: Context): PhotoStore {
    val appContext = context.applicationContext
    val keystoreKey = AndroidKeystoreKey(appContext, PHOTO_KEY_ALIAS)
    return PhotoStore(
        folder = { File(appContext.noBackupFilesDir, PHOTOS_FOLDER) },
        keyWrapper = AesGcmKeyWrapper(PHOTO_KEY_PURPOSE, keystoreKey::existingOrNew, keystoreKey::existing),
        decoder = PhonePhotoDecoder(appContext),
        faceFinder = PhoneFaceFinder(),
        scanBudget = { ScanBudget(appContext) },
    )
}

/**
 * Keeps encrypted copies of the photos he adds. Each photo is two files, the photo itself (at most
 * [STORED_SIDE] on its long side, without the original's location) and a thumbnail, and one more file
 * holds [PhotosData]. All are AES-256-GCM under a random photo key, which is itself kept only wrapped
 * by a Keystore key, because the Keystore is slow with files this big. A file's name is bound to its
 * content, so files can't be swapped. One photo is decoded at a time, or
 * a few small ones in a scan. Nothing is logged, and problems come back as null or false.
 */
class PhotoStore internal constructor(
    folder: () -> File,
    private val keyWrapper: KeyWrapper,
    private val decoder: PhotoDecoder,
    private val faceFinder: FaceFinder,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    internal val scanBudget: () -> ScanBudget = { ScanBudget() },
) {
    private val folder: File by lazy(folder)
    private val index: File get() = File(folder, INDEX_FILE)
    private val keyFile: File get() = File(folder, KEY_FILE)

    /** Deleting outlives the screen: it must finish even when he leaves right after removing a photo. */
    private val deleting = CoroutineScope(SupervisorJob() + io)
    private val saving = Mutex()

    /** Held while a picture is added from outside, because opening the library deletes files that no photo uses yet. */
    private val library = Mutex()

    /** Set while Photos is open. It keeps the library in memory, so additions go through it or it would save over them. */
    private var screen: ((NewPhoto, String?) -> Boolean)? = null
    private val analyzer = PhotoQualityAnalyzer()
    private var photoKey: SecretKey? = null

    private val thumbnails = object : LruCache<String, Bitmap>(THUMBNAIL_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    /** What's saved, or null if it can't be opened; then nothing may be saved over it. Also deletes files no photo uses. */
    internal suspend fun load(): PhotosData? = attempt {
        if (!index.exists()) return@attempt PhotosData().also { sweep(emptySet()) }
        PhotosData.fromJson(String(unseal(INDEX_FILE), Charsets.UTF_8))?.also { sweep(it.library.ids.toSet()) }
    }

    /** Like [load], for the Photos screen, which from then on files what the photo editor and the camera add, with [onAdded]. */
    internal suspend fun open(onAdded: (NewPhoto, String?) -> Boolean): PhotosData? = library.withLock {
        load()?.also { screen = onAdded }
    }

    /** Photos closed. */
    internal fun close(onAdded: (NewPhoto, String?) -> Boolean) {
        if (screen === onAdded) screen = null
    }

    /** What's saved, for another screen. It deletes nothing, so it can't remove a photo that's just being added. */
    internal suspend fun peek(): PhotosData? = attempt {
        if (index.exists()) PhotosData.fromJson(String(unseal(INDEX_FILE), Charsets.UTF_8)) else null
    }

    /** Saves in the order it's called, and finishes even if the screen closes meanwhile. */
    internal suspend fun save(data: PhotosData): Boolean = withContext(NonCancellable) { saving.withLock { write(data) } }

    private suspend fun write(data: PhotosData): Boolean = attempt {
        seal(INDEX_FILE, data.toJson().toByteArray(Charsets.UTF_8))
        true
    } ?: false

    /** What's saved, or null if it can't be opened. Unlike [load] it deletes nothing. */
    private suspend fun saved(): PhotosData? = attempt {
        if (index.exists()) PhotosData.fromJson(String(unseal(INDEX_FILE), Charsets.UTF_8)) else PhotosData()
    }

    /** Copies a picked photo into the library's folder. The caller then records it in [PhotosData]. */
    internal suspend fun add(photo: Uri): NewPhoto? = attempt {
        decoder.read(photo)?.let { keep(it, decoder.takenAt(photo)) }
    }

    private fun keep(file: ByteArray, takenAtMillis: Long?): NewPhoto? {
        val stored = decoder.decode(file, STORED_SIDE)?.toJpeg(STORED_QUALITY) ?: return null
        val checked = checkOf(file) ?: return null
        val id = UUID.randomUUID().toString()
        seal(photoFile(id), stored)
        seal(thumbnailFile(id), checked.thumbnail.toJpeg(THUMBNAIL_QUALITY))
        return NewPhoto(id, takenAtMillis, checked.check)
    }

    /**
     * Files a picture from the photo editor or the camera, whether or not Photos is open. It finishes even
     * if he leaves meanwhile. False if there's no room or the library can't be opened, and then nothing is kept.
     */
    internal suspend fun shelve(jpeg: ByteArray, editOf: String?): Boolean = withContext(NonCancellable) {
        library.withLock {
            val before = saved() ?: return@withLock false
            // An edit is as old as the photo it came from.
            val takenAt = if (editOf == null) System.currentTimeMillis() else before.library.photo(editOf)?.ref?.takenAtMillis
            val new = attempt { keep(jpeg, takenAt) } ?: return@withLock false
            val filed = withContext(Dispatchers.Main.immediate) { screen?.invoke(new, editOf) }
                ?: saving.withLock { saved()?.filing(new, editOf)?.let { write(it) } ?: false }
            if (!filed) deleteSoon(setOf(new.id))
            filed
        }
    }

    /** Checks a picked photo without keeping it. */
    internal suspend fun check(photo: Uri): CheckedPhoto? = attempt { decoder.read(photo)?.let(::checkOf) }

    /** Measures one of the phone's photos for a scan. Faces are looked for only when it's good enough to suggest. */
    internal suspend fun scan(photo: Uri): ScannedPhoto? = attempt {
        val picture = decoder.decodeForScan(photo) ?: return@attempt null
        try {
            val result = measure(picture)
            val faces = if (result.score >= LOWEST_USABLE_SCORE) faceFinder.faces(picture) else null
            ScannedPhoto(result.score, result.dHash, faces)
        } finally {
            picture.recycle()
        }
    }

    /** Shortlisted photos can disappear after ranking. Reopen only the same bounded scan size. */
    internal suspend fun scanPreview(photo: Uri): CheckedPhoto? = attempt {
        val picture = decoder.decodeForScan(photo) ?: return@attempt null
        var retained = false
        try {
            val result = measure(picture)
            val check = PhotoCheck(result.score, result.reasons, result.dHash, result.metrics.sharpness)
            val thumb = picture.scaledTo(THUMBNAIL_SIDE)
            retained = thumb === picture
            CheckedPhoto(check, thumb)
        } finally {
            if (!retained) picture.recycle()
        }
    }

    /** Sorting and duplicate filtering for a large library must not block the main thread. */
    internal suspend fun rankScan(
        photos: List<PhonePhoto>,
        scanned: Map<String, ScannedPhoto>,
        library: List<Long>,
        most: Int,
    ): List<PhonePhoto> = withContext(io) { bestOfScan(photos, scanned, library, most) }

    /** What earlier scans found. Empty if there's nothing, or it can't be opened: then photos are scanned again. */
    internal suspend fun loadScan(): Map<String, ScannedPhoto> = attempt {
        if (File(folder, SCAN_FILE).exists()) scanFromJson(String(unseal(SCAN_FILE), Charsets.UTF_8)) else null
    } ?: emptyMap()

    /** Finishes even when the scan was cancelled or the screen closed. */
    internal suspend fun saveScan(scanned: Map<String, ScannedPhoto>) {
        withContext(NonCancellable) {
            saving.withLock { attempt { seal(SCAN_FILE, scanned.toScanJson().toByteArray(Charsets.UTF_8)) } }
        }
    }

    private fun measure(photo: Bitmap): PhotoQualityResult {
        val pixels = IntArray(photo.width * photo.height)
        photo.getPixels(pixels, 0, photo.width, 0, 0, photo.width, photo.height)
        return analyzer.analyze(ArgbImage(photo.width, photo.height, pixels))
    }

    private fun checkOf(file: ByteArray): CheckedPhoto? {
        val photo = decoder.decode(file, CHECK_SIDE) ?: return null
        val result = measure(photo)
        return CheckedPhoto(PhotoCheck(result.score, result.reasons, result.dHash, result.metrics.sharpness), photo.scaledTo(THUMBNAIL_SIDE))
    }

    internal suspend fun thumbnail(id: String): Bitmap? = thumbnails.get(id) ?: attempt {
        decoder.decode(unseal(thumbnailFile(id)), THUMBNAIL_SIDE)?.also { thumbnails.put(id, it) }
    }

    internal suspend fun picture(id: String): Bitmap? = attempt { decoder.decode(unseal(photoFile(id)), SHOWN_SIDE) }

    /** The saved copy, for the gallery. */
    internal suspend fun jpeg(id: String): ByteArray? = attempt { unseal(photoFile(id)) }

    /** A smaller copy that always fits [PhotoRatingLimits.MAX_PHOTO_BYTES], so the number of requests is known beforehand. */
    internal suspend fun jpegForGemini(id: String): ByteArray? = attempt {
        val photo = decoder.decode(unseal(photoFile(id)), GEMINI_SIDE) ?: return@attempt null
        GEMINI_QUALITIES.asSequence().map { photo.toJpeg(it) }.firstOrNull { it.size <= PhotoRatingLimits.MAX_PHOTO_BYTES }
            ?: photo.scaledTo(GEMINI_SIDE / 2).toJpeg(GEMINI_QUALITIES.last())
    }

    /** Deletes these photos' files, even if the screen closes meanwhile. */
    internal fun deleteSoon(ids: Set<String>) {
        if (ids.isEmpty()) return
        deleting.launch {
            for (id in ids) {
                thumbnails.remove(id)
                File(folder, photoFile(id)).delete()
                File(folder, thumbnailFile(id)).delete()
            }
        }
    }

    /** Deletes photo files that no saved photo uses, such as after the app was stopped halfway. */
    private fun sweep(ids: Set<String>) {
        folder.listFiles().orEmpty()
            .filter { file -> KEPT_FILES.none { file.name.startsWith(it) } && file.name.substringBefore('.') !in ids }
            .forEach { it.delete() }
    }

    private fun seal(name: String, plain: ByteArray) = writeAtomically(File(folder, name), cipherFor(name).wrap(plain))

    private fun unseal(name: String): ByteArray = cipherFor(name).unwrap(File(folder, name).readBytes())

    private fun cipherFor(name: String) = AesGcmKeyWrapper("parlance.photos.file.v1.$name", ::key, ::key)

    /** The photo key. It's made once; if it's gone while photos are saved, they stay locked. */
    @Synchronized
    private fun key(): SecretKey {
        photoKey?.let { return it }
        val raw = if (keyFile.exists()) {
            keyWrapper.unwrap(keyFile.readBytes())
        } else {
            if (index.exists()) throw WrappingKeyUnavailableException()
            ByteArray(KEY_BYTES).also { made ->
                SecureRandom().nextBytes(made)
                writeAtomically(keyFile, keyWrapper.wrap(made))
            }
        }
        return SecretKeySpec(raw, "AES").also {
            raw.fill(0)
            photoKey = it
        }
    }

    /** Writes a new file and renames it over the old one, so a crash never leaves half a file. */
    private fun writeAtomically(target: File, bytes: ByteArray) {
        folder.mkdirs()
        val temporary = File(folder, target.name + ".new")
        FileOutputStream(temporary).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (!temporary.renameTo(target)) {
            temporary.delete()
            throw IOException("A photo file couldn't be stored.")
        }
    }

    /** Runs [work] off the main thread. Problems become null, and are deliberately not logged. */
    private suspend fun <T> attempt(work: () -> T?): T? = withContext(io) {
        try {
            work()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            null
        } catch (unavailable: LinkageError) {
            null
        } catch (tooBig: OutOfMemoryError) {
            null
        }
    }

    internal companion object {
        /** More than any profile shows, and small enough to open one at a time. */
        const val STORED_SIDE = 3072
        const val THUMBNAIL_SIDE = 400
        private const val STORED_QUALITY = 92
        private const val THUMBNAIL_QUALITY = 85
        private const val CHECK_SIDE = 1024
        private const val SHOWN_SIDE = 1600
        private const val GEMINI_SIDE = 1536
        private val GEMINI_QUALITIES = listOf(85, 70, 50)
        private const val THUMBNAIL_CACHE_BYTES = 32 * 1024 * 1024
        private const val KEY_BYTES = 32
        private const val INDEX_FILE = "index.bin"
        private const val KEY_FILE = "key.bin"
        private const val SCAN_FILE = "scan.bin"
        private val KEPT_FILES = listOf(INDEX_FILE, KEY_FILE, SCAN_FILE)

        fun photoFile(id: String): String = "$id.photo"

        fun thumbnailFile(id: String): String = "$id.thumbnail"
    }
}
