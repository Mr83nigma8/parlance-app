package app.parlance

import android.os.Looper
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Opens every button on the home screen and checks that the destination shows the matching heading
 * title and a Back arrow icon (issue #207), at all three Galaxy Z Fold8 window sizes.
 * TEST DATA only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class HomeButtonTitlesTest {
    @get:Rule
    val ui = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun coverEveryHomeButtonMatchesTitle() = exerciseAllHomeButtons()

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun sidewaysCoverEveryHomeButtonMatchesTitle() = exerciseAllHomeButtons()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun innerEveryHomeButtonMatchesTitle() = exerciseAllHomeButtons()

    private fun exerciseAllHomeButtons() {
        val version = "Version " + BuildConfig.VERSION_NAME
        for ((buttonLabel, expectedTitle) in HOME_BUTTONS) {
            ui.onNodeWithText(version).assertExists()
            if (buttonLabel == "Settings") {
                ui.onNodeWithContentDescription(buttonLabel).performClick()
            } else {
                ui.onNodeWithText(buttonLabel).performScrollTo().performClick()
            }
            ui.waitUntil(timeoutMillis = 5_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                ui.onAllNodes(hasText(expectedTitle) and isHeading()).fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNode(hasText(expectedTitle) and isHeading()).assertExists()
            ui.onNodeWithText("Back").assertDoesNotExist()
            ui.onNodeWithContentDescription("Back").assertExists().performClick()
            ui.waitUntil(timeoutMillis = 5_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                ui.onAllNodes(hasText(version)).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    private companion object {
        val HOME_BUTTONS: List<Pair<String, String>> = listOf(
            "Get reply ideas" to "Reply ideas",
            "People" to "People",
            "Settings" to "Settings",
            "Chat check" to "Chat check",
            "About you" to "About you",
            "Your style" to "Your style",
            "Things to talk about" to "Things to talk about",
            "Keep in touch" to "Keep in touch",
            "Dashboard" to "Dashboard",
            "Date ideas" to "Date ideas",
            "Plan finder" to "Plan finder",
            "Safe date" to "Safe date",
            "Photos" to "Photos",
            "Photo editor" to "Photo editor",
            "Camera" to "Camera",
            "Photo face-off" to "Photo face-off",
            "Profile makeover" to "Profile makeover",
            "What works" to "What works",
            "Setup" to "Setup",
            "Keyboard rules" to "Keyboard rules",
            "Backup" to "Backup",
            "Help" to "Help",
        )
    }
}
