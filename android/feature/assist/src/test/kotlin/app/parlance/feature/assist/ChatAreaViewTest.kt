package app.parlance.feature.assist

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The chat-area frame's view (issue #61) on Android 17 (Robolectric), at the Galaxy Z Fold8's cover
 * and inner screen sizes: big handles that resize it, a frame that stays on screen and never gets too
 * small, buttons that move out of its way, and every touch kept from the app underneath.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ChatAreaViewTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val tapped = mutableListOf<String>()
    private var touches = 0
    private val actions = object : ChatAreaView.Actions {
        override fun onDone() {
            tapped += "done"
        }

        override fun onWholeScreen() {
            tapped += "whole screen"
        }

        override fun onCancel() {
            tapped += "cancel"
        }

        override fun onTouched() {
            touches++
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()

    private fun screen(): Box {
        val metrics = context.resources.displayMetrics
        return Box(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    /** The screen minus a made-up status bar and navigation bar. */
    private fun area(screen: Box) = Box(0, dp(40), screen.right, screen.bottom - dp(24))

    private fun show(frame: Box): ChatAreaView {
        val screen = screen()
        val view = ChatAreaView(context, actions)
        view.place(screen, area(screen), frame)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(screen.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(screen.height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, screen.width, screen.height)
        return view
    }

    private fun touch(view: View, action: Int, x: Int, y: Int, at: Long): Boolean =
        view.dispatchTouchEvent(MotionEvent.obtain(at, at, action, x.toFloat(), y.toFloat(), 0))

    private fun drag(view: View, fromX: Int, fromY: Int, dx: Int, dy: Int) {
        val start = SystemClock.uptimeMillis()
        touch(view, MotionEvent.ACTION_DOWN, fromX, fromY, start)
        touch(view, MotionEvent.ACTION_MOVE, fromX + dx / 2, fromY + dy / 2, start + 50)
        touch(view, MotionEvent.ACTION_MOVE, fromX + dx, fromY + dy, start + 100)
        touch(view, MotionEvent.ACTION_UP, fromX + dx, fromY + dy, start + 120)
    }

    private fun theHandlesResizeAndTheFrameStaysOnScreen() {
        val screen = screen()
        val area = area(screen)
        val start = Box(dp(40), dp(160), screen.width - dp(40), dp(460))
        val view = show(start)
        assertTrue("A handle is a big target: ${view.reach} px", view.reach * 2 >= dp(48))

        // Grab the bottom-right handle a little off its middle and drag it up and to the left.
        val dx = -dp(100)
        val dy = -dp(80)
        drag(view, start.right - dp(20), start.bottom + dp(20), dx, dy)
        assertEquals(Box(start.left, start.top, start.right + dx, start.bottom + dy), view.frame)

        // Past the opposite corner, it stops at the smallest size.
        drag(view, view.frame.right, view.frame.bottom, -screen.width, -screen.height)
        assertEquals(view.minSize, view.frame.width)
        assertEquals(view.minSize, view.frame.height)

        // Dragged from its middle far down, it stops at the navigation bar, and the buttons go to the top.
        assertFalse(view.barOnTop)
        drag(view, view.frame.centerX, view.frame.centerY, 0, screen.height)
        assertEquals(area.bottom, view.frame.bottom)
        assertTrue(view.barOnTop)
        assertTrue("The buttons fit the screen", view.bar.measuredWidth <= screen.width)
    }

    @Test
    @Config(qualifiers = COVER)
    fun onTheCoverScreenTheHandlesResizeTheFrame() {
        theHandlesResizeAndTheFrameStaysOnScreen()
    }

    @Test
    @Config(qualifiers = INNER)
    fun onTheInnerScreenTheHandlesResizeTheFrame() {
        theHandlesResizeAndTheFrameStaysOnScreen()
    }

    @Test
    @Config(qualifiers = COVER)
    fun everyTouchStaysWithTheFrameAndATapOutsideChangesNothing() {
        val screen = screen()
        val start = Box(dp(40), dp(200), screen.width - dp(40), dp(500))
        val view = show(start)

        val now = SystemClock.uptimeMillis()
        assertTrue(touch(view, MotionEvent.ACTION_DOWN, screen.width / 2, dp(100), now))
        assertTrue(touch(view, MotionEvent.ACTION_UP, screen.width / 2, dp(100), now + 30))

        assertEquals(start, view.frame)
        assertEquals(2, touches)
    }

    @Test
    @Config(qualifiers = COVER)
    fun theButtonsSayWhatToDo() {
        val view = show(Box(dp(40), dp(200), screen().width - dp(40), dp(500)))

        view.doneButton.performClick()
        view.wholeScreenButton.performClick()
        view.cancelButton.performClick()

        assertEquals(listOf("done", "whole screen", "cancel"), tapped)
        assertTrue("A button is a big target", view.doneButton.minHeight >= dp(48))
    }

    private companion object {
        const val COVER = "w475dp-h751dp-420dpi"
        const val INNER = "w739dp-h979dp-400dpi"
    }
}
