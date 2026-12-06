package app.parlance

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.feature.reply.ReplyScreenTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The whole app with its real wiring (Hilt, navigation, the gateway client), on Android 17 with
 * Robolectric. This test build has no gateway address and no Firebase, so no request is ever sent.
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

    @Test
    fun withoutTheGatewayTheReplyScreenSaysAiIsNotConnected() {
        openReplyScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput("Them: Free on Friday?")

        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo()
            .assertTextEquals("AI isn't connected in this test build yet.")
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).assertDoesNotExist()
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
