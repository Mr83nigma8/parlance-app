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

    private fun choose(video: VideoSource) = runBlocking { FrameChooser.choose(video, FrameLimits.USUAL, {}) }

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
        val frames = PhoneRecordingFrames(openFast = { throw SecurityException("no permission") })
        assertEquals(FramesResult.Unreadable, runBlocking { frames.from(Uri.parse("content://test/video"), FrameLimits.USUAL) {} })
    }

    @Test
    fun cancellingStopsTheWorkAndClosesTheVideo() = runBlocking {
        lateinit var stop: () -> Unit
        val video = GeneratedVideo(FrameLimits.USUAL.maxDurationMs, onLook = { if (it >= 2_000) stop() })
        val job = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            PhoneRecordingFrames(openFast = { video }).from(Uri.parse("content://test/video"), FrameLimits.USUAL) {}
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
        runBlocking { PhoneRecordingFrames(openFast = { GeneratedVideo(6_000, scroll = ::stopAndScroll) }).from(Uri.parse("content://test/video"), FrameLimits.USUAL) {} }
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

    @Test
    fun wholeConversationUsesCompactRgb565ThumbnailsAndRecyclesDecodedFrames() {
        val returned = ArrayList<Bitmap>()
        val source = object : VideoSource {
            override val durationMs = 11_000L
            override val width = 1_080
            override val height = 2_400
            private val page = Bitmap.createBitmap(540, 4_000, Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = Canvas(bitmap)
                val paint = Paint()
                val random = Random(209)
                for (y in 0 until 4_000 step 30) for (x in 0 until 540 step 45) {
                    paint.color = if (random.nextBoolean()) Color.BLACK else Color.WHITE
                    canvas.drawRect(x.toFloat(), y.toFloat(), x + 45f, y + 30f, paint)
                }
            }

            override fun frameAt(timeMs: Long, width: Int, height: Int): Bitmap {
                val shown = Bitmap.createBitmap(page, 0, stopAndScroll(timeMs).coerceIn(0, 4_000 - 1_170), 540, 1_170)
                val scaled = Bitmap.createScaledBitmap(shown, width, height, true)
                if (scaled !== shown) shown.recycle()
                returned += scaled
                return scaled
            }

            override fun close() {
                if (!page.isRecycled) page.recycle()
            }
        }
        val result = runBlocking { FrameChooser.choose(source, FrameLimits.WHOLE_CONVERSATION, {}) } as FramesResult.Found
        source.close()

        assertTrue(result.frames.isNotEmpty())
        assertTrue("Expected all decoded frames recycled", returned.all { it.isRecycled })
        for (frame in result.frames) {
            assertEquals(180, frame.thumbnail.width)
            assertEquals(androidx.compose.ui.graphics.ImageBitmapConfig.Rgb565, frame.thumbnail.config)
            val picture = BitmapFactory.decodeByteArray(frame.picture.bytes, 0, frame.picture.bytes.size)
            assertTrue("Expected width <= 1080, got ${picture.width}", picture.width <= 1_080)
            assertTrue("Expected height <= 2400, got ${picture.height}", picture.height <= 2_400)
            picture.recycle()
        }
    }

    @Test
    fun fastSourcePicksMatchFallbackAndFallbackRunsOnFailure() {
        val fastRef = GeneratedVideo(durationMs = 11_000, scroll = ::stopAndScroll)
        val fallbackRef = GeneratedVideo(durationMs = 11_000, scroll = ::stopAndScroll)
        val fastResult = runBlocking { FrameChooser.choose(fastRef, FrameLimits.USUAL, {}) } as FramesResult.Found
        val fallbackResult = runBlocking { FrameChooser.choose(fallbackRef, FrameLimits.USUAL, {}) } as FramesResult.Found
        assertEquals(fastResult.frames.size, fallbackResult.frames.size)
        assertEquals(fastResult.frames.map { it.gapBefore }, fallbackResult.frames.map { it.gapBefore })

        var fallbackOpened = false
        val frames = PhoneRecordingFrames(
            openFast = { throw IllegalStateException("codec failed") },
            openFallback = {
                fallbackOpened = true
                GeneratedVideo(durationMs = 5_000)
            },
        )
        val recovered = runBlocking { frames.from(Uri.parse("content://test/video"), FrameLimits.USUAL) {} }
        assertTrue(fallbackOpened)
        assertTrue(recovered is FramesResult.Found)
    }

    @Test
    fun tooLongDoesNotTriggerFallback() {
        var fallbackOpened = false
        val frames = PhoneRecordingFrames(
            openFast = { GeneratedVideo(FrameLimits.USUAL.maxDurationMs + 1) },
            openFallback = {
                fallbackOpened = true
                GeneratedVideo(5_000)
            },
        )
        val result = runBlocking { frames.from(Uri.parse("content://test/video"), FrameLimits.USUAL) {} }
        assertEquals(FramesResult.TooLong, result)
        assertFalse(fallbackOpened)
    }

    @Test
    fun lowMemoryWarningReducesWorkAndHalvesKeptFrames() {
        val pressure = object : MemoryPressure {
            override var isLow: Boolean = false
            var closed = false
            override fun close() {
                closed = true
            }
        }
        val tallPage = Bitmap.createBitmap(540, 18_000, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            val paint = Paint()
            val random = Random(2090)
            for (y in 0 until 18_000 step 30) for (x in 0 until 540 step 45) {
                paint.color = if (random.nextBoolean()) Color.BLACK else Color.WHITE
                canvas.drawRect(x.toFloat(), y.toFloat(), x + 45f, y + 30f, paint)
            }
        }
        fun makeVideo(onLook: (Long) -> Unit = {}): VideoSource = object : VideoSource {
            override val durationMs = 60_000L
            override val width = 540
            override val height = 1_170
            var looks = 0
            override fun frameAt(timeMs: Long, width: Int, height: Int): Bitmap {
                looks++
                onLook(timeMs)
                val rounds = (timeMs / 3_000).toInt()
                val into = (timeMs % 3_000).toInt()
                val offset = (rounds * 800 + if (into < 2_000) 0 else (into - 2_000) * 800 / 1_000).coerceIn(0, 18_000 - 1_170)
                val shown = Bitmap.createBitmap(tallPage, 0, offset, 540, 1_170)
                val scaled = Bitmap.createScaledBitmap(shown, width, height, true)
                if (scaled !== shown) shown.recycle()
                return scaled
            }
            override fun close() = Unit
        }
        try {
            val normalLooks = intArrayOf(0)
            val normalVideo = makeVideo { normalLooks[0]++ }
            val normalResult = runBlocking {
                FrameChooser.choose(normalVideo, FrameLimits.USUAL, {})
            } as FramesResult.Found

            val lowMemLooks = intArrayOf(0)
            val lowMemVideo = makeVideo {
                lowMemLooks[0]++
                if (it >= 1_000) pressure.isLow = true
            }
            val lowMemResult = runBlocking {
                FrameChooser.choose(lowMemVideo, FrameLimits.USUAL, {}, pressure)
            } as FramesResult.Found

            assertTrue("Expected normal run > 15 frames, got ${normalResult.frames.size}", normalResult.frames.size > 15)
            assertTrue("Expected fewer looks under low memory (${lowMemLooks[0]} vs ${normalLooks[0]})", lowMemLooks[0] < normalLooks[0])
            assertTrue("Expected kept frames <= 15 under low memory, got ${lowMemResult.frames.size}", lowMemResult.frames.size <= 15)
            assertTrue("Expected extra leftOut under low memory", lowMemResult.leftOut > 0)
            pressure.close()
            assertTrue(pressure.closed)
        } finally {
            tallPage.recycle()
        }
    }

    @Test
    fun videoDeletedHalfwayReturnsUnreadableAndClosesSource() {
        var closed = false
        val source = object : VideoSource {
            override val durationMs = 10_000L
            override val width = 540
            override val height = 1_170
            var calls = 0
            override fun frameAt(timeMs: Long, width: Int, height: Int): Bitmap {
                calls++
                if (calls >= 4) throw java.io.IOException("TEST DATA video deleted halfway")
                return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            }
            override fun close() {
                closed = true
            }
        }
        val result = runBlocking { PhoneRecordingFrames(openFast = { source }).from(Uri.parse("content://test/deleted"), FrameLimits.USUAL) {} }
        assertEquals(FramesResult.Unreadable, result)
        assertTrue(closed)
    }

    @Test
    fun recordingSecondsLeftWaitsForSamplesAndElapsedTime() {
        assertEquals(null, recordingSecondsLeft(done = 4, total = 100, elapsedMs = 2_000L))
        assertEquals(null, recordingSecondsLeft(done = 10, total = 100, elapsedMs = 999L))
        assertEquals(null, recordingSecondsLeft(done = 100, total = 100, elapsedMs = 5_000L))
        assertEquals(18L, recordingSecondsLeft(done = 10, total = 100, elapsedMs = 2_000L))
        assertEquals(1L, recordingSecondsLeft(done = 99, total = 100, elapsedMs = 1_000L))
    }

    @Test
    fun cancelStopsWithinOneSecondAndNotifiesSource() = runBlocking {
        var cancelHintCalled = false
        var closed = false
        lateinit var cancelJob: () -> Unit
        val source = object : VideoSource {
            override val durationMs = FrameLimits.WHOLE_CONVERSATION.maxDurationMs
            override val width = 540
            override val height = 1_170
            override fun frameAt(timeMs: Long, width: Int, height: Int): Bitmap {
                if (timeMs >= 1_000L) cancelJob()
                return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            }
            override fun cancel() {
                cancelHintCalled = true
            }
            override fun close() {
                closed = true
            }
        }
        val started = System.nanoTime()
        val job = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            PhoneRecordingFrames(openFast = { source }).from(Uri.parse("content://test/slow"), FrameLimits.WHOLE_CONVERSATION) {}
        }
        cancelJob = { job.cancel() }
        job.start()
        job.join()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L
        assertTrue("Cancel took ${elapsedMs}ms", elapsedMs < 1_000L)
        assertTrue(cancelHintCalled)
        assertTrue(closed)
    }
}
