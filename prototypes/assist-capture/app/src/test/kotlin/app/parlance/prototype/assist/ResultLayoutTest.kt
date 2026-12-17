package app.parlance.prototype.assist

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The result panel at the Galaxy Z Fold8's cover and inner screen sizes, in both orientations. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ResultLayoutTest {

    // Test data only: made-up chat lines, not anything read from a real screen.
    private val sampleTexts = listOf("How was the hike?", "10:42 PM", "Great, thanks for asking!")

    private fun publishSample(): Long {
        val id = ResultHolder.newId()
        ResultHolder.publish(
            CaptureResult(
                id,
                ReadMethod.ACCESSIBILITY,
                listOf(
                    ChatLine(sampleTexts[0], LineKind.MESSAGE, Sender.THEM),
                    ChatLine(sampleTexts[1], LineKind.LABEL, Sender.UNKNOWN),
                    ChatLine(sampleTexts[2], LineKind.MESSAGE, Sender.ME),
                ),
                sourcePackage = "com.example.chat",
                elapsedMillis = 120,
            ),
        )
        return id
    }

    private fun start(id: Long): ActivityController<ResultActivity> {
        val intent = Intent(RuntimeEnvironment.getApplication(), ResultActivity::class.java)
            .putExtra(ResultActivity.EXTRA_ID, id)
        val controller = Robolectric.buildActivity(ResultActivity::class.java, intent).setup()
        shadowOf(Looper.getMainLooper()).idle()
        return controller
    }

    private fun messageRows(activity: Activity) = activity.findViewById<LinearLayout>(R.id.lines).childCount

    private fun assertOneColumn(activity: Activity) {
        assertEquals("one_column", activity.findViewById<View>(R.id.root).tag)
        assertEquals(2, messageRows(activity))
        assertFitsWidth(activity)
    }

    private fun assertTwoPanes(activity: Activity) {
        assertEquals("two_panes", activity.findViewById<View>(R.id.root).tag)
        val conversation = activity.findViewById<View>(R.id.lines_scroll)
        val details = activity.findViewById<View>(R.id.details_scroll)
        assertTrue("both panes are laid out", conversation.width > 0 && details.width > 0)
        val conversationAt = IntArray(2).also { conversation.getLocationOnScreen(it) }
        val detailsAt = IntArray(2).also { details.getLocationOnScreen(it) }
        assertTrue("the panes sit side by side", conversationAt[0] + conversation.width <= detailsAt[0])
        assertTrue("the conversation gets the wider pane", conversation.width > details.width)
        assertEquals(2, messageRows(activity))
        assertFitsWidth(activity)
    }

    private fun assertFitsWidth(activity: Activity) {
        val screenWidth = activity.resources.displayMetrics.widthPixels
        val decor = activity.window.decorView
        assertTrue("laid out within the screen", decor.width in 1..screenWidth)
        assertInside(decor as ViewGroup, screenWidth)
    }

    private fun assertInside(group: ViewGroup, screenWidth: Int) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            val at = IntArray(2).also { child.getLocationOnScreen(it) }
            assertTrue("$child must fit across the screen", at[0] >= 0 && at[0] + child.width <= screenWidth)
            if (child is ViewGroup) assertInside(child, screenWidth)
        }
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun coverScreenShowsOneColumn() {
        assertOneColumn(start(publishSample()).get())
    }

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun coverScreenSidewaysShowsTwoPanes() {
        assertTwoPanes(start(publishSample()).get())
    }

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun innerScreenShowsTwoPanes() {
        assertTwoPanes(start(publishSample()).get())
    }

    @Test
    @Config(qualifiers = "w979dp-h739dp")
    fun innerScreenSidewaysShowsTwoPanes() {
        assertTwoPanes(start(publishSample()).get())
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun unfoldingAndFoldingKeepTheReadingAndClosingForgetsIt() {
        val id = publishSample()
        val controller = start(id)
        assertOneColumn(controller.get())

        RuntimeEnvironment.setQualifiers("w739dp-h979dp")
        controller.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        assertTwoPanes(controller.get())

        RuntimeEnvironment.setQualifiers("w475dp-h751dp")
        controller.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        assertOneColumn(controller.get())
        assertNotNull(ResultHolder.get(id))

        controller.get().finish()
        controller.pause().stop().destroy()
        assertNull(ResultHolder.get(id))
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun showsLeftOutTextOnlyWhenAsked() {
        val activity = start(publishSample()).get()
        activity.findViewById<CompoundButton>(R.id.show_left_out).isChecked = true
        assertEquals(3, messageRows(activity))
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun readTextNeverGoesIntoSavedState() {
        val controller = start(publishSample())
        controller.get().findViewById<CompoundButton>(R.id.show_left_out).isChecked = true
        val state = Bundle()
        controller.saveInstanceState(state)
        val parcel = Parcel.obtain()
        val bytes = try {
            parcel.writeBundle(state)
            parcel.marshall()
        } finally {
            parcel.recycle()
        }
        for (text in sampleTexts) {
            assertFalse("$text (UTF-8) in saved state", contains(bytes, text.toByteArray(Charsets.UTF_8)))
            assertFalse("$text (UTF-16) in saved state", contains(bytes, text.toByteArray(Charsets.UTF_16LE)))
        }
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean =
        (0..haystack.size - needle.size).any { start -> needle.indices.all { haystack[start + it] == needle[it] } }
}
