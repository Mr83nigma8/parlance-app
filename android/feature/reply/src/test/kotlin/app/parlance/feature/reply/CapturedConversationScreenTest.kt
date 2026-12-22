package app.parlance.feature.reply

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A chat read from the screen with Parlance's bubble (issue #47), on the Galaxy Z Fold8's cover and
 * inner screens (Android 17, Robolectric). Every message here is made-up test data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class CapturedConversationScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val captures = ConversationHandoff()
    private var screenshotsAsked = 0

    private fun showScreen(method: CaptureMethod = CaptureMethod.SCREEN_READING, offerScreenshot: Boolean = true) {
        captures.offer(
            CapturedConversation(
                listOf(
                    CapturedMessage("Free on Friday?", CapturedSender.THEM),
                    CapturedMessage("Maybe! What did you have in mind?", CapturedSender.ME),
                    CapturedMessage("Tacos?", CapturedSender.NOT_SURE),
                ),
                method,
            ),
        )
        val repository = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("Tacos at 7 then!", null))))
        val viewModel = ReplyViewModel(
            repository,
            FakeChatReader(),
            ReplyHandoff(),
            SharedConversationInbox(),
            captures,
            FakeKeyboardSetup(),
            FakeScreenshotPreparer(),
            FakeMyUsernames(),
            FakeChatAreaFrames(),
            EmptyTestVault(),
        )
        composeRule.setContent {
            ParlanceTheme {
                ReplyScreen(
                    onBack = {},
                    onOpenSettings = {},
                    onReadScreenshotInstead = if (offerScreenshot) ({ screenshotsAsked++ }) else null,
                    viewModel = viewModel,
                )
            }
        }
    }

    private fun message(index: Int) = composeRule.onNodeWithTag(ReplyScreenTags.message(index)).performScrollTo()

    private fun assertTheGuessesCanBeFixed() {
        composeRule.onNodeWithTag(ReplyScreenTags.CAPTURE_NOTE).performScrollTo().assertIsDisplayed()
            .assert(hasAnyDescendant(hasText("guesses", substring = true)))
        message(0).assertTextContains("Them").assertTextContains("Free on Friday?")
        message(1).assertTextContains("Me").assertTextContains("Maybe! What did you have in mind?")
        // Not sure who sent it: it goes with the message before it, until it's tapped.
        message(2).assertTextContains("Me").assertTextContains("Tacos?")

        message(2).performClick()

        message(2).assertTextContains("Them")
        // The chat is shown as bubbles, not written into the text field with labels (issue #51).
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo().assert(!hasText("Tacos?", substring = true))
    }

    @Test
    @Config(qualifiers = COVER)
    fun theCoverScreenShowsTheChatInOneColumn() {
        showScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertDoesNotExist()
        assertTheGuessesCanBeFixed()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).performScrollTo().assert(hasAnyDescendant(hasText("Tacos at 7 then!")))
    }

    @Test
    @Config(qualifiers = INNER)
    fun theInnerScreenShowsTheChatBesideTheSuggestions() {
        showScreen()

        val input = composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertIsDisplayed().getBoundsInRoot()
        val suggestions = composeRule.onNodeWithTag(ReplyScreenTags.SUGGESTIONS_PANE).assertIsDisplayed().getBoundsInRoot()
        assertTrue("The panes should be side by side: $input, $suggestions", input.right <= suggestions.left)
        composeRule.onNode(hasTestTag(ReplyScreenTags.CAPTURE_NOTE) and hasAnyAncestor(hasTestTag(ReplyScreenTags.INPUT_PANE)))
            .assertIsDisplayed()
        assertTheGuessesCanBeFixed()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        composeRule.onNode(hasTestTag(ReplyScreenTags.suggestion(0)) and hasAnyAncestor(hasTestTag(ReplyScreenTags.SUGGESTIONS_PANE)))
            .performScrollTo().assert(hasAnyDescendant(hasText("Tacos at 7 then!")))
    }

    @Test
    @Config(qualifiers = INNER_SIDEWAYS)
    fun theInnerScreenTurnedSidewaysShowsTwoPanesToo() {
        showScreen(CaptureMethod.SCREENSHOT)

        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.SUGGESTIONS_PANE).assertIsDisplayed()
        assertTheGuessesCanBeFixed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun aScreenReadingCanBeSwappedForAScreenshot() {
        showScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOT).performScrollTo().performClick()

        assertEquals(1, screenshotsAsked)
    }

    @Test
    @Config(qualifiers = COVER)
    fun aScreenshotReadingOffersNoSecondScreenshot() {
        showScreen(CaptureMethod.SCREENSHOT)

        composeRule.onNodeWithTag(ReplyScreenTags.CAPTURE_NOTE).performScrollTo()
            .assert(hasAnyDescendant(hasText("Read from a screenshot", substring = true)))
        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOT).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = COVER)
    fun withoutTheBubbleThereIsNoScreenshotButton() {
        showScreen(offerScreenshot = false)

        composeRule.onNodeWithTag(ReplyScreenTags.CAPTURE_NOTE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOT).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = COVER)
    fun clearForgetsTheChatAndTheNote() {
        showScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.CLEAR).performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.CAPTURE_NOTE).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = INNER)
    fun savedStateNeverHoldsTheChatThatWasRead() {
        showScreen()
        message(2).performClick()

        val saved = Bundle()
        composeRule.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved)
        }

        for (text in listOf("Free on Friday?", "What did you have in mind?", "Tacos?")) {
            assertFalse("Saved state holds \"$text\"", saved.mentions(text))
        }
    }

    private companion object {
        // The Galaxy Z Fold8's cover and inner screens in dp, as in ReplyScreenLayoutTest.
        const val COVER = "w475dp-h751dp"
        const val INNER = "w739dp-h979dp"
        const val INNER_SIDEWAYS = "w979dp-h739dp"
    }
}
