package app.parlance.feature.reply

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.FirebaseNotConfigured
import app.parlance.core.gateway.GatewayConfig
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.httpReplyRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The reply screen on the JVM with Robolectric, on Android 17 (SDK 37). Suggestions come from a test fake. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReplyScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val suggestions = ReplyOutcome.Suggestions(
        listOf(
            ReplySuggestion("Friday at 7 works for me!", "Specific and warm."),
            ReplySuggestion("Tacos on Friday sounds great.", null),
        ),
    )
    private val repository = FakeReplyRepository(suggestions)
    private val handoff = ReplyHandoff()
    private val inbox = SharedConversationInbox()
    private lateinit var context: Context

    private fun showScreen(replies: ReplyRepository = repository): ReplyViewModel {
        val viewModel = ReplyViewModel(replies, handoff, inbox)
        composeRule.setContent {
            context = LocalContext.current
            ParlanceTheme {
                ReplyScreen(onBack = {}, viewModel = viewModel)
            }
        }
        return viewModel
    }

    private fun typeConversation(text: String) {
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput(text)
    }

    private fun getReplyIdeas() {
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
    }

    private fun clipboardText(): String? =
        context.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.toString()

    @Test
    fun pasteChooseAGoalAndToneThenCopyASuggestion() {
        showScreen()

        typeConversation("Them: Free on Friday?\nMe: Maybe! What did you have in mind?\nThem: Tacos?")
        composeRule.onNodeWithText("Make plans").performScrollTo().performClick()
        composeRule.onNodeWithText("Playful").performScrollTo().performClick()
        getReplyIdeas()

        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).performScrollTo()
            .assert(hasAnyDescendant(hasText("Friday at 7 works for me!")))
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(1)).performScrollTo()
            .assert(hasAnyDescendant(hasText("Tacos on Friday sounds great.")))
        val sent = repository.requests.single()
        assertEquals(
            listOf(
                Speaker.THEM to "Free on Friday?",
                Speaker.ME to "Maybe! What did you have in mind?",
                Speaker.THEM to "Tacos?",
            ),
            sent.messages.map { it.speaker to it.text },
        )
        assertEquals(ReplyGoal.MAKE_PLANS, sent.goal)
        assertEquals(ReplyTone.PLAYFUL, sent.tone)

        composeRule.onNodeWithTag(ReplyScreenTags.copy(0)).performScrollTo().assertTextEquals("Copy").performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.copy(0)).assertTextEquals("Copied")
        assertEquals("Friday at 7 works for me!", clipboardText())
    }

    @Test
    fun withoutAGatewayAddressItSaysAiIsNotConnected() {
        // The app's real wiring for this test build: no gateway address and no Firebase yet.
        showScreen(httpReplyRepository(GatewayConfig(""), FirebaseNotConfigured, FirebaseNotConfigured))

        typeConversation("Them: Free on Friday?")
        getReplyIdeas()

        composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo()
            .assertTextEquals("AI isn't connected in this test build yet.")
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).assertDoesNotExist()
    }

    @Test
    fun aNotConnectedAnswerShowsNoSuggestions() {
        repository.outcome = ReplyOutcome.NotConnected
        showScreen()

        typeConversation("Them: Free on Friday?")
        getReplyIdeas()

        composeRule.onNodeWithText("AI isn't connected in this test build yet.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.copy(0)).assertDoesNotExist()
    }

    @Test
    fun explainsProblemsInPlainWords() {
        showScreen()
        typeConversation("Them: Free on Friday?")
        val limit = "You've reached today's limit for reply ideas."
        val cases = listOf(
            ReplyOutcome.NoConnection to "Couldn't reach Parlance. Check your internet connection and try again.",
            ReplyOutcome.SignedOut to "You're signed out. Sign in again to get reply ideas.",
            ReplyOutcome.LimitReached(5_400) to "$limit Try again in about 2 hours.",
            ReplyOutcome.LimitReached(90) to "$limit Try again in 2 minutes.",
            ReplyOutcome.LimitReached(null) to "$limit Try again later.",
            ReplyOutcome.Rejected to "This conversation couldn't be sent. Try a shorter one.",
            ReplyOutcome.Unavailable to "Reply ideas aren't available right now. Try again in a moment.",
        )

        for ((outcome, message) in cases) {
            repository.outcome = outcome
            getReplyIdeas()
            composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo().assertTextEquals(message)
        }
    }

    @Test
    fun theButtonWaitsForAMessage() {
        showScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().assertIsNotEnabled()

        typeConversation("Them: Free on Friday?")

        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().assertIsEnabled()
    }

    @Test
    fun tappingAMessageSwitchesWhoSentIt() {
        val viewModel = showScreen()
        typeConversation("Free on Friday?\nMaybe! What did you have in mind?")
        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).performScrollTo().assertTextContains("Them")

        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).assertTextContains("Me")
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Them")
        assertEquals("Them: Free on Friday?\nMe: Maybe! What did you have in mind?", viewModel.state.conversationText)
    }

    @Test
    fun whyThisWorksShowsTheExplanationOnRequest() {
        showScreen()
        typeConversation("Them: Free on Friday?")
        getReplyIdeas()
        composeRule.onNodeWithText("Specific and warm.").assertDoesNotExist()

        composeRule.onNodeWithTag(ReplyScreenTags.why(0)).performScrollTo().performClick()

        composeRule.onNodeWithText("Specific and warm.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun useWithParlanceKeyboardIsMarkedComingSoonAndKeepsTheReply() {
        showScreen()
        typeConversation("Them: Free on Friday?")
        getReplyIdeas()

        composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(1)).performScrollTo()
            .assertTextEquals("Use with Parlance Keyboard (coming soon)")
            .performClick()

        composeRule.onNodeWithText(
            "Saved for Parlance Keyboard. The keyboard comes in a later test build, so copy the reply for now.",
        ).performScrollTo().assertIsDisplayed()
        assertEquals("Tacos on Friday sounds great.", handoff.take())
    }

    @Test
    fun clearForgetsTheConversationSuggestionsAndKeyboardReply() {
        val viewModel = showScreen()
        typeConversation("Them: Free on Friday?")
        getReplyIdeas()
        composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(0)).performScrollTo().performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.CLEAR).performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertDoesNotExist()
        assertEquals("", viewModel.state.conversationText)
        assertNull(handoff.take())
    }

    @Test
    fun aSharedConversationIsReadyToUse() {
        inbox.deliver("Them: Free on Friday?\nMe: Maybe!")

        showScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Free on Friday?")
        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).assertTextContains("Me")
    }

    @Test
    fun pasteAddsTheClipboardText() {
        val viewModel = showScreen()
        composeRule.runOnIdle {
            context.getSystemService(ClipboardManager::class.java)!!
                .setPrimaryClip(ClipData.newPlainText("chat", "Them: Free on Friday?"))
        }

        composeRule.onNodeWithTag(ReplyScreenTags.PASTE).performScrollTo().performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Free on Friday?")
        assertEquals("Them: Free on Friday?", viewModel.state.conversationText)
    }
}
