package app.parlance.feature.recording

import android.graphics.Bitmap
import app.parlance.core.common.ChatSource
import app.parlance.core.common.Handoff
import app.parlance.core.framepick.ScrollPicker
import app.parlance.core.photoquality.ArgbImage
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** Pictures of [source]'s screen, for the owner to check. [toString] shows only how many. */
class LivePictures(val frames: List<RecordedFrame>, val source: ChatSource?) {
    override fun toString(): String = "LivePictures(${frames.size})"
}

/**
 * What the bubble's pictures turn into (owner request, 2026-12-27): the same checked pictures as an
 * uploaded screen recording. They're in memory only, from the bubble to the screen where he checks them.
 */
@Singleton
class LiveRecording internal constructor(private val waiting: Handoff<LivePictures>) {

    @Inject
    constructor() : this(Handoff())

    /** Starts a new set of pictures of [source]'s screen. */
    fun begin(source: ChatSource?): LiveStack = LiveStack { frames -> waiting.offer(LivePictures(frames, source)) }

    /** The finished pictures, which are then forgotten here. Null if there are none, or they're ten minutes old. */
    fun take(): LivePictures? = waiting.take()

    override fun toString(): String = "LiveRecording($waiting)"
}

/**
 * One go at it, from his first tap to his second. Every picture handed over is either kept, smaller, or
 * dropped at once, so there's never more than one waiting at full size.
 */
class LiveStack internal constructor(private val deliver: (List<RecordedFrame>) -> Unit) {
    private val limits = FrameLimits.USUAL
    private var open = true
    private var pixels = IntArray(0)
    private val picker = ScrollPicker<Bitmap, RecordedFrame>(limits.maxFrames, keep = ::compact, drop = Bitmap::recycle)

    /** Pictures kept so far. */
    @Volatile
    var count: Int = 0
        private set

    /** No more fit. */
    @Volatile
    var isFull: Boolean = false
        private set

    /** Looks at [picture], a software bitmap, and takes it over: it's kept only if it shows something new. */
    @Synchronized
    fun add(picture: Bitmap) {
        if (!open) return picture.recycle()
        val size = picture.width * picture.height
        if (pixels.size != size) pixels = IntArray(size)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        picker.add(ArgbImage(picture.width, picture.height, pixels), picture)
        count = picker.count
        isFull = picker.isFull
    }

    /** Hands the pictures on. False when there are none. */
    @Synchronized
    fun finish(): Boolean {
        if (!open) return false
        val frames = picker.finish().map { RecordedFrame(it.picture.picture, it.picture.thumbnail, it.gapBefore) }
        close()
        if (frames.isNotEmpty()) deliver(frames)
        return frames.isNotEmpty()
    }

    /** Forgets every picture. */
    @Synchronized
    fun cancel() {
        picker.clear()
        close()
    }

    private fun close() {
        open = false
        pixels = IntArray(0)
    }

    /** Small enough to hold thirty of, and for Gemini, but still easy to read. */
    private fun compact(picture: Bitmap): RecordedFrame {
        val scale = limits.scaleFor(picture.width, picture.height)
        val small = if (scale == 1.0) {
            picture
        } else {
            Bitmap.createScaledBitmap(picture, side(picture.width, scale), side(picture.height, scale), true)
        }
        return try {
            RecordedFrame(small.toPicture(limits.jpegQuality), small.toThumbnail(limits.thumbnailWidth), gapBefore = false)
        } finally {
            if (small !== picture) small.recycle()
            picture.recycle()
        }
    }

    private fun side(length: Int, scale: Double): Int = maxOf(1, (length * scale).roundToInt())

    override fun toString(): String = "LiveStack($count)"
}
