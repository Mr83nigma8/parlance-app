package app.parlance.feature.reply

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.parlance.core.gateway.ChatImage
import app.parlance.core.gateway.ChatReadLimits
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A picked screenshot, ready for Gemini: its pictures (one, or the parts of a tall screenshot from
 * top to bottom) and a small thumbnail to show. It lives in memory only and is never saved, logged
 * or put in saved state. [toString] shows only sizes.
 */
class PreparedScreenshot(val pictures: List<ChatImage>, val thumbnail: ImageBitmap) {
    val byteCount: Int get() = pictures.sumOf { it.bytes.size }

    override fun toString(): String = "PreparedScreenshot(${pictures.size} pictures, $byteCount bytes)"
}

/** Reads a picture the owner picked and makes it ready for Gemini. */
interface ScreenshotPreparer {
    /** Null when the picture can't be read, isn't an image, or is too big to open. */
    suspend fun prepare(uri: Uri): PreparedScreenshot?
}

/**
 * Reads the picked picture from Android's photo picker into memory, off the main thread. Nothing
 * is written anywhere: the original stays where it was, and only the downscaled copy is kept.
 */
internal class ContentScreenshotPreparer(private val context: Context) : ScreenshotPreparer {
    override suspend fun prepare(uri: Uri): PreparedScreenshot? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { it.readUpTo(MAX_FILE_BYTES) }?.let(ScreenshotImages::prepare)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unreadable: Exception) {
            // Deliberately not logged, like everything about a conversation.
            null
        } catch (tooBig: OutOfMemoryError) {
            null
        }
    }

    private companion object {
        /** Far more than any screenshot, even a long scroll capture saved as PNG. */
        const val MAX_FILE_BYTES = 64 * 1024 * 1024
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

/**
 * Makes the pictures Gemini gets from a picked picture: decoded, downscaled, cut into parts when
 * it's very tall, and encoded again as JPEG. Encoding again keeps only the pixels, so the photo's
 * EXIF metadata, such as where and when it was taken, never leaves the phone.
 */
internal object ScreenshotImages {
    const val JPEG_QUALITY = 85

    /** Thumbnails on the reply screen are shown at most 72 dp wide; this is sharp enough at the Fold8's density. */
    const val THUMBNAIL_WIDTH = 180

    fun prepare(bytes: ByteArray): PreparedScreenshot? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val plan = ScreenshotPlan.of(bounds.outWidth, bounds.outHeight) ?: return null
        val decoded = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = plan.sampleSize },
        ) ?: return null
        val scaled = Bitmap.createScaledBitmap(decoded, plan.width, plan.height, true)
        val pictures = plan.parts.map { part ->
            val piece = Bitmap.createBitmap(scaled, 0, part.first, plan.width, part.last - part.first + 1)
            ChatImage(JPEG_MIME_TYPE, piece.toJpeg())
        }
        return PreparedScreenshot(pictures, thumbnailOf(scaled))
    }

    /** The bottom of the screenshot, where the latest messages are, at most twice as tall as wide. */
    private fun thumbnailOf(scaled: Bitmap): ImageBitmap {
        val height = minOf(scaled.height, scaled.width * 2)
        val bottom = Bitmap.createBitmap(scaled, 0, scaled.height - height, scaled.width, height)
        val width = minOf(THUMBNAIL_WIDTH, scaled.width)
        val thumbnail = Bitmap.createScaledBitmap(bottom, width, maxOf(1, height * width / scaled.width), true)
        return thumbnail.asImageBitmap()
    }

    private fun Bitmap.toJpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        check(compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) { "The picture couldn't be encoded." }
        return out.toByteArray()
    }

    const val JPEG_MIME_TYPE = "image/jpeg"
}

/**
 * How a picture of a given size is sent: decoded at [sampleSize], scaled to [width] × [height],
 * and cut into [parts] (rows, top to bottom). Pure arithmetic, so it's tested on its own.
 *
 * Portrait pictures are scaled to at most [MAX_SHORT_SIDE] pixels wide, about a phone screen's
 * width, where chat text is still easy to read; landscape ones to at most that tall and
 * [MAX_LANDSCAPE_WIDTH] wide. A picture more than 2.5 times as tall as it is wide, such as a
 * Samsung scroll capture, is cut into parts twice as tall as wide that overlap by 0.4 widths, so a
 * message cut at one edge is whole in the next part. At most
 * [ChatReadLimits.MAX_PARTS_PER_SCREENSHOT] parts are kept, from the bottom up, because the latest
 * messages are at the bottom.
 */
internal class ScreenshotPlan private constructor(
    val sampleSize: Int,
    val width: Int,
    val height: Int,
    val parts: List<IntRange>,
) {
    override fun toString(): String = "ScreenshotPlan(sample=$sampleSize, ${width}x$height, parts=$parts)"

    companion object {
        const val MAX_SHORT_SIDE = 1080
        const val MAX_LANDSCAPE_WIDTH = 1920

        /** Decoding a bigger picture than this at once could run the phone out of memory: it's sampled down first. */
        const val MAX_DECODED_PIXELS = 16_000_000L

        fun of(sourceWidth: Int, sourceHeight: Int): ScreenshotPlan? {
            if (sourceWidth <= 0 || sourceHeight <= 0) return null
            var scale = minOf(1.0, MAX_SHORT_SIDE.toDouble() / minOf(sourceWidth, sourceHeight))
            if (sourceWidth > sourceHeight) scale = minOf(scale, MAX_LANDSCAPE_WIDTH.toDouble() / sourceWidth)
            var sampleSize = 1
            // Sample down by whole powers of two while that stays at least as big as the target...
            while (sourceWidth / (sampleSize * 2) >= sourceWidth * scale && sourceHeight / (sampleSize * 2) >= sourceHeight * scale) {
                sampleSize *= 2
            }
            // ...and further when the picture is too big to decode at once, accepting a smaller target.
            while (sourceWidth.toLong() / sampleSize * (sourceHeight.toLong() / sampleSize) > MAX_DECODED_PIXELS) {
                sampleSize *= 2
                scale = minOf(scale, 1.0 / sampleSize)
            }
            val width = maxOf(1, (sourceWidth * scale).roundToInt())
            val height = maxOf(1, (sourceHeight * scale).roundToInt())
            return ScreenshotPlan(sampleSize, width, height, partsOf(width, height))
        }

        private fun partsOf(width: Int, height: Int): List<IntRange> {
            if (height * 2 <= width * 5) return listOf(0 until height)
            val partHeight = width * 2
            val overlap = width * 2 / 5
            val parts = ArrayList<IntRange>()
            var bottom = height
            while (parts.size < ChatReadLimits.MAX_PARTS_PER_SCREENSHOT) {
                val top = maxOf(0, bottom - partHeight)
                parts.add(0, top until bottom)
                if (top == 0) break
                bottom = top + overlap
            }
            return parts
        }
    }
}
