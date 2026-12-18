package app.parlance.feature.keyboard

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.parlance.core.common.ReplyHandoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Parlance Keyboard's panel on the Galaxy Z Fold8's screens, on Android 17 (SDK 37) with
 * Robolectric. The qualifiers are the screens' sizes in dp (issue #28): the cover screen about
 * 475 dp wide, the inner screen 739 to 979 dp wide, each upright and sideways. Native graphics
 * measure text with real fonts, so a clipped or cut-off line fails the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardPanelLayoutTest {

    private val everyState: List<PanelState> = listOf(
        PanelState.Ready(SHORT_REPLY),
        PanelState.Ready(LONG_REPLY),
        PanelState.Ready(LONG_REPLY, notTaken = true),
        PanelState.Inserted,
        PanelState.NoReply,
    ) + BlockReason.entries.map { PanelState.Refused(it) }

    @Test
    @Config(qualifiers = COVER)
    fun everyStateFitsTheCoverScreen() = assertEveryStateFits()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun everyStateFitsTheCoverScreenSideways() = assertEveryStateFits()

    @Test
    @Config(qualifiers = INNER)
    fun everyStateFitsTheInnerScreen() = assertEveryStateFits()

    @Test
    @Config(qualifiers = INNER_SIDEWAYS)
    fun everyStateFitsTheInnerScreenSideways() = assertEveryStateFits()

    @Test
    @Config(qualifiers = COVER)
    fun eachRefusalIsOneLineOnTheCoverScreen() {
        BlockReason.entries.forEach { reason ->
            val root = laidOut(panelShowing(PanelState.Refused(reason)))
            assertEquals("$reason takes one line", 1, root.findViewById<TextView>(R.id.keyboard_message).lineCount)
        }
    }

    @Test
    @Config(qualifiers = COVER)
    fun foldingAndUnfoldingRebuildsThePanelForTheNewScreenWithTheSameReply() {
        val handoff = ReplyHandoff().apply { offer(LONG_REPLY) }
        val session = KeyboardSession(handoff, FakeInputTarget(), KeyboardReturn(FakeSwitcher(), FakeScheduler()))

        listOf(COVER, INNER_SIDEWAYS, COVER_SIDEWAYS, INNER).forEach { screen ->
            // Android rebuilds a keyboard's panel when the screen changes (method.xml declares no
            // configChanges), so the session builds it again with the new screen's resources.
            RuntimeEnvironment.setQualifiers(screen)
            val root = laidOut(session.createView(inflater()).also { session.startView() })

            assertEquals(screen, screenWidthPx(), root.width)
            assertEquals(screen, LONG_REPLY, root.findViewById<TextView>(R.id.keyboard_reply).text.toString())
            assertFits(root, screen)
        }
        val tallScreenLines = context().resources.getInteger(R.integer.keyboard_reply_max_lines)
        RuntimeEnvironment.setQualifiers(COVER_SIDEWAYS)
        assertTrue(context().resources.getInteger(R.integer.keyboard_reply_max_lines) < tallScreenLines)
    }

    private fun assertEveryStateFits() {
        everyState.forEach { state ->
            val root = laidOut(panelShowing(state))
            assertFits(root, state.toString())
        }
    }

    /** Nothing cut off: the panel fills the width, keeps to half the screen, and no text is clipped. */
    private fun assertFits(root: View, what: String) {
        val screenWidth = screenWidthPx()
        val screenHeight = context().resources.displayMetrics.heightPixels
        val maxColumn = context().resources.getDimensionPixelSize(R.dimen.keyboard_panel_max_width)
        assertEquals(what, screenWidth, root.width)
        assertTrue("$what: ${root.height} px is more than half of $screenHeight px", root.height * 2 <= screenHeight)

        val column = root.findViewById<View>(R.id.keyboard_column)
        assertEquals(what, minOf(screenWidth, maxColumn), column.width)
        assertEquals("$what: the column is centered", (screenWidth - column.width) / 2, column.left)

        root.textViews().filter { it.visibility == View.VISIBLE }.forEach { view ->
            val name = "$what: ${view.resources.getResourceEntryName(view.id)}"
            val layout = view.layout
            assertTrue("$name has no text layout", layout != null && view.text.isNotEmpty())
            val left = view.offsetIn(root) { it.left }
            val top = view.offsetIn(root) { it.top }
            assertTrue("$name sticks out sideways", left >= 0 && left + view.width <= root.width)
            assertTrue("$name sticks out at the top or bottom", top >= 0 && top + view.height <= root.height)
            val textWidth = view.width - view.totalPaddingLeft - view.totalPaddingRight
            for (line in 0 until layout.lineCount) {
                assertEquals("$name: line $line is cut short", 0, layout.getEllipsisCount(line))
                // getLineMax leaves out the space a line breaks after, which may hang past the edge unseen.
                assertTrue("$name: line $line is too wide", layout.getLineMax(line) <= textWidth + 1f)
            }
            val textHeight = view.height - view.extendedPaddingTop - view.extendedPaddingBottom
            if (view.id == R.id.keyboard_reply) {
                // A long reply scrolls inside its box instead of making the keyboard taller.
                assertTrue("$name can't scroll to its end", layout.height <= textHeight + 1 || view.canScrollVertically(1))
                if (layout.lineCount > view.maxLines) {
                    assertTrue("$name shows more than ${view.maxLines} lines", textHeight <= layout.getLineTop(view.maxLines) + 1)
                }
            } else {
                assertTrue("$name is cut off at the bottom", layout.height <= textHeight + 1)
            }
        }
    }

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    private fun screenWidthPx(): Int = context().resources.displayMetrics.widthPixels

    private fun inflater(): LayoutInflater =
        LayoutInflater.from(ContextThemeWrapper(context(), android.R.style.Theme_DeviceDefault_InputMethod))

    private fun panelShowing(state: PanelState): View {
        val panel = KeyboardPanel.inflate(inflater(), onInsert = {}, onBack = {})
        panel.show(state)
        return panel.root
    }

    /** Measures and lays out [root] as Android does a keyboard's panel: full width, as tall as it needs. */
    private fun laidOut(root: View): View {
        val metrics = context().resources.displayMetrics
        root.measure(
            MeasureSpec.makeMeasureSpec(metrics.widthPixels, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(metrics.heightPixels, MeasureSpec.AT_MOST),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        return root
    }

    private fun View.textViews(): List<TextView> = when (this) {
        is TextView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).textViews() }
        else -> emptyList()
    }

    /** This view's [edge] position inside [root], adding up its parents' positions. */
    private fun View.offsetIn(root: View, edge: (View) -> Int): Int {
        var offset = 0
        var view: View = this
        while (view !== root) {
            offset += edge(view)
            view = view.parent as View
        }
        return offset
    }

    private companion object {
        const val COVER = "w475dp-h751dp"
        const val COVER_SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
        const val INNER_SIDEWAYS = "w979dp-h739dp"

        const val SHORT_REPLY = "Friday at 7 works for me!"

        /** As long as a suggestion can be (500 characters, the response checks' limit). */
        val LONG_REPLY = ("Honestly, Friday sounds perfect. I know a little taco place near the river that does " +
            "the best fish tacos in town, and they have a patio with fairy lights. ").repeat(4).take(500)
    }
}
