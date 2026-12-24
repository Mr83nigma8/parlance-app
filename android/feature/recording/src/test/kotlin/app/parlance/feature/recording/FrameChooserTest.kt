package app.parlance.feature.recording

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Finding clear frames, with Android's real image codecs (Robolectric's native graphics). TEST DATA:
 * the "recordings" are generated patterns that scroll. Decoding a real video needs the phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FrameChooserTest {

    /** A tall page of random blocks, seen through a phone-sized window that moves with [scroll]. */
    private class GeneratedVideo(
        override val durationMs: Long,
        private val decodes: Boolean = true,
        private val onLook: (Long) -> Unit = {},
        private val scroll: (Long) -> Int = { 0 },
    ) : VideoSource {
        override val width = 540
        override val height = 1170
        var looks = 0
        var closed = false
        private val page: Bitmap by lazy {
            val random = Random(118)
            Bitmap.createBitmap(540, 4_000, Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = Canvas(bitmap)
                val paint = Paint()
                for (y in 0 until 4_000 step 30) for (x in 0 until 540 step 45) {
                    paint.color = if (random.nextBoolean()) Color.BLACK else Color.WHITE
                    canvas.drawRect(x.toFloat(), y.toFloat(), x + 45f, y + 30f, paint)
                }
            }
        }

        override fun frameAt(timeMs: Long, width: Int, height: Int): Bitmap? {
            looks++
            onLook(timeMs)
            if (!decodes) return null
            val shown = Bitmap.createBitmap(page, 0, scroll(timeMs).coerceIn(0, 4_000 - 1_170), 540, 1_170)
            return Bitmap.createScaledBitmap(shown, width, height, true)
        }

        override fun close() {
            closed = true
        }
    }

    /** Stops for two seconds, then scrolls most of a screen in one second, again and again. */
    private fun stopAndScroll(timeMs: Long): Int {
        val rounds = (timeMs / 3_000).toInt()
        val into = (timeMs % 3_000).toInt()
        return rounds * 800 + if (into < 2_000) 0 else (into - 2_000) * 800 / 1_000
    }

    private fun choose(video: VideoSource) = runBlocking { FrameChooser.choose(video, FrameLimits.USUAL) {} }

    @Test
    fun aScrollGivesAClearReadableFrameForEachStop() {
        val result = choose(GeneratedVideo(durationMs = 11_000, scroll = ::stopAndScroll)) as FramesResult.Found

        assertTrue("Kept ${result.frames.size}", result.frames.size in 3..5)
        for (frame in result.frames) {
            val picture = BitmapFactory.decodeByteArray(frame.picture.bytes, 0, frame.picture.bytes.size)
            assertEquals("image/jpeg", frame.picture.mimeType)
            assertEquals(540, picture.width)
            assertEquals(1_170, picture.height)
            assertEquals(270, frame.thumbnail.width)
        }
    }

    @Test
    fun aStillScreenGivesOneFrame() = assertEquals(1, (choose(GeneratedVideo(5_000)) as FramesResult.Found).frames.size)

    @Test
    fun aLongVideoIsRefusedBeforeAnyWork() {
        val video = GeneratedVideo(FrameLimits.USUAL.maxDurationMs + 1)
        assertEquals(FramesResult.TooLong, choose(video))
        assertEquals(0, video.looks)
    }

    @Test
    fun aThreeMinuteVideoTakesALimitedNumberOfLooks() {
        val video = GeneratedVideo(FrameLimits.USUAL.maxDurationMs)
        choose(video)
        assertTrue("Looked ${video.looks} times", video.looks <= 402)
    }

    @Test
    fun aVideoThatCantBeDecodedIsUnreadable() {
        assertEquals(FramesResult.Unreadable, choose(GeneratedVideo(2_000, decodes = false)))
        assertEquals(FramesResult.Unreadable, choose(GeneratedVideo(0)))
    }

    @Test
    fun aVideoThatWontOpenIsUnreadableAndNeverCrashes() {
        val frames = PhoneRecordingFrames { throw SecurityException("no permission") }
        assertEquals(FramesResult.Unreadable, runBlocking { frames.from(Uri.parse("content://test/video"), FrameLimits.USUAL) {} })
    }

    @Test
    fun cancellingStopsTheWorkAndClosesTheVideo() = runBlocking {
        lateinit var stop: () -> Unit
        val video = GeneratedVideo(FrameLimits.USUAL.maxDurationMs, onLook = { if (it >= 2_000) stop() })
        val job = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            PhoneRecordingFrames { video }.from(Uri.parse("content://test/video"), FrameLimits.USUAL) {}
        }
        stop = { job.cancel() }
        job.start()
        job.join()
        job.cancelAndJoin()
        assertTrue(video.closed)
        assertTrue("Looked ${video.looks} times", video.looks < 20)
    }

    @Test
    fun nothingIsWrittenToThePhone() {
        val app: Application = RuntimeEnvironment.getApplication()
        fun files(): Set<File> = listOfNotNull(app.dataDir, app.cacheDir, app.externalCacheDir)
            .flatMap { it.walkTopDown().filter(File::isFile) }.toSet()
        val before = files()
        runBlocking { PhoneRecordingFrames { GeneratedVideo(6_000, scroll = ::stopAndScroll) }.from(Uri.parse("content://test/video"), FrameLimits.USUAL) {} }
        assertEquals(before, files())
    }

    @Test
    fun requestsHoldTenPicturesAndCanRepeatTheLast() {
        val sizes = List(23) { 1_000 }
        assertEquals(listOf(10, 10, 3), requestsFor(sizes, repeatLast = false).map { it.size })
        val repeated = requestsFor(sizes, repeatLast = true)
        assertEquals(listOf(0..9, 9..18, 18..22).map { it.toList() }, repeated)
        assertEquals(emptyList<List<Int>>(), requestsFor(emptyList(), repeatLast = true))
    }

    @Test
    fun bigPicturesAreSplitToFitARequest() {
        val requests = requestsFor(List(6) { 4 * 1024 * 1024 }, repeatLast = true)
        assertTrue(requests.all { it.size <= 2 })
        assertEquals((0..5).toList(), requests.flatten().distinct())
    }

    @Test
    fun aFrameNeverPrintsAnythingButItsSize() {
        val frame = (choose(GeneratedVideo(1_000)) as FramesResult.Found).frames.single()
        assertFalse("ByteArray" in frame.toString())
    }
}
