package app.parlance

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.feature.reply.ReplyScreenTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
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

    // TEMPORARY DIAGNOSTIC (issue #28).
    @get:Rule(order = Int.MIN_VALUE)
    val stuckTestReporter = StuckTestReporter()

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

    @org.junit.Ignore("TEMPORARY while diagnosing (issue #28)")
    @Test
    @Config(qualifiers = COVER)
    fun foldingAndUnfoldingKeepsTheReplyScreenAsItWas() {
        composeRule.onNodeWithText("Get reply ideas").performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput("Them: Free on Friday?")
        composeRule.onNodeWithText("Make plans").performScrollTo().performClick()
        composeRule.onNodeWithText("Playful").performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo().performClick().assertIsFocused()
        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        val activity = composeRule.activity

        RuntimeEnvironment.setQualifiers(INNER) // Unfold.

        assertEquals("The app should see the inner screen", 739, composeRule.activity.resources.configuration.screenWidthDp)
        assertSame("MainActivity restarted when the phone unfolded", activity, composeRule.activity)
        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.SUGGESTIONS_PANE).assertIsDisplayed()
        assertTheReplyScreenIsAsItWas()

        RuntimeEnvironment.setQualifiers(COVER) // Fold again.

        assertSame("MainActivity restarted when the phone folded", activity, composeRule.activity)
        composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.INPUT_PANE).assertDoesNotExist()
        assertTheReplyScreenIsAsItWas()
    }

    private fun assertTheReplyScreenIsAsItWas() {
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION)
            .assert(hasText("Them: Free on Friday?", substring = true))
            .assertIsFocused()
        composeRule.onNodeWithText("Make plans").performScrollTo().assertIsSelected()
        composeRule.onNodeWithText("Playful").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo()
            .assertTextEquals("AI isn't connected in this test build yet.")
    }

    @Test
    fun savedStateNeverHoldsTheConversation() {
        composeRule.onNodeWithText("Get reply ideas").performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput("Them: Pier tacos at noon?")
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo().assertIsDisplayed()

        val saved = Bundle()
        composeRule.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved)
        }

        // Android saves the screens' own state (such as which screen is open), never the conversation.
        assertFalse("Nothing was saved, so this test checked nothing", saved.isEmpty)
        assertFalse("Saved state holds the conversation", saved.mentions("Pier tacos"))
    }

    // TEMPORARY DIAGNOSTIC (issue #28): geometry around scrolling after a fold round trip.
    private fun snapshot(label: String): String {
        composeRule.waitForIdle()
        val activity = composeRule.activity
        val decor = activity.window.decorView
        val visible = android.graphics.Rect().also { decor.getGlobalVisibleRect(it) }
        val insets = decor.rootWindowInsets
        fun sem(tag: String) = runCatching { composeRule.onNodeWithTag(tag).fetchSemanticsNode() }.getOrNull()
        val pane = sem(ReplyScreenTags.ONE_PANE) ?: sem(ReplyScreenTags.SUGGESTIONS_PANE)
        val range = pane?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)
        val field = sem(ReplyScreenTags.CONVERSATION)
        val root = runCatching { composeRule.onRoot().fetchSemanticsNode().boundsInRoot }.getOrNull()
        val metrics = activity.resources.displayMetrics
        val config = activity.resources.configuration
        return "$label | config ${config.screenWidthDp}x${config.screenHeightDp}dp d=${metrics.density} " +
            "display ${metrics.widthPixels}x${metrics.heightPixels} | decor ${decor.width}x${decor.height} visible $visible " +
            "| root $root | pane ${pane?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)} ${pane?.boundsInRoot} " +
            "scroll ${range?.value?.invoke()}/${range?.maxValue?.invoke()} | problem ${sem(ReplyScreenTags.PROBLEM)?.boundsInRoot} " +
            "| field ${field?.boundsInRoot} focused=${field?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused)} " +
            "| bars ${insets?.getInsets(android.view.WindowInsets.Type.systemBars())} ime ${insets?.getInsets(android.view.WindowInsets.Type.ime())} " +
            "imeVisible=${insets?.isVisible(android.view.WindowInsets.Type.ime())}"
    }

    private fun probe(keepFocus: Boolean) {
        val report = StringBuilder()
        composeRule.onNodeWithText("Get reply ideas").performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput("Them: Free on Friday?")
        composeRule.onNodeWithText("Make plans").performScrollTo().performClick()
        composeRule.onNodeWithText("Playful").performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo().performClick()
        if (!keepFocus) composeRule.runOnUiThread { composeRule.activity.window.decorView.findFocus()?.clearFocus() }
        report.appendLine(snapshot("cover"))
        RuntimeEnvironment.setQualifiers(INNER)
        report.appendLine(snapshot("inner"))
        RuntimeEnvironment.setQualifiers(COVER)
        report.appendLine(snapshot("cover again"))
        repeat(5) { attempt ->
            val pane = composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE).fetchSemanticsNode().boundsInRoot
            val target = composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).fetchSemanticsNode().boundsInRoot
            val dy = when {
                target.bottom > pane.bottom -> target.bottom - pane.bottom
                target.top < pane.top -> target.top - pane.top
                else -> 0f
            }
            report.appendLine("scroll #$attempt by $dy")
            if (dy != 0f) {
                composeRule.onNodeWithTag(ReplyScreenTags.ONE_PANE)
                    .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, dy) }
            }
            report.appendLine(snapshot("after #$attempt"))
        }
        repeat(3) {
            composeRule.mainClock.advanceTimeByFrame()
            report.appendLine(snapshot("idle frame $it"))
        }
        throw AssertionError("DIAGNOSTIC keepFocus=$keepFocus\n$report")
    }

    @Test
    @Config(qualifiers = COVER)
    fun diagnoseScrollAfterRoundTripWithFocus() = probe(keepFocus = true)

    @Test
    @Config(qualifiers = COVER)
    fun diagnoseScrollAfterRoundTripWithoutFocus() = probe(keepFocus = false)

    private companion object {
        // The Galaxy Z Fold8's cover and inner screens as window sizes in dp (issue #28).
        const val COVER = "w475dp-h751dp"
        const val INNER = "w739dp-h979dp"

        /** Folding and unfolding change these, and MainActivity handles them without restarting. */
        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
    }
}
