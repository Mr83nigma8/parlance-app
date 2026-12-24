package app.parlance

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.parlance.feature.reply.ReplyScreenTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** All destinations reachable directly from home. TEST DATA. Rotate the cover and unfold
 * within the same activity, then fold back. Real unavailable-store paths on this JVM.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp")
class HomeFoldJourneyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun reply() = exercise("Get reply ideas", "Reply ideas")
    @Test fun people() = exercise("People")
    @Test fun settings() = exercise("Settings")
    @Test fun chatCheck() = exercise("Chat check")
    @Test fun voice() = exercise("Your style", "Your writing style")
    @Test fun topics() = exercise("Things to talk about")
    @Test fun keepInTouch() = exercise("Keep in touch")
    @Test fun dashboard() = exercise("Dashboard")
    @Test fun dates() = exercise("Date ideas", "X Dates")
    @Test fun plans() = exercise("Plan finder")
    @Test fun safeDate() = exercise("Safe date")
    @Test fun photos() = exercise("Photos")
    @Test fun studio() = exercise("Photo editor", "X Studio")
    @Test fun camera() = exercise("Camera", "X Pose")
    @Test fun faceOff() = exercise("Photo face-off")
    @Test fun makeover() = exercise("Profile makeover", "X Makeover")
    @Test fun insights() = exercise("What works", "X Insights")
    @Test fun setup() = exercise("Setup")
    @Test fun keyboardRules() = exercise("Keyboard rules")
    @Test fun backup() = exercise("Backup")
    @Test fun help() = exercise("Help")

    private fun exercise(label: String, title: String = label) {
        val activity = ui.activity
        val version = "Version " + BuildConfig.VERSION_NAME
        ui.onNodeWithText(version).assertExists()
        if (label == "Settings") {
            ui.onNodeWithContentDescription(label).performClick()
        } else {
            ui.onNodeWithText(label).performScrollTo().performClick()
        }
        if (label == "Get reply ideas") {
            ui.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput(TEST_MESSAGE)
        }
        fun stillOpen(width: Int, height: Int) {
            ui.waitForIdle()
            assertSame(activity, ui.activity)
            assertEquals(width, activity.resources.configuration.screenWidthDp)
            assertEquals(height, activity.resources.configuration.screenHeightDp)
            ui.onNodeWithText(version).assertDoesNotExist()
            ui.onAllNodesWithText(title)[0].assertExists()
            if (label == "Get reply ideas") {
                ui.onNodeWithTag(ReplyScreenTags.CONVERSATION).assert(hasText(TEST_MESSAGE, substring = true))
            }
        }
        stillOpen(475, 751)
        RuntimeEnvironment.setQualifiers("w751dp-h475dp")
        stillOpen(751, 475)
        RuntimeEnvironment.setQualifiers("w739dp-h979dp")
        stillOpen(739, 979)
        RuntimeEnvironment.setQualifiers("w475dp-h751dp")
        stillOpen(475, 751)

        ui.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        // Robolectric's scroll-to can loop after a configuration change. Check the restored
        // home semantics directly, including a second link so a matching title cannot pass.
        ui.onNodeWithText(version).assertExists()
        ui.onNodeWithText("Get reply ideas").assertExists()
        ui.onNodeWithText("People").assertExists()
        ui.runOnIdle { activity.checkJourneyPrivacy() }
    }
}
