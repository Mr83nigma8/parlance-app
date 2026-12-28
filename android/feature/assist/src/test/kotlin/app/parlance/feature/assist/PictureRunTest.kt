package app.parlance.feature.assist

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The bubble's pictures from his first tap to his second. The camera and what keeps the pictures are
 * stand-ins, and the clock is the main looper's. Real screenshots are Awaiting physical-device
 * verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PictureRunTest {

    private class TestCamera : ScreenCamera {
        var answer: () -> Shot? = { Shot.Taken(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)) }
        var asked = 0
        private var late: ((Shot) -> Unit)? = null
        override var seesOverlays = false

        override fun take(onShot: (Shot) -> Unit) {
            asked++
            val shot = answer()
            if (shot == null) late = onShot else onShot(shot)
        }

        fun answerNow(shot: Shot) = late!!(shot)
    }

    private class TestStack(private val room: Int = 30) : PictureStack {
        var cancelled = false
        var finished = 0
        override var count = 0
        override val isFull: Boolean get() = count >= room

        override fun add(picture: Bitmap) {
            if (!cancelled) count++
        }

        override fun finish(): Boolean {
            finished++
            return count > 0
        }

        override fun cancel() {
            cancelled = true
        }
    }

    private val heard = mutableListOf<String>()
    private val listener = object : PictureRun.Listener {
        override fun onStarted(quietly: Boolean) {
            heard += if (quietly) "started quietly" else "started"
        }

        override fun onCount(count: Int) {
            heard += "$count"
        }

        override fun onEnough() {
            heard += "enough"
        }

        override fun onFailed(why: Shot) {
            heard += "failed $why"
        }

        override fun onForgotten() {
            heard += "forgotten"
        }
    }

    private val camera = TestCamera()

    private fun run(stack: TestStack) = PictureRun(camera, stack, listener, worker = { it.run() })

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun itTakesPicturesFromOneTapToTheNext() {
        val stack = TestStack()
        val run = run(stack)
        run.start()
        pass(0)
        assertEquals(listOf("started", "1"), heard)
        pass(3 * PictureRun.EVERY_MS)
        assertEquals(4, stack.count)

        val opened = mutableListOf<Boolean>()
        run.finish { opened += it }
        pass(60_000)

        assertEquals(listOf(true), opened)
        assertEquals("Nothing is pictured after his second tap", 4, camera.asked)
        assertEquals(1, stack.finished)
    }

    @Test
    fun theOneBeingTakenWhenHeTapsDoneStillCounts() {
        camera.answer = { null }
        val stack = TestStack()
        val run = run(stack)
        run.start()
        val opened = mutableListOf<Boolean>()
        run.finish { opened += it }
        pass(50)
        assertTrue(opened.isEmpty())

        camera.answerNow(Shot.Taken(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)))
        pass(0)
        assertEquals(listOf(true), opened)
        assertEquals(1, stack.count)
    }

    @Test
    fun itStopsWhenNoMoreFitOrAfterThreeMinutes() {
        run(TestStack(room = 3)).start()
        pass(60_000)
        assertEquals(listOf("started", "1", "2", "3", "enough"), heard)
        assertEquals(3, camera.asked)

        heard.clear()
        val long = TestStack(room = 10_000)
        run(long).start()
        pass(PictureRun.LONGEST_MS + 60_000)
        assertEquals("enough", heard.last())
        assertTrue("${long.count}", long.count <= PictureRun.LONGEST_MS / PictureRun.EVERY_MS + 1)
        assertFalse(long.cancelled)

        pass(PictureRun.FORGOTTEN_MS)
        assertEquals("He never came back", "forgotten", heard.last())
        assertTrue(long.cancelled)
    }

    @Test
    fun anotherAppInFrontIsNeverPicturedAndItGoesOnAfterward() {
        var elsewhere = false
        camera.answer = { if (elsewhere) Shot.NotNow else Shot.Taken(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)) }
        val stack = TestStack()
        run(stack).start()
        pass(0)
        elsewhere = true
        pass(5_000)
        assertEquals(1, stack.count)
        elsewhere = false
        pass(PictureRun.EVERY_MS)
        assertEquals(2, stack.count)
    }

    @Test
    fun whenPicturesCantWorkItSaysWhyAtOnce() {
        for (why in listOf(Shot.Protected, Shot.NotAllowed)) {
            heard.clear()
            camera.answer = { why }
            val stack = TestStack()
            run(stack).start()
            pass(10_000)
            assertEquals(listOf("failed $why"), heard)
            assertTrue(stack.cancelled)
        }
        heard.clear()
        camera.asked = 0
        camera.answer = { Shot.Failed }
        run(TestStack()).start()
        pass(10_000)
        assertEquals(listOf("failed ${Shot.Failed}"), heard)
        assertEquals("After a few tries", PictureRun.MOST_FAILURES, camera.asked)
    }

    @Test
    fun onePageThatCantBePicturedDoesntEndIt() {
        var protected = false
        camera.answer = { if (protected) Shot.Protected else Shot.Taken(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)) }
        val stack = TestStack()
        run(stack).start()
        pass(0)
        protected = true
        pass(20_000)
        protected = false
        pass(PictureRun.EVERY_MS)
        assertEquals(2, stack.count)
        assertFalse(heard.any { it.startsWith("failed") })
    }

    @Test
    fun aPictureThatNeverComesDoesntStopTheNext() {
        camera.answer = { null }
        val stack = TestStack()
        run(stack).start()
        camera.answer = { Shot.Taken(Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)) }
        pass(PictureRun.NO_ANSWER_MS + PictureRun.EVERY_MS)
        assertTrue(stack.count >= 1)
        val asked = camera.asked
        camera.answerNow(Shot.NotNow)
        pass(PictureRun.EVERY_MS)
        assertEquals("A late answer doesn't start a second round", asked + 1, camera.asked)
    }

    @Test
    fun cancellingForgetsThePictures() {
        val stack = TestStack()
        val run = run(stack)
        run.start()
        pass(1_000)
        run.cancel()
        val asked = camera.asked
        pass(60_000)
        assertTrue(stack.cancelled)
        assertEquals(asked, camera.asked)
        assertEquals(0, stack.finished)
    }

    @Test
    fun aMessageOverTheAppIsLeftOutWhenItWouldBeInThePictures() {
        camera.seesOverlays = true
        run(TestStack()).start()
        pass(0)
        assertEquals("started quietly", heard.first())
    }

    @Test
    fun missingPartsAreNoticed() {
        fun picture(draw: (Canvas) -> Unit) = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
        val ink = Paint().apply { color = Color.WHITE }
        val dark = picture { canvas ->
            canvas.drawColor(Color.BLACK)
            for (line in 0 until 20) canvas.drawRect(20f, 40f * line, 300f, 40f * line + 24, ink)
        }
        assertFalse("A dark app is fine", AccessibilityCamera.hasHoles(dark))
        assertTrue("A page drawn on its own surface is see-through", AccessibilityCamera.hasHoles(picture { it.drawRect(0f, 0f, 400f, 200f, ink) }))
        assertTrue("An app that doesn't allow pictures is black", AccessibilityCamera.hasHoles(picture { it.drawColor(Color.BLACK) }))
        assertFalse(AccessibilityCamera.hasHoles(picture { it.drawColor(Color.WHITE) }))
    }
}
