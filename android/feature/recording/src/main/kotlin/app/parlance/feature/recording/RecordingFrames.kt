package app.parlance.feature.recording

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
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

/**
 * How much of a recording Parlance goes through and how compactly kept frames are held in memory.
 *
 * Estimated retained memory for a full 1080×2400 recording (in memory only, nothing written to disk):
 * - [USUAL] (30 frames): ~9.7 MB `RGB_565` thumbnails (270×600) + ~6–10 MB JPEGs ≈ 16–20 MB.
 * - [WHOLE_CONVERSATION] (80 frames): ~11.5 MB `RGB_565` thumbnails (180×400), plus JPEGs at the usual size, so small
 *   text on the inner screen stays readable (down from ~52 MB of `ARGB_8888` thumbnails, plus the JPEGs).
 */
enum class FrameLimits(
    val maxDurationMs: Long,
    val maxFrames: Int,
    val maxLooks: Int,
    val maxShortSide: Int,
    val maxLongSide: Int,
    val jpegQuality: Int,
    val thumbnailWidth: Int,
) {
    /** A chat to reply to, or a profile. */
    USUAL(
        maxDurationMs = 3 * 60_000L,
        maxFrames = 30,
        maxLooks = 400,
        maxShortSide = 1080,
        maxLongSide = 2400,
        jpegQuality = 85,
        thumbnailWidth = 270,
    ),

    /** A whole conversation, for learning how he writes. */
    WHOLE_CONVERSATION(
        maxDurationMs = 10 * 60_000L,
        maxFrames = 80,
        maxLooks = 1_200,
        maxShortSide = 1080,
        maxLongSide = 2400,
        jpegQuality = 80,
        thumbnailWidth = 180,
    ),
}

/** Picks clear frames from a video on the phone. */
interface RecordingFrames {
    /** [onProgress] gets 0 to 1, from any thread. Cancelling stops it between two frames. */
    suspend fun from(video: Uri, limits: FrameLimits, onProgress: (Float) -> Unit): FramesResult

    /** Like [from], also reporting a rough seconds-left estimate once enough looks complete. */
    suspend fun from(
        video: Uri,
        limits: FrameLimits,
        onProgress: (Float) -> Unit,
        onSecondsLeft: (Long?) -> Unit,
    ): FramesResult = from(video, limits, onProgress)
}

/** Tracks whether Android signalled memory pressure while a long recording is being processed. */
internal interface MemoryPressure : Closeable {
    val isLow: Boolean
    override fun close() {}

    companion object {
        val NONE: MemoryPressure = object : MemoryPressure {
            override val isLow: Boolean = false
        }
    }
}

/** Sticky memory-pressure listener registered only for the duration of frame extraction. */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
private class AndroidMemoryPressure(context: Context) : MemoryPressure, ComponentCallbacks2 {
    private val appContext = context.applicationContext

    @Volatile
    override var isLow: Boolean = false
        private set

    init {
        try {
            appContext.registerComponentCallbacks(this)
        } catch (_: Exception) {
            // Keep scanning safely without callback registration if the context refuses it.
        }
    }

    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            isLow = true
        }
    }

    override fun onLowMemory() {
        isLow = true
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    override fun close() {
        try {
            appContext.unregisterComponentCallbacks(this)
        } catch (_: Exception) {
            // Ignore if already unregistered.
        }
    }
}

/** A video that can show any moment as a picture. The sound is never opened. */
internal interface VideoSource : Closeable {
    val durationMs: Long
    val width: Int
    val height: Int

    /** The frame shown at [timeMs], at about [width] by [height], or null if it can't be decoded. */
    fun frameAt(timeMs: Long, width: Int, height: Int): Bitmap?

    /** Hint to abort any in-flight decode loop promptly on cancellation. */
    fun cancel() {}
}

/** Reads the picked or shared video in place: it's never copied, and nothing is written. */
internal class PhoneRecordingFrames(
    private val openFast: (Uri) -> VideoSource,
    private val openFallback: ((Uri) -> VideoSource)? = null,
    private val memoryPressure: () -> MemoryPressure = { MemoryPressure.NONE },
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime,
) : RecordingFrames {

    constructor(context: Context) : this(
        openFast = { uri -> SequentialCodecSource(context, uri) },
        openFallback = { uri -> RetrieverSource(context, uri) },
        memoryPressure = { AndroidMemoryPressure(context) },
    )

    override suspend fun from(video: Uri, limits: FrameLimits, onProgress: (Float) -> Unit): FramesResult =
        from(video, limits, onProgress, {})

    override suspend fun from(
        video: Uri,
        limits: FrameLimits,
        onProgress: (Float) -> Unit,
        onSecondsLeft: (Long?) -> Unit,
    ): FramesResult = withContext(Dispatchers.IO) {
        memoryPressure().use { pressure ->
            val primary = attemptOpenAndChoose(openFast, video, limits, pressure, onProgress, onSecondsLeft, elapsedMs)
            if (primary != null && primary !is FramesResult.Unreadable && primary !is FramesResult.NothingClear) {
                return@withContext primary
            }
            val fallbackOpener = openFallback
            if (fallbackOpener != null) {
                currentCoroutineContext().ensureActive()
                onProgress(0f)
                onSecondsLeft(null)
                val fallback = attemptOpenAndChoose(
                    fallbackOpener,
                    video,
                    limits,
                    pressure,
                    onProgress,
                    onSecondsLeft,
                    elapsedMs,
                )
                if (fallback != null) return@withContext fallback
            }
            primary ?: FramesResult.Unreadable
        }
    }

    private suspend fun attemptOpenAndChoose(
        opener: (Uri) -> VideoSource,
        video: Uri,
        limits: FrameLimits,
        pressure: MemoryPressure,
        onProgress: (Float) -> Unit,
        onSecondsLeft: (Long?) -> Unit,
        elapsedMs: () -> Long,
    ): FramesResult? {
        var source: VideoSource? = null
        return try {
            source = opener(video)
            source.use { FrameChooser.choose(it, limits, onProgress, pressure, onSecondsLeft, elapsedMs) }
        } catch (cancelled: CancellationException) {
            source?.cancel()
            throw cancelled
        } catch (_: Exception) {
            // Deliberately not logged, like everything about a conversation.
            FramesResult.Unreadable
        } catch (_: OutOfMemoryError) {
            FramesResult.Unreadable
        } catch (_: LinkageError) {
            FramesResult.Unreadable
        }
    }
}

/** Android's own frame grabber, which turns rotated videos upright. Used as a reliable fallback. */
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

/**
 * Rough remaining-seconds estimate once at least [MIN_SAMPLES_FOR_ETA] looks and
 * [MIN_ELAPSED_MS_FOR_ETA] ms have elapsed. Returns null when too early or already done.
 */
internal fun recordingSecondsLeft(done: Int, total: Int, elapsedMs: Long): Long? {
    if (done < MIN_SAMPLES_FOR_ETA || elapsedMs < MIN_ELAPSED_MS_FOR_ETA || total <= done) return null
    val remainingMs = (elapsedMs.toDouble() / done.toDouble()) * (total - done)
    return ((remainingMs + 999.0) / 1000.0).toLong().coerceAtLeast(1L)
}

private const val MIN_SAMPLES_FOR_ETA = 5
private const val MIN_ELAPSED_MS_FOR_ETA = 1_000L

/** Looks through the video in small pictures, then opens only the chosen moments large enough to read. */
internal object FrameChooser {
    /** Often enough to see a short pause twice, and never more than [FrameLimits.maxLooks] looks in a long video. */
    private const val LOOK_EVERY_MS = 250L
    private const val SMALL_SIDE = 512
    private const val LOW_MEMORY_JPEG_QUALITY = 72
    private const val LOW_MEMORY_THUMBNAIL_WIDTH = 180
    private const val LOOKING_SHARE = 0.85f

    suspend fun choose(
        video: VideoSource,
        limits: FrameLimits,
        onProgress: (Float) -> Unit,
        memoryPressure: MemoryPressure = MemoryPressure.NONE,
        onSecondsLeft: (Long?) -> Unit = {},
        elapsedMs: () -> Long = SystemClock::elapsedRealtime,
    ): FramesResult {
        if (video.durationMs <= 0 || video.width <= 0 || video.height <= 0) return FramesResult.Unreadable
        if (video.durationMs > limits.maxDurationMs) return FramesResult.TooLong

        val small = minOf(1.0, SMALL_SIDE.toDouble() / maxOf(video.width, video.height))
        val baseStep = maxOf(LOOK_EVERY_MS, video.durationMs / limits.maxLooks)
        val estimatedTotalLooks = ((video.durationMs + baseStep - 1) / baseStep).toInt().coerceAtLeast(1)
        val picker = FramePicker(limits.maxFrames)
        var pixels = IntArray(0)
        var seen = 0
        var time = 0L
        var looksDone = 0
        val startedAt = elapsedMs()

        try {
            while (time < video.durationMs) {
                currentCoroutineContext().ensureActive()
                val look = video.frameAt(time, side(video.width, small), side(video.height, small))
                currentCoroutineContext().ensureActive()
                if (look != null) {
                    try {
                        if (pixels.size != look.width * look.height) pixels = IntArray(look.width * look.height)
                        look.getPixels(pixels, 0, look.width, 0, 0, look.width, look.height)
                        picker.add(time * 1_000, ArgbImage(look.width, look.height, pixels))
                        seen++
                    } finally {
                        if (!look.isRecycled) look.recycle()
                    }
                }
                looksDone++
                val step = if (memoryPressure.isLow) baseStep * 2 else baseStep
                onProgress(LOOKING_SHARE * time / video.durationMs)
                val looksLeft = ((video.durationMs - (time + step) + step - 1) / step).toInt().coerceAtLeast(0)
                val approxTotal = (looksDone + looksLeft).coerceAtLeast(looksDone)
                val totalForEta = if (memoryPressure.isLow) approxTotal else maxOf(estimatedTotalLooks, approxTotal)
                onSecondsLeft(recordingSecondsLeft(looksDone, totalForEta, elapsedMs() - startedAt))
                time += step
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return FramesResult.Unreadable
        } catch (_: OutOfMemoryError) {
            return FramesResult.Unreadable
        } catch (_: LinkageError) {
            return FramesResult.Unreadable
        }

        if (seen == 0) return FramesResult.Unreadable
        // Release scratch pixel buffer before decoding full-resolution frames.
        pixels = IntArray(0)
        val picked = picker.finish()

        val large = limits.scaleFor(video.width, video.height)
        val lowMemoryCap = (limits.maxFrames / 2).coerceAtLeast(1)
        val frames = ArrayList<RecordedFrame>()
        var extraLeftOut = 0
        var skipped = false

        try {
            picked.frames.forEachIndexed { index, pick ->
                currentCoroutineContext().ensureActive()
                if (memoryPressure.isLow && frames.size >= lowMemoryCap) {
                    extraLeftOut++
                } else {
                    val frame = video.frameAt(pick.timestampUs / 1_000, side(video.width, large), side(video.height, large))
                    currentCoroutineContext().ensureActive()
                    if (frame == null) {
                        skipped = true
                    } else {
                        try {
                            val quality = if (memoryPressure.isLow) minOf(limits.jpegQuality, LOW_MEMORY_JPEG_QUALITY) else limits.jpegQuality
                            val thumbWidth = if (memoryPressure.isLow) minOf(limits.thumbnailWidth, LOW_MEMORY_THUMBNAIL_WIDTH) else limits.thumbnailWidth
                            frames += RecordedFrame(
                                picture = frame.toPicture(quality),
                                thumbnail = frame.toThumbnail(thumbWidth),
                                gapBefore = FrameFlag.GAP in pick.flags || skipped,
                            )
                            skipped = false
                        } finally {
                            if (!frame.isRecycled) frame.recycle()
                        }
                    }
                }
                onProgress(LOOKING_SHARE + (1 - LOOKING_SHARE) * (index + 1) / picked.frames.size)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return FramesResult.Unreadable
        } catch (_: OutOfMemoryError) {
            return FramesResult.Unreadable
        } catch (_: LinkageError) {
            return FramesResult.Unreadable
        }

        onSecondsLeft(null)
        return if (frames.isEmpty()) FramesResult.NothingClear else FramesResult.Found(frames, picked.leftOut + extraLeftOut)
    }

    private fun side(length: Int, scale: Double): Int = maxOf(1, (length * scale).roundToInt())
}

/** How much smaller a picture of [width] by [height] has to be to fit these limits: 1 when it does already. */
internal fun FrameLimits.scaleFor(width: Int, height: Int): Double =
    minOf(1.0, maxShortSide.toDouble() / minOf(width, height), maxLongSide.toDouble() / maxOf(width, height))

internal fun Bitmap.toPicture(quality: Int): ChatImage {
    val out = ByteArrayOutputStream()
    check(compress(Bitmap.CompressFormat.JPEG, quality, out)) { "The frame couldn't be encoded." }
    return ChatImage("image/jpeg", out.toByteArray())
}

/** Creates an `RGB_565` thumbnail (2 bytes/pixel instead of 4) and recycles any intermediate scaled copy. */
internal fun Bitmap.toThumbnail(maxWidth: Int): ImageBitmap {
    val targetWidth = minOf(maxWidth, width).coerceAtLeast(1)
    val targetHeight = maxOf(1, height * targetWidth / width)
    val scaled = if (targetWidth == width && targetHeight == height) {
        this
    } else {
        Bitmap.createScaledBitmap(this, targetWidth, targetHeight, true)
    }
    val compact = scaled.copy(Bitmap.Config.RGB_565, false)
    if (compact != null) {
        if (scaled !== this && !scaled.isRecycled) scaled.recycle()
        return compact.asImageBitmap()
    }
    return if (scaled === this) {
        copy(Bitmap.Config.ARGB_8888, false).asImageBitmap()
    } else {
        scaled.asImageBitmap()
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
