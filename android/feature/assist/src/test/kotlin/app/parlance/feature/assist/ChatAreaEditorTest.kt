package app.parlance.feature.assist

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import app.parlance.core.common.ChatSource
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The chat-area frame's window (issue #61) on Android 17 (Robolectric), with a stand-in for the
 * window manager: it covers the screen while it's up, Done and Whole screen remember the frame for
 * the app or website on that screen, and nothing is left over the app once it's done, cancelled or
 * forgotten. Every website here is invented.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp-420dpi")
class ChatAreaEditorTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val source = ChatSource("com.android.chrome", "nightowl-social.example")
    private val host = RecordingHost()
    private val events = mutableListOf<String>()
    private var doneFrame: Box? = null
    private val listener = object : ChatAreaEditor.Listener {
        override fun onDone(frame: Box) {
            events += "done"
            doneFrame = frame
        }

        override fun onCancel() {
            events += "cancel"
        }
    }

    /** The Fold8's cover screen, with made-up bars. */
    private val cover = ScreenInfo(Box(0, 0, 1248, 1972), Box(0, 110, 1248, 1909), ScreenKind(inner = false, landscape = false))
    private val inner = ScreenInfo(Box(0, 0, 1848, 2448), Box(0, 100, 1848, 2385), ScreenKind(inner = true, landscape = false))
    private val conversation = Box(0, 300, 1248, 1700)

    @Before
    fun startWithNoFrames() {
        context.getSharedPreferences(ChatFrameStore.FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun closeAnyFrame() {
        if (ChatAreaEditor.isShowing) ChatAreaEditor.cancel()
    }

    private fun open(screen: ScreenInfo = cover, found: Box? = conversation): Boolean =
        ChatAreaEditor.open(context, host, source, found, listener) { screen }

    private val view: ChatAreaView get() = host.views.single() as ChatAreaView

    private fun stored(screen: ScreenInfo = cover): FrameRect? = ChatFrameStore.frame(context, FrameKey.of(source, screen.kind))

    @Test
    fun theFrameCoversTheScreenTakesTouchesAndNeverTakesTheKeyboard() {
        assertTrue(open())

        val params = host.params.single()
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, params.type)
        assertEquals(1248, params.width)
        assertEquals(1972, params.height)
        assertTrue(params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertEquals(0, params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        assertEquals("It starts where Parlance found the chat", conversation, view.frame)
        assertTrue(ChatAreaEditor.isShowing)
    }

    @Test
    fun doneRemembersTheFrameAndLeavesNothingOverTheApp() {
        open()

        view.doneButton.performClick()

        assertTrue("Nothing is left over the app", host.views.isEmpty())
        assertFalse(ChatAreaEditor.isShowing)
        assertEquals(listOf("done"), events)
        assertEquals(conversation, doneFrame)
        assertEquals(conversation, stored()!!.toBox(cover.bounds))
        // The next time, the remembered frame is where it starts.
        open(found = null)
        assertEquals(conversation, view.frame)
    }

    @Test
    fun wholeScreenRemembersTheUsableScreen() {
        open()

        view.wholeScreenButton.performClick()

        assertTrue(host.views.isEmpty())
        assertEquals(cover.safeArea, doneFrame)
        assertEquals(cover.safeArea, stored()!!.toBox(cover.bounds))
    }

    @Test
    fun cancelRemembersNothing() {
        open()

        view.cancelButton.performClick()

        assertTrue(host.views.isEmpty())
        assertEquals(listOf("cancel"), events)
        assertNull(stored())
    }

    /** It lay over Parlance's own home screen (2026-12-28). */
    @Test
    fun openingParlanceItselfPutsTheFrameAway() {
        try {
            open()
            BubbleController.setParlanceInFront(true)
            assertFalse(ChatAreaEditor.isShowing)
            assertNull("Nothing is remembered", stored())

            // Adjust chat area opens the frame while Parlance is still closing.
            open()
            BubbleController.setParlanceInFront(true)
            assertTrue(ChatAreaEditor.isShowing)
        } finally {
            BubbleController.setParlanceInFront(false)
        }
    }

    @Test
    fun aForgottenFrameClosesByItselfAfterThreeMinutesWithoutATouch() {
        open()
        val looper = shadowOf(Looper.getMainLooper())

        looper.idleFor(Duration.ofMillis(ChatAreaEditor.IDLE_LIMIT_MS - 1_000))
        assertTrue(ChatAreaEditor.isShowing)
        // A touch starts the wait again.
        val now = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 600f, 1800f, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(now, now + 20, MotionEvent.ACTION_UP, 600f, 1800f, 0))
        looper.idleFor(Duration.ofMillis(ChatAreaEditor.IDLE_LIMIT_MS - 1_000))
        assertTrue(ChatAreaEditor.isShowing)

        looper.idleFor(Duration.ofMillis(2_000))

        assertFalse(ChatAreaEditor.isShowing)
        assertTrue(host.views.isEmpty())
        assertEquals(listOf("cancel"), events)
        assertNull(stored())
    }

    @Test
    fun eachScreenHasItsOwnFrame() {
        ChatFrameStore.remember(context, FrameKey.of(source, cover.kind), FrameRect.of(conversation, cover.bounds)!!)

        open(screen = inner, found = null)

        assertEquals(ChatFrameGeometry.startingFrame(inner.safeArea, null, view.minSize), view.frame)
        assertEquals(1848, host.params.single().width)
    }

    @Test
    fun onlyOneFrameShowsAtATimeAndARefusedWindowLeavesNoneBehind() {
        open()
        assertFalse(open())
        assertEquals(1, host.views.size)
        ChatAreaEditor.cancel()

        host.accepts = false
        assertFalse(open())
        assertFalse(ChatAreaEditor.isShowing)
    }
}

/** TEST FAKE: records the overlay windows instead of adding them to the screen. */
private class RecordingHost : OverlayHost {
    val views = mutableListOf<View>()
    val params = mutableListOf<WindowManager.LayoutParams>()
    var accepts = true

    override fun add(view: View, params: WindowManager.LayoutParams): Boolean {
        if (!accepts) return false
        views += view
        this.params += params
        return true
    }

    override fun update(view: View, params: WindowManager.LayoutParams) = Unit

    override fun remove(view: View) {
        val index = views.indexOf(view)
        if (index >= 0) {
            views.removeAt(index)
            params.removeAt(index)
        }
    }
}
