package app.parlance.feature.reply

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.graphics.Insets
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The reply screen on the Galaxy Z Fold8's screens, on Android 17 (SDK 37) with Robolectric. The
 * qualifiers are the screens' sizes in dp (issue #28): one column on the cover screen, two panes on
 * the inner screen and on the cover screen turned sideways. Suggestions come from a test fake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReplyScreenLayoutTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val repository = FakeReplyRepository(
        ReplyOutcome.Suggestions(
            listOf(
                ReplySuggestion("Friday at 7 works for me!", "Specific and warm."),
                ReplySuggestion("Tacos on Friday sounds great.", null),
            ),
        ),
    )

    private fun showScreen() {
        val viewModel = ReplyViewModel(
            repository,
            FakeChatReader(),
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

    private fun askForReplyIdeas() {
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo().performTextInput(CHAT)
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
    }

    private fun inPane(tag: String, pane: String): SemanticsNodeInteraction =
        composeRule.onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag(pane)))

    private fun assertOneColumn() {
        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed().assert(scrollsVertically)
        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.SUGGESTIONS_PANE).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.SUGGESTIONS_HINT).assertDoesNotExist()
    }

    private fun assertTwoPanesSideBySide() {
        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertDoesNotExist()
        val input = composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE)
            .assertIsDisplayed().assert(scrollsVertically).getBoundsInRoot()
        val suggestions = composeRule.onNodeWithTag(ReplyScreenTags.SUGGESTIONS_PANE)
            .assertIsDisplayed().assert(scrollsVertically).getBoundsInRoot()
        assertTrue("The panes should be side by side: $input, $suggestions", input.right <= suggestions.left)
        assertEquals(input.top.value, suggestions.top.value, 1f)
        assertEquals(input.bottom.value, suggestions.bottom.value, 1f)
    }

    private fun assertKeyControlsAreDisplayed() {
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.CLEAR).assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.PASTE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Keep it going").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Warm").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().assertIsDisplayed()
    }

    private fun assertSuggestionsIn(pane: String) {
        inPane(ReplyScreenTags.suggestion(0), pane).performScrollTo()
            .assert(hasAnyDescendant(hasText("Friday at 7 works for me!")))
        inPane(ReplyScreenTags.copy(0), pane).performScrollTo().assertIsDisplayed()
        inPane(ReplyScreenTags.suggestion(1), pane).performScrollTo()
            .assert(hasAnyDescendant(hasText("Tacos on Friday sounds great.")))
    }

    private fun assertTwoPanesWork() {
        showScreen()
        assertTwoPanesSideBySide()
        inPane(ReplyScreenTags.SUGGESTIONS_HINT, ReplyScreenTags.SUGGESTIONS_PANE).assertIsDisplayed()
        assertKeyControlsAreDisplayed()
        inPane(ReplyScreenTags.CONVERSATION, ReplyScreenTags.INPUT_PANE).assertExists()
        inPane(ReplyScreenTags.GET_IDEAS, ReplyScreenTags.INPUT_PANE).assertExists()

        askForReplyIdeas()

        composeRule.onNodeWithTag(ReplyScreenTags.SUGGESTIONS_HINT).assertDoesNotExist()
        assertSuggestionsIn(ReplyScreenTags.SUGGESTIONS_PANE)
        inPane(ReplyScreenTags.CONVERSATION, ReplyScreenTags.INPUT_PANE).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun theCoverScreenShowsOneColumn() {
        showScreen()
        assertOneColumn()
        assertKeyControlsAreDisplayed()

        askForReplyIdeas()

        assertOneColumn()
        assertSuggestionsIn(ReplyScreenTags.ONE_PANE)
    }

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun theCoverScreenTurnedSidewaysShowsTwoPanes() = assertTwoPanesWork()

    @Test
    @Config(qualifiers = INNER)
    fun theInnerScreenShowsTwoPanes() = assertTwoPanesWork()

    @Test
    @Config(qualifiers = INNER_SIDEWAYS)
    fun theInnerScreenTurnedSidewaysShowsTwoPanes() = assertTwoPanesWork()

    @Test
    @Config(qualifiers = COVER)
    fun foldingAndUnfoldingKeepsEverythingOnTheScreen() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        showScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput(CHAT)
        composeRule.onNodeWithText("Make plans").performScrollTo().performClick()
        composeRule.onNodeWithText("Playful").performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.why(0)).performScrollTo().performClick()
        // Focus the field without tapping it: a tap also opens the text cursor's handle, a popup.
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION)
            .performSemanticsAction(SemanticsActions.RequestFocus)
            .assertIsFocused()
        assertOneColumn()

        RuntimeEnvironment.setQualifiers(INNER) // Unfold.

        assertTwoPanesSideBySide()
        assertEverythingIsStillThere(ReplyScreenTags.SUGGESTIONS_PANE)

        RuntimeEnvironment.setQualifiers(COVER) // Fold again.

        assertOneColumn()
        assertEverythingIsStillThere(ReplyScreenTags.ONE_PANE)
        assertEquals("Folding mustn't ask for new suggestions", 1, repository.requests.size)
    }

    /**
     * What folding and unfolding must keep, with the suggestions in [pane]. These checks don't use
     * performScrollTo: after a configuration change, Robolectric's performScrollTo can keep
     * retrying forever even though the screen has gone idle, so scrolling is checked with swipes.
     */
    private fun assertEverythingIsStillThere(pane: String) {
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION)
            .assert(hasText("Free on Friday?", substring = true))
            .assertIsFocused()
        composeRule.onNodeWithText("Make plans").assertIsSelected()
        composeRule.onNodeWithText("Playful").assertIsSelected()
        inPane(ReplyScreenTags.suggestion(0), pane).assert(hasAnyDescendant(hasText("Friday at 7 works for me!")))
        // The explanation that was open stays open, and swiping the pane brings it into view.
        swipeUntilDisplayed(pane, composeRule.onNodeWithText("Specific and warm."))
    }

    /** Swipes slowly on the scrolling [pane], as a person would, until [target] is on screen. */
    private fun swipeUntilDisplayed(pane: String, target: SemanticsNodeInteraction) {
        target.assertExists()
        val scroller = composeRule.onNodeWithTag(pane)
        val positions = mutableListOf<Float>()
        repeat(10) {
            if (target.isDisplayed()) return
            val pos = scroller.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            positions += pos
            // Slow drag (no fling velocity) by ~30% of pane height so viewports overlap and never skip past target.
            scroller.performTouchInput {
                swipeUp(startY = centerY + height * 0.15f, endY = centerY - height * 0.15f, durationMillis = 1_000L)
            }
            if (positions.size >= 2 && positions.last() == positions[positions.lastIndex - 1]) return@repeat
        }
        repeat(10) {
            if (target.isDisplayed()) return
            val pos = scroller.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            positions += pos
            scroller.performTouchInput {
                swipeDown(startY = centerY - height * 0.15f, endY = centerY + height * 0.15f, durationMillis = 1_000L)
            }
            if (positions.size >= 2 && positions.last() == positions[positions.lastIndex - 1]) return@repeat
        }
        assertTrue("Swiping $pane didn't bring the node into view; scroll positions $positions", target.isDisplayed())
    }

    /**
     * The test's host activity restarts on a configuration change unless its manifest entry says
     * otherwise. MainActivity handles fold and unfold itself (see the app's manifest), so the host
     * does the same here.
     */
    @Suppress("DEPRECATION") // The int-flags lookup works on every SDK Robolectric runs.
    private fun hostHandlesFoldAndUnfoldLikeMainActivity() {
        val context = RuntimeEnvironment.getApplication()
        val packageManager = context.packageManager
        val host = packageManager.getActivityInfo(ComponentName(context, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or FOLD_CONFIG_CHANGES
        shadowOf(packageManager).addOrUpdateActivity(host)
    }

    @Test
    @Config(qualifiers = COVER)
    fun theCoverScreenKeepsTheConversationAboveTheKeyboard() {
        showScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performClick()
        val keyboardTop = showKeyboardOverHalfTheWindow()

        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertEndsAbove(keyboardTop)
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).assertIsDisplayed().assertEndsAbove(keyboardTop)
    }

    @Test
    @Config(qualifiers = INNER)
    fun theInnerScreenKeepsTheConversationAboveTheKeyboard() {
        showScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performClick()
        val keyboardTop = showKeyboardOverHalfTheWindow()

        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertEndsAbove(keyboardTop)
        composeRule.onNodeWithTag(ReplyScreenTags.SUGGESTIONS_PANE).assertEndsAbove(keyboardTop)
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).assertIsDisplayed().assertEndsAbove(keyboardTop)
    }

    /**
     * Tells the screen that an on-screen keyboard covers the bottom half of the window, the way
     * Android reports it when the keyboard opens. Returns the keyboard's top edge, in dp.
     */
    private fun showKeyboardOverHalfTheWindow(): Float {
        val window = composeRule.onRoot().getBoundsInRoot()
        val keyboardHeight = (window.bottom - window.top) / 2
        val keyboardHeightPx = with(composeRule.density) { keyboardHeight.roundToPx() }
        val keyboard = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboardHeightPx))
            .setVisible(WindowInsets.Type.ime(), true)
            .build()
        composeRule.runOnUiThread {
            composeRule.activity.findViewById<View>(android.R.id.content).dispatchApplyWindowInsets(keyboard)
        }
        return (window.bottom - keyboardHeight).value
    }

    private fun SemanticsNodeInteraction.assertEndsAbove(keyboardTop: Float): SemanticsNodeInteraction {
        val bottom = getBoundsInRoot().bottom.value
        assertTrue("Ends at $bottom dp, below the keyboard's top at $keyboardTop dp", bottom <= keyboardTop + 1f)
        return this
    }

    @Test
    fun savedStateNeverHoldsTheConversationNamesOrSuggestions() {
        showScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.NAMES).performScrollTo().performTextInput("Jordan Lee")
        askForReplyIdeas()
        composeRule.onNodeWithTag(ReplyScreenTags.why(0)).performScrollTo().performClick()

        val saved = Bundle()
        composeRule.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved)
        }

        val privateTexts = listOf("Free on Friday?", "What did you have in mind?", "Friday at 7 works for me!", "Specific and warm.", "Jordan Lee")
        for (text in privateTexts) {
            assertFalse("Saved state holds \"$text\"", saved.mentions(text))
        }
    }

    private companion object {
        // The Galaxy Z Fold8's screens as window sizes in dp: the 5.5-inch cover screen and the
        // 7.6-inch inner screen, each upright and turned sideways (issue #28).
        const val COVER = "w475dp-h751dp"
        const val COVER_SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
        const val INNER_SIDEWAYS = "w979dp-h739dp"

        /** The changes MainActivity's manifest entry handles itself: folding and unfolding. */
        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY

        const val CHAT = "Them: Free on Friday?\nMe: Maybe! What did you have in mind?\nThem: Tacos?"

        val scrollsVertically = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    }
}
