package app.parlance.feature.photos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Opens photos. Every call blocks, so [PhotoStore] makes them off the main thread. */
interface PhotoDecoder {
    /** A picked photo's file, or null if it can't be read or is far too big. */
    fun read(photo: Uri): ByteArray?

    /** A private, disposable scan bitmap, downsampled directly from the content address. */
    fun decodeForScan(photo: Uri): Bitmap?

    /** When a picked photo was taken, in epoch milliseconds, if the picker says. */
    fun takenAt(photo: Uri): Long?

    /** The photo, upright, with its long side at most [maxSide]. It's never decoded larger than that. */
    fun decode(file: ByteArray, maxSide: Int): Bitmap?
}

/** Reads photos from Android's photo picker, which gives Parlance only the ones he picked. */
internal class PhonePhotoDecoder(private val context: Context) : PhotoDecoder {
    override fun read(photo: Uri): ByteArray? =
        context.contentResolver.openInputStream(photo)?.use { it.readUpTo(MAX_FILE_BYTES) }

    override fun decodeForScan(photo: Uri): Bitmap =
        decodeScanSource(ImageDecoder.createSource(context.contentResolver, photo))

    internal fun decodeScanSource(source: ImageDecoder.Source): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            // The header is available before pixel allocation. Keep Android's orientation
            // and HEIC handling. A partial image must never become a cached successful scan.
            val target = requireNotNull(scanTarget(info.size.width, info.size.height))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSize(target.first, target.second)
            decoder.setOnPartialImageListener { false }
        }

    override fun takenAt(photo: Uri): Long? = try {
        context.contentResolver.query(photo, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)?.use { row ->
            if (row.moveToFirst() && !row.isNull(0)) row.getLong(0).takeIf { it > 0 } else null
        }
    } catch (notSaid: RuntimeException) {
        null
    }

    /** Android's own decoder turns photos upright, which BitmapFactory doesn't, and opens HEIC too. */
    override fun decode(file: ByteArray, maxSide: Int): Bitmap? =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(file))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = maxSide.toDouble() / maxOf(info.size.width, info.size.height)
            if (scale < 1) {
                decoder.setTargetSize(
                    maxOf(1, (info.size.width * scale).roundToInt()),
                    maxOf(1, (info.size.height * scale).roundToInt()),
                )
            }
        }

    private companion object {
        /** More than a 200-megapixel photo takes. */
        const val MAX_FILE_BYTES = 100 * 1024 * 1024
    }
}

/** The stream's bytes, or null when there are more than [max]. */
internal fun InputStream.readUpTo(max: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        if (total > max) return null
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** Encoding again keeps only the picture, so where and when it was taken isn't in the result. */
internal fun Bitmap.toJpeg(quality: Int): ByteArray {
    val out = ByteArrayOutputStream()
    check(compress(Bitmap.CompressFormat.JPEG, quality, out)) { "The photo couldn't be encoded." }
    return out.toByteArray()
}

internal fun Bitmap.scaledTo(maxSide: Int): Bitmap {
    val scale = maxSide.toDouble() / maxOf(width, height)
    if (scale >= 1) return this
    return Bitmap.createScaledBitmap(this, maxOf(1, (width * scale).roundToInt()), maxOf(1, (height * scale).roundToInt()), true)
}
