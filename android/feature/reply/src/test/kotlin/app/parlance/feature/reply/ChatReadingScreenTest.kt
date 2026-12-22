package app.parlance.feature.reply

import android.app.Activity
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.provider.MediaStore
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Dp
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.SenderSortOutcome
import app.parlance.core.gateway.Speaker.ME
import app.parlance.core.gateway.Speaker.THEM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Screenshots and unlabelled text on the reply screen (issue #51), on the Galaxy Z Fold8's cover
 * and inner screens (Android 17, Robolectric). Gemini and the pictures are test fakes; every chat
 * here is made-up test data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ChatReadingScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val repository = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("Tacos at 7 then!", null))))
    private val reader = FakeChatReader(
        readOutcome = ChatReadOutcome.Read(
            listOf(
                ConversationMessage(THEM, "Free on Friday?"),
                ConversationMessage(ME, "Maybe! What did you have in mind?"),
                ConversationMessage(THEM, "Tacos?"),
            ),
        ),
    )

    private fun showScreen() {
        val viewModel = ReplyViewModel(
            repository,
            reader,
            ReplyHandoff(),
            SharedConversationInbox(),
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

    /** Taps Add screenshots, checks that Android's photo picker was asked for pictures, and picks [count]. */
    private fun pickScreenshots(count: Int) {
        composeRule.onNodeWithTag(ReplyScreenTags.ADD_SCREENSHOTS).performScrollTo().performClick()
        val activity = shadowOf(composeRule.activity)
        val asked = activity.nextStartedActivityForResult
        assertEquals(MediaStore.ACTION_PICK_IMAGES, asked.intent.action)
        assertEquals("image/*", asked.intent.type)
        assertEquals(10, asked.intent.getIntExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 0))
        val uris = testPictures(count)
        val clip = ClipData.newRawUri(null, uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        val picked = Intent().apply { clipData = clip }
        composeRule.runOnUiThread { activity.receiveResult(asked.intent, Activity.RESULT_OK, picked) }
        composeRule.waitForIdle()
    }

    private fun message(index: Int) = composeRule.onNodeWithTag(ReplyScreenTags.message(index)).performScrollTo()

    /** Picks three screenshots, reads them, fixes a sender and gets ideas with the fix. */
    private fun readFixAndAsk() {
        showScreen()
        pickScreenshots(3)
        for (index in 0 until 3) composeRule.onNodeWithTag(ReplyScreenTags.screenshot(index)).performScrollTo().assertIsDisplayed()
        assertTrue("Picking sends nothing", reader.readings.isEmpty())

        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOTS).performScrollTo().assertTextContains("Read 3 screenshots").performClick()

        assertEquals(3, reader.readings.single().screenshots.size)
        composeRule.onNodeWithTag(ReplyScreenTags.CAPTURE_NOTE).performScrollTo()
            .assert(hasAnyDescendant(hasText("Read from your screenshots by Gemini", substring = true)))
        message(0).assertTextContains("Them").assertTextContains("Free on Friday?")
        message(1).assertTextContains("Me").assertTextContains("Maybe! What did you have in mind?")
        assertBubblesFitAndFaceTheirSides()

        message(2).performClick()
        message(2).assertTextContains("Me")
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()

        assertEquals(listOf(THEM, ME, ME), repository.requests.single().messages.map { it.speaker })
    }

    /** The owner's bubble sits to the right of the other person's, and both stay inside the window. */
    private fun assertBubblesFitAndFaceTheirSides() {
        val width = composeRule.onRoot().getBoundsInRoot().right
        val theirs = composeRule.onNodeWithText("Free on Friday?", useUnmergedTree = true).getBoundsInRoot()
        val mine = composeRule.onNodeWithText("Maybe! What did you have in mind?", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("Mine should be further right: $mine, $theirs", mine.right > theirs.right && mine.left > theirs.left)
        for (bounds in listOf(theirs, mine)) {
            assertTrue("A bubble runs off the screen: $bounds in $width", bounds.left >= Dp(0f) && bounds.right <= width)
        }
    }

    @Test
    @Config(qualifiers = COVER)
    fun theCoverScreenReadsScreenshotsInOneColumn() {
        readFixAndAsk()

        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = INNER)
    fun theInnerScreenShowsTheScreenshotsAndBubblesBesideTheIdeas() {
        readFixAndAsk()

        composeRule.onNode(hasTestTag(ReplyScreenTags.SCREENSHOTS) and hasAnyAncestor(hasTestTag(ReplyScreenTags.INPUT_PANE))).assertExists()
        composeRule.onNode(hasTestTag(ReplyScreenTags.MESSAGES) and hasAnyAncestor(hasTestTag(ReplyScreenTags.INPUT_PANE))).assertExists()
        composeRule.onNode(hasTestTag(ReplyScreenTags.suggestion(0)) and hasAnyAncestor(hasTestTag(ReplyScreenTags.SUGGESTIONS_PANE)))
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = INNER_SIDEWAYS)
    fun theInnerScreenTurnedSidewaysWorksToo() {
        readFixAndAsk()

        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = COVER)
    fun foldingAndUnfoldingKeepsTheScreenshotsAndBubbles() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        showScreen()
        pickScreenshots(2)
        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOTS).performScrollTo().performClick()
        message(2).performClick()

        RuntimeEnvironment.setQualifiers(INNER) // Unfold.
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.screenshot(1)).assertExists()
        composeRule.onNodeWithTag(ReplyScreenTags.message(2)).assertTextContains("Me")

        RuntimeEnvironment.setQualifiers(COVER) // Fold again.
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.message(2)).assertTextContains("Me")
        assertEquals("Folding mustn't read the screenshots again", 1, reader.readings.size)
    }

    @Test
    @Config(qualifiers = COVER)
    fun aScreenshotCanBeLeftOutBeforeReading() {
        showScreen()
        pickScreenshots(2)

        composeRule.onNodeWithTag(ReplyScreenTags.removeScreenshot(0)).performScrollTo().performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.screenshot(1)).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOTS).performScrollTo().assertTextContains("Read 1 screenshot")
    }

    @Test
    @Config(qualifiers = COVER)
    fun pastedTextWithoutLabelsIsSortedOutWithATap() {
        reader.sortAnswer = { SenderSortOutcome.Sorted(listOf(THEM, ME)) }
        showScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo().performTextInput("Free on Friday?\nMaybe!")
        message(0).assertTextContains("Not sure yet")

        composeRule.onNodeWithTag(ReplyScreenTags.SORT_SENDERS).performScrollTo().performClick()

        message(0).assertTextContains("Them")
        message(1).assertTextContains("Me")
        composeRule.onNodeWithTag(ReplyScreenTags.SORT_SENDERS).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.CAPTURE_NOTE).performScrollTo()
            .assert(hasAnyDescendant(hasText("Gemini worked out who sent each message", substring = true)))

        composeRule.onNodeWithTag(ReplyScreenTags.SWAP_SENDERS).performScrollTo().performClick()

        message(0).assertTextContains("Me")
        message(1).assertTextContains("Them")
    }

    @Test
    @Config(qualifiers = INNER)
    fun savedStateNeverHoldsWhatTheScreenshotsSaid() {
        showScreen()
        pickScreenshots(1)
        composeRule.onNodeWithTag(ReplyScreenTags.READ_SCREENSHOTS).performScrollTo().performClick()
        message(0).assertTextContains("Free on Friday?")

        val saved = Bundle()
        composeRule.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved)
        }

        for (text in listOf("Free on Friday?", "What did you have in mind?", "Tacos?", "test.pictures")) {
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
        const val INNER_SIDEWAYS = "w979dp-h739dp"

        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
    }
}
