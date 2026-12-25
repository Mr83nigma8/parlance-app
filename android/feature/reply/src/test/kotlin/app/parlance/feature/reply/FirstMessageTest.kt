package app.parlance.feature.reply

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.ProfileDetail
import app.parlance.core.gateway.ProfileDetailKind
import app.parlance.core.gateway.ProfileReadOutcome
import app.parlance.core.gateway.ProfileReader
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ScreenshotReading
import app.parlance.core.gateway.SenderSortOutcome
import app.parlance.core.gateway.Speaker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** First messages from someone's profile. TEST DATA: the profiles are invented, and Gemini and the pictures are fakes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class FirstMessageTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val replies = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST What are you making in pottery class?", null))))
    private val reader = FakeChatReader()
    private val captures = ConversationHandoff()
    private val profilesRead = mutableListOf<ScreenshotReading>()
    private var profile: ProfileReadOutcome = ProfileReadOutcome.Read(
        listOf(
            ProfileDetail(ProfileDetailKind.NAME, "TEST Robin", 0),
            ProfileDetail(ProfileDetailKind.BIO, "TEST Weekend potter with a loud laugh", 0),
            ProfileDetail(ProfileDetailKind.HOBBY, "TEST climbing", 1),
        ),
    )

    private fun viewModel() = ReplyViewModel(
        replies, reader, ReplyHandoff(), SharedConversationInbox(), captures, FakeKeyboardSetup(), FakeScreenshotPreparer(),
        FakeMyUsernames(), FakeChatAreaFrames(), EmptyTestVault(),
        profileReader = ProfileReader { reading ->
            profilesRead += reading
            profile
        },
    )

    private fun show(model: ReplyViewModel) = composeRule.setContent {
        ParlanceTheme { ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = model) }
    }

    private fun tap(tag: String) = composeRule.onNodeWithTag(tag).performScrollTo().performClick()

    private fun screenshotsOfAProfile() {
        val model = viewModel()
        show(model)
        composeRule.runOnIdle { model.onScreenshotsPicked(testPictures(2)) }
        assertTrue("Picking sends nothing", profilesRead.isEmpty())

        tap(ReplyScreenTags.READ_PROFILE)

        assertEquals(2, profilesRead.single().screenshots.size)
        assertTrue("It wasn't read as a chat", reader.readings.isEmpty())
        composeRule.onNodeWithTag(ReplyScreenTags.PROFILE).performScrollTo().assertIsDisplayed()
        // He'd rather not bring up the climbing.
        tap(ReplyScreenTags.removeProfileLine(2))
        composeRule.onNodeWithText("TEST climbing").assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.OPENER_HINT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().assertTextContains("Start the conversation").performClick()

        val sent = replies.requests.single()
        assertTrue(sent.isOpener && sent.fromProfile)
        assertEquals(listOf("TEST Robin", "TEST Weekend potter with a loud laugh"), sent.profileFacts.map { it.text })
        composeRule.onNodeWithText("TEST What are you making in pottery class?").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun coverScreen() = screenshotsOfAProfile()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun innerScreen() = screenshotsOfAProfile()

    @Test
    @Config(qualifiers = "w365dp-h900dp")
    fun besideTheProfile() = screenshotsOfAProfile()

    @Test
    fun aPastedBioIsUsedAsAProfileUntilHeSaysItsAChat() {
        val model = viewModel()
        model.onPaste("TEST Weekend potter\nTEST Ask me about my llama")
        show(model)

        tap(ReplyScreenTags.TEXT_IS_PROFILE)

        composeRule.runOnIdle {
            assertEquals(listOf("TEST Weekend potter", "TEST Ask me about my llama"), model.state.profile)
            assertTrue(model.state.messages.isEmpty() && model.state.isOpenerMode && !model.state.needsSorting)
            model.onGetReplies()
        }
        assertTrue("Its lines aren't sorted as messages", reader.sortRequests.isEmpty())
        assertTrue(replies.requests.single().isOpener)

        tap(ReplyScreenTags.TEXT_IS_CHAT)

        composeRule.runOnIdle {
            assertEquals(2, model.state.messages.size)
            assertTrue(model.state.profile.isEmpty() && model.state.ideasAreStale)
        }
    }

    @Test
    fun aScreenWithNoMessagesKeepsItsTextInCaseItsAProfile() {
        captures.offer(
            CapturedConversation(
                listOf("TEST About me", "TEST Llama person").map { CapturedMessage(it, CapturedSender.UNKNOWN) },
                CaptureMethod.SCREEN_READING,
            ),
        )
        reader.sortAnswer = { request -> SenderSortOutcome.Sorted(request.lines.map { null }) }
        val model = viewModel()

        model.onSortSenders()

        assertEquals(ChatNotice.NoMessages, model.state.chatNotice)
        assertEquals(2, model.state.messages.size)
        model.onTextIsProfile()
        assertEquals(listOf("TEST About me", "TEST Llama person"), model.state.profile)
        assertEquals("Nothing says it's a chat any more", null, model.state.origin)
    }

    @Test
    fun aChatReadLaterUsesWhatTheProfileSaid() {
        reader.readOutcome = ChatReadOutcome.Read(listOf(ConversationMessage(Speaker.THEM, "TEST Hi there!")))
        val model = viewModel()
        model.onPaste("TEST Weekend potter")
        model.onTextIsProfile()
        model.onScreenshotsPicked(testPictures(1))

        model.onReadScreenshots()
        model.onGetReplies()

        assertEquals("", model.state.conversationText)
        val sent = replies.requests.single()
        assertFalse(sent.isOpener)
        assertEquals("TEST Hi there!", sent.messages.single().text)
        assertEquals("TEST Weekend potter", sent.profileFacts.single().text)
        model.onClear()
        assertTrue(model.state.profile.isEmpty() && !model.state.canClear)
    }

    @Test
    fun nothingWrittenOrAProblemSaysSo() {
        val model = viewModel()
        model.onScreenshotsPicked(testPictures(1))
        profile = ProfileReadOutcome.NothingFound
        model.onReadProfile()
        assertEquals(ChatNotice.NoProfile, model.state.chatNotice)
        profile = ProfileReadOutcome.Failed(GeminiProblem.NoConnection)
        model.onReadProfile()
        assertEquals(ChatNotice.Failed(GeminiProblem.NoConnection), model.state.chatNotice)
        assertFalse("He can try again", model.state.screenshotsRead)
    }
}
