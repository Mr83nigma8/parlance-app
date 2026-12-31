package app.parlance

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Each feature opens from the welcome screen in the real app, with its real Hilt graph, and Back
 * returns. SQLCipher and the Keystore can't load on the JVM, so this checks that nothing crashes;
 * the features themselves are tested in their own modules.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp")
class HomeLinksTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun opensAndReturns(label: String) {
        composeRule.onNodeWithText(label).performScrollTo().performClick()
        composeRule.onNodeWithText("Get reply ideas").assertDoesNotExist()
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.onNodeWithText("Get reply ideas").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theDashboardOpens() = opensAndReturns("Dashboard")

    @Test
    fun photosOpen() = opensAndReturns("Photos")

    @Test
    fun dateIdeasOpen() = opensAndReturns("Date ideas")

    @Test
    fun aboutYouOpens() = opensAndReturns("About you")

    @Test
    fun yourStyleOpens() = opensAndReturns("Your style")

    @Test
    fun chatCheckOpens() = opensAndReturns("Chat check")

    @Test
    fun whatWorksOpens() = opensAndReturns("What works")

    @Test
    fun backupOpens() = opensAndReturns("Backup")

    @Test
    fun safeDateOpens() = opensAndReturns("Safe date")

    @Test
    fun thePhotoEditorOpens() = opensAndReturns("Photo editor")

    @Test
    fun theCameraOpens() = opensAndReturns("Camera")

    @Test
    fun setupOpens() = opensAndReturns("Setup")

    @Test
    fun helpOpens() = opensAndReturns("Help")

    @Test
    fun topicsOpen() = opensAndReturns("Things to talk about")

    @Test
    fun keepInTouchOpens() = opensAndReturns("Keep in touch")

    @Test
    fun planFinderOpens() = opensAndReturns("Plan finder")

    @Test
    fun faceOffOpens() = opensAndReturns("Photo face-off")

    @Test
    fun makeoverOpens() = opensAndReturns("Profile makeover")

    @Test
    fun keyboardRulesOpen() = opensAndReturns("Keyboard rules")
}
