package app.parlance.feature.reply

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Who's who and Adjust chat area on the reply screen (issue #61), on the Galaxy Z Fold8's cover and
 * inner screens (Android 17, Robolectric). Every chat, site and name here is invented test data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WhoIsWhoScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val captures = ConversationHandoff()
    private val usernames = FakeMyUsernames()
    private val frames = FakeChatAreaFrames()
    private val site = ChatSource("com.android.chrome", "nightowl-social.example")

    private fun unknown(text: String) = CapturedMessage(text, CapturedSender.UNKNOWN)

    private fun showScreen() {
        captures.offer(
            CapturedConversation(
                listOf(unknown("MOONL1GHT"), unknown("Hey you, love the profile pic"), unknown("NightOwl_88"), unknown("Thanks! Yours too")),
                CaptureMethod.SCREEN_READING,
                site,
                listOf("MOONL1GHT", "NightOwl_88"),
            ),
        )
        val viewModel = ReplyViewModel(
            FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("Mostly the views, honestly!", null)))),
            FakeChatReader(),
            ReplyHandoff(),
            SharedConversationInbox(),
            captures,
            FakeKeyboardSetup(),
            FakeScreenshotPreparer(),
            usernames,
            frames,
            EmptyTestVault(),
        )
        composeRule.setContent {
            ParlanceTheme {
                ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = viewModel)
            }
        }
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag).performScrollTo()

    private fun assertOneTapSaysWhoIsWho() {
        node(ReplyScreenTags.WHO_IS_WHO).assertIsDisplayed().assert(hasAnyDescendant(hasText("MOONL1GHT")))
        // The usernames left the chat: each message shows the name it was under instead.
        node(ReplyScreenTags.message(0)).assertTextContains("Not sure yet · MOONL1GHT").assertTextContains("Hey you, love the profile pic")
        node(ReplyScreenTags.message(1)).assertTextContains("Not sure yet · NightOwl_88")

        node(ReplyScreenTags.nameMine(1)).performClick()

        node(ReplyScreenTags.message(1)).assertTextContains("Me · NightOwl_88")
        node(ReplyScreenTags.message(0)).assertTextContains("Them · MOONL1GHT")
        node(ReplyScreenTags.nameTheirs(0)).assertIsSelected()
        node(ReplyScreenTags.USERNAME_NOTE).assertTextContains("nightowl-social.example", substring = true)
        assertEquals(listOf(OwnUsername("nightowl-social.example", "NightOwl_88")), usernames.stored)
    }

    @Test
    @Config(qualifiers = COVER)
    fun onTheCoverScreenOneTapSaysWhoIsWho() {
        showScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        assertOneTapSaysWhoIsWho()
    }

    @Test
    @Config(qualifiers = INNER)
    fun onTheInnerScreenWhoIsWhoSitsWithTheChat() {
        showScreen()

        composeRule.onNode(hasTestTag(ReplyScreenTags.WHO_IS_WHO) and hasAnyAncestor(hasTestTag(ReplyScreenTags.INPUT_PANE)))
            .assertIsDisplayed()
        assertOneTapSaysWhoIsWho()
    }

    @Test
    @Config(qualifiers = COVER)
    fun adjustChatAreaShowsTheFrameAndClosesTheScreen() {
        showScreen()

        node(ReplyScreenTags.ADJUST_CHAT_AREA).performClick()

        assertEquals(listOf(site), frames.asked)
        assertTrue("The chat app is under the frame", composeRule.activity.isFinishing)
    }

    private companion object {
        const val COVER = "w475dp-h751dp"
        const val INNER = "w739dp-h979dp"
    }
}
