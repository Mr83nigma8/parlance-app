package app.parlance.feature.reply

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.Speaker.ME
import app.parlance.core.gateway.Speaker.THEM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Shared screenshots and removing a stray message on the reply screen (issue #57), on the Galaxy
 * Z Fold8's cover and inner screens (Android 17, Robolectric). The pictures and Gemini are test
 * fakes; every address and chat here is made-up test data, with "Today" as the stray line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ShareAndRemoveScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val repository = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("Tacos at 7 then!", null))))
    private val reader = FakeChatReader(
        readOutcome = ChatReadOutcome.Read(
            listOf(
                ConversationMessage(THEM, "Free on Friday?"),
                ConversationMessage(THEM, "Today"),
                ConversationMessage(ME, "Maybe! What did you have in mind?"),
            ),
        ),
    )
    private val inbox = SharedConversationInbox()
    private lateinit var viewModel: ReplyViewModel

    private fun showScreen() {
        viewModel = ReplyViewModel(
            repository,
            reader,
            ReplyHandoff(),
            inbox,
            ConversationHandoff(),
            FakeKeyboardSetup(),
            FakeScreenshotPreparer(),
            FakeMyUsernames(),
            FakeChatAreaFrames(),
            EmptyTestVault(),
        )
        composeRule.setContent {
            ParlanceTheme {
                ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = viewModel)
            }
        }
    }

    /** Two screenshots shared from another app, as MainActivity hands them over. */
    private fun share(count: Int = 2) {
        inbox.deliverScreenshots(testPictures(count, prefix = "content://test.shared/"))
        showScreen()
    }

    private fun shareAndRead() {
        share()
        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOTS).performScrollTo().performClick()
        message(1).assertTextContains("Today")
    }

    private fun message(index: Int) = composeRule.onNodeWithTag(ReplyScreenTags.message(index)).performScrollTo()

    private fun touchAndHold(index: Int) {
        message(index).performTouchInput { longClick() }
    }

    private fun snackbar() = composeRule.onNodeWithTag(ReplyScreenTags.REMOVED_SNACKBAR)

    @Test
    @Config(qualifiers = COVER)
    fun sharedScreenshotsShowAsIfPickedOnTheCoverScreen() {
        share()

        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        for (index in 0 until 2) composeRule.onNodeWithTag(ReplyScreenTags.screenshot(index)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOTS).performScrollTo().assertTextContains("Read 2 screenshots")
        assertTrue("Nothing goes to Gemini before Read", reader.readings.isEmpty())
    }

    @Test
    @Config(qualifiers = INNER)
    fun sharedScreenshotsShowInTheChatPaneOnTheInnerScreen() {
        share(3)

        composeRule.onNode(hasTestTag(ReplyScreenTags.SCREENSHOTS) and hasAnyAncestor(hasTestTag(ReplyScreenTags.INPUT_PANE)))
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOTS).performScrollTo().assertTextContains("Read 3 screenshots")
        assertTrue(reader.readings.isEmpty())
    }

    @Test
    @Config(qualifiers = COVER)
    fun touchAndHoldRemovesAStrayMessageAndUndoBringsItBack() {
        shareAndRead()

        touchAndHold(1)

        message(1).assertTextContains("Maybe! What did you have in mind?")
        composeRule.onNodeWithTag(ReplyScreenTags.message(2)).assertDoesNotExist()
        snackbar().assertIsDisplayed()
        composeRule.onNodeWithText("Message removed").assertIsDisplayed()

        composeRule.onNodeWithText("Undo").performClick()

        message(1).assertTextContains("Today")
        message(2).assertTextContains("Maybe! What did you have in mind?")
        snackbar().assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = INNER)
    fun onTheInnerScreenARemovedMessageIsLeftOutOfReplyIdeas() {
        shareAndRead()

        touchAndHold(1)

        val width = composeRule.onRoot().getBoundsInRoot().right
        val bounds = snackbar().assertIsDisplayed().getBoundsInRoot()
        assertTrue("The snackbar should fit a column: $bounds in $width", bounds.left >= Dp(0f) && bounds.right <= width)
        assertTrue("The snackbar is at most 600 dp wide: $bounds", bounds.right - bounds.left <= 600.dp)

        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()

        assertEquals(
            listOf("Free on Friday?", "Maybe! What did you have in mind?"),
            repository.requests.single().messages.map { it.text },
        )
        snackbar().assertDoesNotExist()
        composeRule.onNode(hasTestTag(ReplyScreenTags.suggestion(0)) and hasAnyAncestor(hasTestTag(ReplyScreenTags.SUGGESTIONS_PANE)))
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun foldingAndUnfoldingKeepsTheUndo() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        shareAndRead()
        touchAndHold(1)

        RuntimeEnvironment.setQualifiers(INNER) // Unfold.
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertIsDisplayed()
        snackbar().assertIsDisplayed()
        composeRule.onNodeWithText("Undo").performClick()
        message(1).assertTextContains("Today")

        RuntimeEnvironment.setQualifiers(COVER) // Fold again.
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        message(1).assertTextContains("Today")
        assertEquals("Folding mustn't read the screenshots again", 1, reader.readings.size)
    }

    @Test
    @Config(qualifiers = COVER)
    fun whenTheUndoOfferRunsOutTheRemovalStays() {
        shareAndRead()
        touchAndHold(1)

        composeRule.mainClock.advanceTimeBy(15_000)
        composeRule.waitForIdle()

        snackbar().assertDoesNotExist()
        assertNull("The removed message is forgotten", viewModel.state.undoableRemoval)
        message(1).assertTextContains("Maybe! What did you have in mind?")
    }

    @Test
    @Config(qualifiers = INNER)
    fun savedStateNeverHoldsSharedAddressesOrRemovedMessages() {
        shareAndRead()
        touchAndHold(1)

        val saved = Bundle()
        composeRule.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved)
        }

        for (text in listOf("test.shared", "Today", "Free on Friday?", "What did you have in mind?")) {
            assertFalse("Saved state holds \"$text\"", saved.mentions(text))
        }
    }

    /** The test's host activity handles fold and unfold itself, as MainActivity does (see ReplyScreenLayoutTest). */
    @Suppress("DEPRECATION") // The int-flags lookup works on every SDK Robolectric runs.
    private fun hostHandlesFoldAndUnfoldLikeMainActivity() {
        val context = RuntimeEnvironment.getApplication()
        val packageManager = context.packageManager
        val host = packageManager.getActivityInfo(ComponentName(context, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or FOLD_CONFIG_CHANGES
        shadowOf(packageManager).addOrUpdateActivity(host)
    }

    private companion object {
        // The Galaxy Z Fold8's cover and inner screens in dp, as in ReplyScreenLayoutTest.
        const val COVER = "w475dp-h751dp"
        const val INNER = "w739dp-h979dp"

        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
    }
}
