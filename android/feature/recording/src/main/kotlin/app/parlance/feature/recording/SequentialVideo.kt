package app.parlance.feature.recording

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock

/** A decoded frame that still belongs to the decoder until [release]. */
internal interface HeldFrame {
    val timeUs: Long

    fun render(width: Int, height: Int): Bitmap

    fun release()
}

/** Decoded frames in the order they're shown. */
internal interface FrameStream {
    /** The next frame, or null at the end. Throws if the decoder stops answering. */
    fun next(): HeldFrame?

    /** Goes to the last place at or before [timeUs] that can be decoded by itself. Held frames are released first. */
    fun seek(timeUs: Long)
}

/**
 * Finds the frame that's on the screen at a moment by reading forward. Screen recorders often save
 * nothing while the screen is still, so the frame that counts is the last one at or before the moment,
 * never the next one: that may already be scrolling. At most two frames are held.
 */
internal class FrameWalker(private val stream: FrameStream) {
    private var shown: HeldFrame? = null
    private var upcoming: HeldFrame? = null
    private var ended = false
    private var rendered: Bitmap? = null

    /** The caller owns the picture. Null only when the video has no frames. */
    fun frameAt(timeUs: Long, width: Int, height: Int): Bitmap? {
        val from = shown
        val ahead = upcoming
        val behind = from != null && timeUs < from.timeUs
        val farAhead = !ended && (ahead ?: from)?.let { timeUs - it.timeUs > FAR_US } == true
        if (behind || farAhead) {
            forget()
            stream.seek(timeUs)
        }
        while (!ended) {
            val next = upcoming ?: stream.next()
            if (next == null) {
                ended = true
                break
            }
            upcoming = next
            if (next.timeUs > timeUs) break
            show(next)
            upcoming = null
        }
        // Before the first frame, the first one is the closest there is.
        val frame = shown ?: upcoming ?: return null
        if (frame !== shown) return frame.render(width, height)
        val ready = rendered?.takeIf { it.width == width && it.height == height }
            ?: frame.render(width, height).also {
                rendered?.recycle()
                rendered = it
            }
        return ready.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun show(frame: HeldFrame) {
        shown?.release()
        rendered?.recycle()
        rendered = null
        shown = frame
    }

    fun forget() {
        shown?.release()
        upcoming?.release()
        rendered?.recycle()
        shown = null
        upcoming = null
        rendered = null
        ended = false
    }

    private companion object {
        /** Further than this, jumping is quicker than decoding everything between. */
        const val FAR_US = 5_000_000L
    }
}

/**
 * Reads a video forward with Android's own decoder, which avoids starting over from a key frame for
 * every look. The sound is never opened. Any trouble throws, and [PhoneRecordingFrames] then uses the
 * slower way. Speed and support on the Galaxy Z Fold8: Awaiting physical-device verification.
 */
internal class SequentialCodecSource(context: Context, video: Uri) : VideoSource {
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private val rotation: Int
    override val durationMs: Long
    override val width: Int
    override val height: Int

    @Volatile
    private var cancelled = false

    init {
        var started: MediaCodec? = null
        try {
            extractor.setDataSource(context, video, null)
            val track = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")
            }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1_000
            rotation = format.number(MediaFormat.KEY_ROTATION, 0).mod(360)
            val wide = format.getInteger(MediaFormat.KEY_WIDTH)
            val tall = format.getInteger(MediaFormat.KEY_HEIGHT)
            width = if (rotation % 180 != 0) tall else wide
            height = if (rotation % 180 != 0) wide else tall
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            started = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
            started.configure(format, null, null, 0)
            started.start()
            codec = started
        } catch (failed: Throwable) {
            started?.release()
            extractor.release()
            throw failed
        }
    }

    private val walker = FrameWalker(
        object : FrameStream {
            private val info = MediaCodec.BufferInfo()
            private var inputDone = false
            private var outputDone = false

            override fun seek(timeUs: Long) {
                codec.flush()
                extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                inputDone = false
                outputDone = false
            }

            override fun next(): HeldFrame? {
                val giveUpAt = SystemClock.elapsedRealtime() + STALLED_MS
                while (!outputDone) {
                    check(!cancelled) { "Cancelled" }
                    check(SystemClock.elapsedRealtime() < giveUpAt) { "The decoder stopped answering" }
                    if (!inputDone) feed()
                    val index = codec.dequeueOutputBuffer(info, WAIT_US)
                    if (index < 0) continue
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    if (info.size > 0) return DecodedFrame(index, info.presentationTimeUs)
                    codec.releaseOutputBuffer(index, false)
                }
                return null
            }

            private fun feed() {
                val index = codec.dequeueInputBuffer(0)
                if (index < 0) return
                val size = extractor.readSampleData(checkNotNull(codec.getInputBuffer(index)), 0)
                if (size < 0) {
                    codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    codec.queueInputBuffer(index, 0, size, extractor.sampleTime.coerceAtLeast(0), 0)
                    extractor.advance()
                }
            }
        },
    )

    private inner class DecodedFrame(private val index: Int, override val timeUs: Long) : HeldFrame {
        override fun render(width: Int, height: Int): Bitmap {
            val image = checkNotNull(codec.getOutputImage(index)) { "The decoder gave no picture" }
            return image.use { it.toUprightBitmap(width, height, rotation, YuvColors.of(codec.getOutputFormat(index))) }
        }

        override fun release() = codec.releaseOutputBuffer(index, false)
    }

    override fun frameAt(timeMs: Long, width: Int, height: Int): Bitmap? = walker.frameAt(timeMs * 1_000, width, height)

    override fun cancel() {
        cancelled = true
    }

    override fun close() {
        try {
            walker.forget()
        } catch (_: IllegalStateException) {
            // The decoder already failed. Releasing it frees its frames too.
        }
        codec.release()
        extractor.release()
    }

    private companion object {
        const val WAIT_US = 10_000L
        const val STALLED_MS = 900L
    }
}

private fun MediaFormat.number(key: String, otherwise: Int): Int = if (containsKey(key)) getInteger(key) else otherwise

/** How this video turns brightness and color into red, green and blue, in 1/256ths. */
internal enum class YuvColors(val offset: Int, val y: Int, val rv: Int, val gu: Int, val gv: Int, val bu: Int) {
    SD(16, 298, 409, 100, 208, 516),
    HD(16, 298, 459, 55, 136, 541),
    SD_FULL(0, 256, 359, 88, 183, 454),
    HD_FULL(0, 256, 403, 48, 120, 475),
    ;

    companion object {
        fun of(format: MediaFormat): YuvColors {
            val full = format.number(MediaFormat.KEY_COLOR_RANGE, 0) == MediaFormat.COLOR_RANGE_FULL
            val hd = format.number(MediaFormat.KEY_COLOR_STANDARD, 0) == MediaFormat.COLOR_STANDARD_BT709
            return when {
                full && hd -> HD_FULL
                full -> SD_FULL
                hd -> HD
                else -> SD
            }
        }
    }
}

/**
 * [width] by [height] are after turning it upright. A picture Gemini reads is converted at full size and
 * then scaled smoothly, because skipping pixels breaks up small letters. A look to compare frames isn't.
 */
private fun Image.toUprightBitmap(width: Int, height: Int, rotation: Int, colors: YuvColors): Bitmap {
    check(format == ImageFormat.YUV_420_888 && planes.size >= 3) { "Not a picture this can read" }
    val sideways = rotation % 180 != 0
    val fullWidth = if (sideways) cropRect.height() else cropRect.width()
    val fullHeight = if (sideways) cropRect.width() else cropRect.height()
    val toRead = maxOf(width, height) > LOOK_SIDE
    val outWidth = if (toRead) fullWidth else width
    val outHeight = if (toRead) fullHeight else height
    val acrossSize = if (sideways) outHeight else outWidth
    val downSize = if (sideways) outWidth else outHeight
    val (luma, blue, red) = planes
    val lumaBytes = luma.buffer
    val blueBytes = blue.buffer
    val redBytes = red.buffer
    val pixels = IntArray(outWidth * outHeight)
    for (down in 0 until downSize) {
        val fromY = cropRect.top + (down.toLong() * cropRect.height() / downSize).toInt()
        for (across in 0 until acrossSize) {
            val fromX = cropRect.left + (across.toLong() * cropRect.width() / acrossSize).toInt()
            val y = ((lumaBytes.get(fromY * luma.rowStride + fromX * luma.pixelStride).toInt() and 0xFF) - colors.offset)
                .coerceAtLeast(0) * colors.y + 128
            val u = (blueBytes.get(fromY / 2 * blue.rowStride + fromX / 2 * blue.pixelStride).toInt() and 0xFF) - 128
            val v = (redBytes.get(fromY / 2 * red.rowStride + fromX / 2 * red.pixelStride).toInt() and 0xFF) - 128
            val r = ((y + colors.rv * v) shr 8).coerceIn(0, 255)
            val g = ((y - colors.gu * u - colors.gv * v) shr 8).coerceIn(0, 255)
            val b = ((y + colors.bu * u) shr 8).coerceIn(0, 255)
            pixels[uprightIndex(across, down, outWidth, outHeight, rotation)] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    val full = Bitmap.createBitmap(pixels, outWidth, outHeight, Bitmap.Config.ARGB_8888)
    if (outWidth == width && outHeight == height) return full
    return Bitmap.createScaledBitmap(full, width, height, true).also { if (it !== full) full.recycle() }
}

/** Where a stored pixel goes when the video says to turn it clockwise by [rotation]. */
internal fun uprightIndex(across: Int, down: Int, width: Int, height: Int, rotation: Int): Int = when (rotation) {
    90 -> across * width + (width - 1 - down)
    180 -> (height - 1 - down) * width + (width - 1 - across)
    270 -> (height - 1 - across) * width + down
    else -> down * width + across
}

private const val LOOK_SIDE = 512
