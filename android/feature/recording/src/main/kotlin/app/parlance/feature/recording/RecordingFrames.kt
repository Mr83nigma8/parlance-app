package app.parlance.feature.recording

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.parlance.core.framepick.FrameFlag
import app.parlance.core.framepick.FramePicker
import app.parlance.core.gateway.ChatImage
import app.parlance.core.gateway.ChatReadLimits
import app.parlance.core.photoquality.ArgbImage
import java.io.ByteArrayOutputStream
import java.io.Closeable
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * One frame Parlance kept from a recording, in memory only. [toString] shows only its size.
 *
 * @property gapBefore he scrolled too fast before it to be sure nothing was skipped.
 */
class RecordedFrame(val picture: ChatImage, val thumbnail: ImageBitmap, val gapBefore: Boolean) {
    override fun toString(): String = "RecordedFrame(${picture.bytes.size} bytes)"
}

sealed interface FramesResult {
    /** @property leftOut useful frames beyond the limit. */
    data class Found(val frames: List<RecordedFrame>, val leftOut: Int) : FramesResult {
        override fun toString(): String = "Found(${frames.size} frames, leftOut=$leftOut)"
    }

    data object TooLong : FramesResult

    /** It opened, but the screen never stayed still long enough to give a clear picture. */
    data object NothingClear : FramesResult

    data object Unreadable : FramesResult
}

/** How much of a recording Parlance goes through. [maxLooks] keeps a long one from taking too long. */
enum class FrameLimits(val maxDurationMs: Long, val maxFrames: Int, val maxLooks: Int) {
    /** A chat to reply to, or a profile. */
    USUAL(maxDurationMs = 3 * 60_000L, maxFrames = 30, maxLooks = 400),

    /** A whole conversation, for learning how he writes. */
    WHOLE_CONVERSATION(maxDurationMs = 10 * 60_000L, maxFrames = 80, maxLooks = 1_200),
}

/** Picks clear frames from a video on the phone. */
interface RecordingFrames {
    /** [onProgress] gets 0 to 1, from any thread. Cancelling stops it between two frames. */
    suspend fun from(video: Uri, limits: FrameLimits, onProgress: (Float) -> Unit): FramesResult
}

/** A video that can show any moment as a picture. The sound is never opened. */
internal interface VideoSource : Closeable {
    val durationMs: Long
    val width: Int
    val height: Int

    /** The frame shown at [timeMs], at about [width] by [height], or null if it can't be decoded. */
    fun frameAt(timeMs: Long, width: Int, height: Int): Bitmap?
}

/** Reads the picked or shared video in place: it's never copied, and nothing is written. */
internal class PhoneRecordingFrames(private val open: (Uri) -> VideoSource) : RecordingFrames {

    constructor(context: Context) : this({ uri -> RetrieverSource(context, uri) })

    override suspend fun from(video: Uri, limits: FrameLimits, onProgress: (Float) -> Unit): FramesResult = withContext(Dispatchers.IO) {
        try {
            open(video).use { FrameChooser.choose(it, limits, onProgress) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unreadable: Exception) {
            // Deliberately not logged, like everything about a conversation.
            FramesResult.Unreadable
        } catch (tooBig: OutOfMemoryError) {
            FramesResult.Unreadable
        }
    }
}

/** Android's own frame grabber, which turns rotated videos upright. */
private class RetrieverSource(context: Context, video: Uri) : VideoSource {
    private val retriever = MediaMetadataRetriever()
    override val durationMs: Long
    override val width: Int
    override val height: Int

    init {
        try {
            retriever.setDataSource(context, video)
            durationMs = number(MediaMetadataRetriever.METADATA_KEY_DURATION).toLong()
            val wide = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val tall = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val sideways = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            width = if (sideways) tall else wide
            height = if (sideways) wide else tall
        } catch (unreadable: RuntimeException) {
            retriever.release()
            throw unreadable
        }
    }

    private fun number(key: Int): Int = retriever.extractMetadata(key)?.toIntOrNull() ?: 0

    override fun frameAt(timeMs: Long, width: Int, height: Int): Bitmap? =
        retriever.getScaledFrameAtTime(timeMs * 1_000, MediaMetadataRetriever.OPTION_CLOSEST, width, height)

    override fun close() = retriever.release()
}

/** Looks through the video in small pictures, then opens only the chosen moments large enough to read. */
internal object FrameChooser {
    /** Often enough to see a short pause twice, and never more than [FrameLimits.maxLooks] looks in a long video. */
    private const val LOOK_EVERY_MS = 250L
    private const val SMALL_SIDE = 512

    /** As for screenshots: about a phone screen's width, where chat text is easy to read. */
    private const val MAX_SHORT_SIDE = 1080
    private const val MAX_LONG_SIDE = 2400
    private const val JPEG_QUALITY = 85
    private const val THUMBNAIL_WIDTH = 270
    private const val LOOKING_SHARE = 0.85f

    suspend fun choose(video: VideoSource, limits: FrameLimits, onProgress: (Float) -> Unit): FramesResult {
        if (video.durationMs <= 0 || video.width <= 0 || video.height <= 0) return FramesResult.Unreadable
        if (video.durationMs > limits.maxDurationMs) return FramesResult.TooLong

        val small = minOf(1.0, SMALL_SIDE.toDouble() / maxOf(video.width, video.height))
        val step = maxOf(LOOK_EVERY_MS, video.durationMs / limits.maxLooks)
        val picker = FramePicker(limits.maxFrames)
        var pixels = IntArray(0)
        var seen = 0
        for (time in 0L until video.durationMs step step) {
            currentCoroutineContext().ensureActive()
            val look = video.frameAt(time, side(video.width, small), side(video.height, small)) ?: continue
            if (pixels.size != look.width * look.height) pixels = IntArray(look.width * look.height)
            look.getPixels(pixels, 0, look.width, 0, 0, look.width, look.height)
            picker.add(time * 1_000, ArgbImage(look.width, look.height, pixels))
            look.recycle()
            seen++
            onProgress(LOOKING_SHARE * time / video.durationMs)
        }
        if (seen == 0) return FramesResult.Unreadable
        val picked = picker.finish()

        val large = minOf(
            1.0,
            MAX_SHORT_SIDE.toDouble() / minOf(video.width, video.height),
            MAX_LONG_SIDE.toDouble() / maxOf(video.width, video.height),
        )
        val frames = ArrayList<RecordedFrame>()
        var skipped = false
        picked.frames.forEachIndexed { index, pick ->
            currentCoroutineContext().ensureActive()
            val frame = video.frameAt(pick.timestampUs / 1_000, side(video.width, large), side(video.height, large))
            if (frame == null) {
                skipped = true
            } else {
                frames += RecordedFrame(frame.toPicture(), frame.toThumbnail(), FrameFlag.GAP in pick.flags || skipped)
                skipped = false
            }
            onProgress(LOOKING_SHARE + (1 - LOOKING_SHARE) * (index + 1) / picked.frames.size)
        }
        return if (frames.isEmpty()) FramesResult.NothingClear else FramesResult.Found(frames, picked.leftOut)
    }

    private fun side(length: Int, scale: Double): Int = maxOf(1, (length * scale).roundToInt())

    private fun Bitmap.toPicture(): ChatImage {
        val out = ByteArrayOutputStream()
        check(compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) { "The frame couldn't be encoded." }
        return ChatImage("image/jpeg", out.toByteArray())
    }

    private fun Bitmap.toThumbnail(): ImageBitmap {
        val width = minOf(THUMBNAIL_WIDTH, width)
        return Bitmap.createScaledBitmap(this, width, maxOf(1, height * width / this.width), true).asImageBitmap()
    }
}

/**
 * Splits pictures into requests that fit [ChatReadLimits], as lists of their indexes. With
 * [repeatLast], each request starts with the last picture of the one before, so what they read
 * overlaps and can be joined.
 */
internal fun requestsFor(sizes: List<Int>, repeatLast: Boolean): List<List<Int>> {
    val requests = ArrayList<List<Int>>()
    var current = ArrayList<Int>()
    var bytes = 0L
    for (index in sizes.indices) {
        val full = current.size == ChatReadLimits.MAX_SCREENSHOTS || bytes + sizes[index] > ChatReadLimits.MAX_PICTURE_BYTES
        if (current.isNotEmpty() && full) {
            requests += current
            val last = current.last()
            val repeat = repeatLast && sizes[last].toLong() + sizes[index] <= ChatReadLimits.MAX_PICTURE_BYTES
            current = if (repeat) arrayListOf(last) else ArrayList()
            bytes = if (repeat) sizes[last].toLong() else 0L
        }
        current += index
        bytes += sizes[index]
    }
    if (current.isNotEmpty()) requests += current
    return requests
}
