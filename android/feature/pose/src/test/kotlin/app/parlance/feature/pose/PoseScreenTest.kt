package app.parlance.feature.pose

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.parlance.core.designsystem.theme.ParlanceTheme
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. No personal content or live services. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PoseScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun cover() = exercise(false)

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun sideways() = exercise(true)

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun unfolded() = exercise(true)

    private fun exercise(wide: Boolean) {
        val model = PoseViewModel(compose.activity.applicationContext)
        var requested = false
        var fold by androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            ParlanceTheme { PoseContent(model, {}, false, { requested = true }, fold, null) }
        }
        compose.onNodeWithTag(if (wide) "wide" else "single").assertIsDisplayed()
        assertFalse(requested)
        compose.onNodeWithText("Open camera").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(requested)
        compose.runOnIdle {
            model.timer = 10
            model.notice = R.string.pose_denied
            fold = true
        }
        compose.onNodeWithTag("tabletop").assertIsDisplayed()
        compose.onNodeWithText("Camera access is off.", substring = true).performScrollTo().assertIsDisplayed()
        assertEquals(10, model.timer)
        assertFalse(model.automatic)
        assertFalse(model.spoken)
    }

    @Test
    fun burstIsReviewedIndividuallyAndNeverSavedOnCapture() {
        val model = PoseViewModel(compose.activity.applicationContext)
        val main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        var taken = 0
        val capture: suspend () -> Bitmap = {
            taken++
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        }
        model.burst = true
        model.start(capture)
        assertEquals(3, model.countdown)
        main.idleFor(java.time.Duration.ofSeconds(2))
        assertEquals(0, taken)
        main.idleFor(java.time.Duration.ofSeconds(3))
        assertEquals(3, taken)
        assertNull(model.countdown)
        compose.setContent { ParlanceTheme { PoseContent(model, {}, false, {}, false, null) } }
        compose.onNodeWithText("3 to review").assertExists()
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.onNodeWithText("2 to review").assertExists()
        assertEquals(2, model.pictures.size)
    }

    @Test
    fun timedSeriesCanBeStoppedAndNeverRearms() {
        val model = PoseViewModel(compose.activity.applicationContext)
        val main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        model.start({ Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888) }, timedSeries = true)
        main.idleFor(java.time.Duration.ofMillis(3100))
        assertEquals(1, model.pictures.size)
        model.stop()
        main.idleFor(java.time.Duration.ofSeconds(12))
        assertEquals(1, model.pictures.size)
        assertFalse(model.automatic)
        assertNull(model.countdown)
        model.discard()
        assertTrue(model.pictures.isEmpty())
    }
}
