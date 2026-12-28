package app.parlance

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import app.parlance.feature.assist.BubbleController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/** The bubble never covers Parlance's own buttons (2026-12-28), but shows where he turns it on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp")
class BubbleOutOfTheWayTest {
    @get:Rule
    val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun forget() = BubbleController.setParlanceInFront(false)

    @Test
    fun itHidesOverParlanceAndShowsInSettingsAndOverOtherApps() {
        ShadowSettings.setCanDrawOverlays(true)
        ui.runOnUiThread { BubbleController.show(ui.activity.applicationContext) }
        ui.waitForIdle()
        assertEquals("The home screen", true, BubbleController.isOutOfTheWay)

        ui.onNodeWithContentDescription("Settings").performClick()
        ui.waitForIdle()
        assertEquals("Settings, where its switch is", false, BubbleController.isOutOfTheWay)

        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("Get reply ideas").assertExists()
        assertEquals(true, BubbleController.isOutOfTheWay)

        ui.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        assertEquals("Another app is in front", false, BubbleController.isOutOfTheWay)
    }
}
