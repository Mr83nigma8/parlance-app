package app.parlance

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.feature.reply.ReplyScreenTags
import app.parlance.feature.settings.SettingsScreenTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The whole app with its real wiring (Hilt, navigation, the Gemini client, the encrypted key store
 * and the daily cap), on Android 17 with Robolectric. No key is saved, so no request is ever sent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReplyFlowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun openReplyScreen() {
        composeRule.onNodeWithText("Get reply ideas").performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).assertExists()
    }

    /** The key store answers from a background thread, so wait until [tag] is on the screen. */
    private fun waitFor(tag: String) {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun withoutAKeyTheReplyScreenSendsPeopleToSettings() {
        openReplyScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput("Them: Free on Friday?")

        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()

        waitFor(ReplyScreenTags.PROBLEM)
        composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo()
            .assertTextEquals("Add your Gemini API key in Settings to get reply ideas.")
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).assertDoesNotExist()

        composeRule.onNodeWithTag(ReplyScreenTags.OPEN_SETTINGS).performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("No key saved yet.").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(SettingsScreenTags.KEY_INPUT).assertExists()

        // Back from Settings returns to the conversation as it was.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertExists()
    }

    @Test
    fun theWelcomeScreensGearOpensSettings() {
        composeRule.onNodeWithTag(SettingsScreenTags.OPEN).performClick()

        waitFor(SettingsScreenTags.KEY_STATUS)
        composeRule.onNodeWithTag(SettingsScreenTags.KEY_STATUS).assertTextEquals("No key saved yet.")
        composeRule.onNodeWithTag(SettingsScreenTags.USAGE).performScrollTo().assertTextEquals("Used today: 0 of 50")

        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("Get reply ideas").assertIsDisplayed()
    }

    @Test
    fun leavingTheReplyScreenForgetsTheConversation() {
        openReplyScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput("Them: Free on Friday?")
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertExists()

        composeRule.onNodeWithContentDescription("Back").performClick()
        openReplyScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertDoesNotExist()
    }
}
