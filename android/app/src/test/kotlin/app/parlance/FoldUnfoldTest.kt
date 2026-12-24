package app.parlance

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.feature.reply.ReplyScreenTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Folding and unfolding the Galaxy Z Fold8 with the whole app (Hilt, navigation, the gateway
 * client), on Android 17 with Robolectric. The qualifiers are the screens' sizes in dp (issue #28).
 * This test build has no gateway address, so the reply screen's answer is "not connected".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class FoldUnfoldTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    @Suppress("DEPRECATION") // The int-flags lookup works on every SDK Robolectric runs.
    fun mainActivityHandlesFoldAndUnfoldAndReportsTheKeyboard() {
        val context = composeRule.activity
        val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)

        assertEquals(FOLD_CONFIG_CHANGES, info.configChanges and FOLD_CONFIG_CHANGES)
        assertEquals(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            info.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST,
        )
    }

    @Test
    @Config(qualifiers = COVER)
    fun foldingAndUnfoldingKeepsTheReplyScreenAsItWas() {
        composeRule.onNodeWithText("Get reply ideas").performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput("Them: Free on Friday?")
        composeRule.onNodeWithText("Make plans").performScrollTo().performClick()
        composeRule.onNodeWithText("Playful").performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        // The key store answers from a background thread: wait for the screen to show the answer.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag(ReplyScreenTags.PROBLEM).fetchSemanticsNodes().isNotEmpty()
        }
        // Focus the field without tapping it: a tap also opens the text cursor's handle, a popup.
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION)
            .performSemanticsAction(SemanticsActions.RequestFocus)
            .assertIsFocused()
        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        val activity = composeRule.activity

        RuntimeEnvironment.setQualifiers(INNER) // Unfold.

        assertEquals("The app should see the inner screen", 739, composeRule.activity.resources.configuration.screenWidthDp)
        assertSame("MainActivity restarted when the phone unfolded", activity, composeRule.activity)
        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.SUGGESTIONS_PANE).assertIsDisplayed()
        assertTheReplyScreenIsAsItWas()
        // The answer now sits at the top of the suggestions pane, beside the conversation.
        composeRule.onNode(
            hasTestTag(ReplyScreenTags.PROBLEM) and hasAnyAncestor(hasTestTag(ReplyScreenTags.SUGGESTIONS_PANE)),
        ).assertIsDisplayed()

        RuntimeEnvironment.setQualifiers(COVER) // Fold again.

        assertSame("MainActivity restarted when the phone folded", activity, composeRule.activity)
        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertDoesNotExist()
        assertTheReplyScreenIsAsItWas()
        // The single column still scrolls: swiping brings the answer back into view.
        swipeTheColumnUntilDisplayed(ReplyScreenTags.PROBLEM)
    }

    /**
     * What folding and unfolding must keep. These checks don't scroll: after a configuration
     * change, Robolectric's performScrollTo keeps retrying forever, even though the app goes idle
     * between its attempts, so the scrolling check below uses finger swipes instead.
     */
    private fun assertTheReplyScreenIsAsItWas() {
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION)
            .assert(hasText("Them: Free on Friday?", substring = true))
            .assertIsFocused()
        composeRule.onNodeWithText("Make plans").assertIsSelected()
        composeRule.onNodeWithText("Playful").assertIsSelected()
        composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).assertTextEquals("Add your Gemini API key in Settings to get reply ideas.")
    }

    /** Swipes up on the single column, as a person would, until the node tagged [tag] is on screen. */
    private fun swipeTheColumnUntilDisplayed(tag: String) {
        val column = composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE)
        val positions = mutableListOf<Float>()
        repeat(5) {
            if (composeRule.onNodeWithTag(tag).isDisplayed()) return
            positions += column.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            column.performTouchInput { swipeUp() }
        }
        assertTrue(
            "Swiping didn't bring $tag into view; the column's scroll positions were $positions",
            composeRule.onNodeWithTag(tag).isDisplayed(),
        )
    }

    @Test
    fun savedStateNeverHoldsTheConversation() {
        composeRule.onNodeWithText("Get reply ideas").performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput("Them: Pier tacos at noon?")
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        // The key is looked up on another thread, which a busy build machine can take a while over.
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.onAllNodesWithTag(ReplyScreenTags.PROBLEM).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo().assertIsDisplayed()

        val saved = Bundle()
        composeRule.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved)
        }

        // Android saves the screens' own state (such as which screen is open), never the conversation.
        assertFalse("Nothing was saved, so this test checked nothing", saved.isEmpty)
        assertFalse("Saved state holds the conversation", saved.mentions("Pier tacos"))
    }

    private companion object {
        // The Galaxy Z Fold8's cover and inner screens as window sizes in dp (issue #28).
        const val COVER = "w475dp-h751dp"
        const val INNER = "w739dp-h979dp"

        /** Folding and unfolding change these, and MainActivity handles them without restarting. */
        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
    }
}
