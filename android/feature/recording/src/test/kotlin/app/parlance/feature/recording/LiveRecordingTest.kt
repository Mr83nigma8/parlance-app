package app.parlance.feature.recording

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import app.parlance.core.common.ChatSource
import app.parlance.core.common.Handoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bubble's pictures on their way to the recording screen. TEST DATA: every screen is made of coloured blocks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveRecordingTest {

    private var now = 0L
    private val live = LiveRecording(Handoff { now })
    private val source = ChatSource("com.android.chrome", site = "sdc.com")

    /** A page four screens tall, and the part of it that shows [at] rows down. */
    private val page = madeUpScreen(seed = 1, width = 1_080, height = 9_600)

    private fun screen(at: Int): Bitmap = Bitmap.createBitmap(1_080, 2_400, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(page, 0f, -at.toFloat(), null) }

    @Test
    fun aScrollBecomesAFewPicturesInOrder() {
        val stack = live.begin(source)
        for (at in 7_200 downTo 0 step 300) stack.add(screen(at))
        assertTrue("${stack.count} pictures", stack.count in 4..7)
        assertNull("Nothing is handed over before he's done", live.take())

        assertTrue(stack.finish())

        val pictures = live.take()!!
        assertEquals(source, pictures.source)
        assertTrue(pictures.frames.none { it.gapBefore })
        // Small enough for Gemini, and still easy to read.
        val first = BitmapFactory.decodeByteArray(pictures.frames.first().picture.bytes, 0, pictures.frames.first().picture.bytes.size)
        assertEquals(1_080 to 2_400, first.width to first.height)
        assertEquals(270 to 600, pictures.frames.first().thumbnail.let { it.width to it.height })
        assertNull("They're handed over once", live.take())
    }

    @Test
    fun aTallerScreenIsMadeToFit() {
        val stack = live.begin(source)
        stack.add(madeUpScreen(seed = 2, width = 1_080, height = 2_520))
        stack.finish()
        val picture = live.take()!!.frames.single().picture
        val size = BitmapFactory.decodeByteArray(picture.bytes, 0, picture.bytes.size)
        assertEquals(2_400, size.height)
        assertEquals(1_029, size.width)
    }

    @Test
    fun picturesAreForgottenWhenHeCancelsOrNeverComes() {
        val cancelled = live.begin(source)
        val given = screen(0)
        cancelled.add(given)
        cancelled.cancel()
        assertFalse(cancelled.finish())
        val late = screen(300)
        cancelled.add(late)
        assertTrue("A late picture is let go of", late.isRecycled && given.isRecycled)
        assertNull(live.take())

        val left = live.begin(source)
        left.add(screen(0))
        left.finish()
        now += 10 * 60 * 1000L + 1
        assertNull(live.take())
        assertFalse(live.begin(source).finish())
    }

    @Test
    fun nothingPrintsTheAppOrThePictures() {
        val stack = live.begin(source)
        stack.add(screen(0))
        val before = stack.toString()
        stack.finish()
        assertEquals("LiveStack(1)", before)
        assertFalse("sdc" in live.toString() || "chrome" in live.toString())
        assertEquals("LivePictures(1)", live.take().toString())
    }
}
