package app.parlance.feature.reply

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ChatGptProblem
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.Writer
import app.parlance.core.gateway.Writers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Gemini or his own ChatGPT (owner request, 2026-12-30). TEST DATA: everyone is invented, and both writers are fakes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp")
class WriterTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val chats = ConversationHandoff()
    private val ideas = listOf(ReplySuggestion("TEST Thursday it is, bring the dog", "It gives a day"))
    private val replies = FakeReplyRepository(ReplyOutcome.Suggestions(ideas, writer = Writer.CHATGPT))
    private val writers = object : Writers {
        override var chosen = Writer.CHATGPT
        var connected = true

        override suspend fun hasChoice(): Boolean = connected

        override fun choose(writer: Writer) {
            chosen = writer
        }
    }
    private var openedSettings = 0

    private fun show(): ReplyViewModel {
        val model = ReplyViewModel(
            replies, FakeChatReader(), ReplyHandoff(), SharedConversationInbox(), chats, FakeKeyboardSetup(),
            FakeScreenshotPreparer(), FakeMyUsernames(), FakeChatAreaFrames(), EmptyTestVault(), writers = writers,
        )
        composeRule.setContent { ParlanceTheme { ReplyScreen(onBack = {}, onOpenSettings = { openedSettings++ }, viewModel = model) } }
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        return model
    }

    /** A chat the bubble read, so its ideas are there at once and the chat is folded away. */
    private fun read() = chats.offer(
        CapturedConversation(
            listOf(CapturedMessage("TEST So when do I get to judge it?", CapturedSender.THEM)),
            CaptureMethod.RECORDING,
            source = ChatSource("com.example.blk", appName = "TEST App"),
        ),
    )

    private fun node(tag: String) = composeRule.onNodeWithTag(tag)

    @Test
    fun switchingWriterGivesNewIdeasRightAway() {
        read()
        show()
        node(ReplyScreenTags.WRITTEN_BY).assertTextEquals("Written by ChatGPT")
        assertEquals(1, replies.requests.size)

        replies.outcome = ReplyOutcome.Suggestions(ideas)
        node(ReplyScreenTags.stylePill("WRITER")).assertTextContains("ChatGPT ▾").performClick()
        node(ReplyScreenTags.writer(Writer.GEMINI)).performClick()
        composeRule.waitForIdle()

        assertEquals(Writer.GEMINI, writers.chosen)
        assertEquals(2, replies.requests.size)
        assertTrue("The other one starts afresh", replies.requests.last().seenIdeas.isEmpty())
        node(ReplyScreenTags.WRITTEN_BY).assertTextEquals("Written by Gemini")

        node(ReplyScreenTags.SHOW_ALL).performClick()
        node(ReplyScreenTags.writer(Writer.CHATGPT)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun withoutChatGptNothingSaysThereIsAChoice() {
        writers.connected = false
        writers.chosen = Writer.GEMINI
        replies.outcome = ReplyOutcome.Suggestions(ideas)
        read()
        show()
        node(ReplyScreenTags.suggestion(0)).assertIsDisplayed()
        node(ReplyScreenTags.stylePill("WRITER")).assertDoesNotExist()
        node(ReplyScreenTags.WRITTEN_BY).assertDoesNotExist()
    }

    @Test
    fun itSaysWhyGeminiWroteThemInstead() {
        replies.outcome = ReplyOutcome.Suggestions(ideas, insteadOf = ChatGptProblem.LIMIT_REACHED)
        read()
        val model = show()
        node(ReplyScreenTags.GEMINI_INSTEAD).assertTextEquals("Your ChatGPT allowance is used up for now. Gemini wrote these instead.")
        node(ReplyScreenTags.WRITER_SETTINGS).assertDoesNotExist()
        node(ReplyScreenTags.WRITTEN_BY).assertDoesNotExist()

        replies.outcome = ReplyOutcome.Suggestions(ideas, insteadOf = ChatGptProblem.SIGN_IN_AGAIN)
        composeRule.runOnIdle { model.onGetReplies() }
        composeRule.waitForIdle()
        node(ReplyScreenTags.GEMINI_INSTEAD).performScrollTo()
            .assertTextEquals("ChatGPT needs you to sign in again, in Settings. Gemini wrote these instead.")
        node(ReplyScreenTags.WRITER_SETTINGS).performScrollTo().performClick()
        assertEquals(1, openedSettings)
    }

    @Test
    fun whenNeitherCanItSaysBoth() {
        replies.outcome = ReplyOutcome.BothFailed(ChatGptProblem.UNAVAILABLE, ReplyOutcome.NoKey)
        read()
        show()
        node(ReplyScreenTags.PROBLEM).performScrollTo()
            .assertTextEquals("ChatGPT couldn't answer right now. Add your Gemini API key in Settings to get reply ideas.")
        node(ReplyScreenTags.OPEN_SETTINGS).performScrollTo().performClick()
        assertEquals(1, openedSettings)
    }

    @Test
    fun rewritesSayWhoDoesThem() {
        val model = show()
        node(ReplyTipsTags.DRAFT_INPUT).performScrollTo().performTextInput("TEST rough idea about dogs")
        node(ReplyTipsTags.DRAFT_REWRITE).performScrollTo().assertTextContains("Rewrite with ChatGPT")

        replies.outcome = ReplyOutcome.Suggestions(
            listOf(ReplySuggestion("TEST Something else entirely, with a parrot", "why")),
            insteadOf = ChatGptProblem.UNAVAILABLE,
        )
        node(ReplyTipsTags.DRAFT_REWRITE).performClick()
        composeRule.waitForIdle()
        assertEquals(ChatGptProblem.UNAVAILABLE, model.state.rewrittenInsteadOf)
        node(ReplyScreenTags.GEMINI_INSTEAD).performScrollTo().assertTextEquals("ChatGPT couldn't answer right now. Gemini wrote these instead.")

        composeRule.runOnIdle { model.onWriterChange(Writer.GEMINI) }
        node(ReplyTipsTags.DRAFT_INPUT).performScrollTo().performTextInput("TEST more ")
        composeRule.waitForIdle()
        node(ReplyTipsTags.DRAFT_REWRITE).performScrollTo().assertTextContains("Rewrite with Gemini")
    }
}
