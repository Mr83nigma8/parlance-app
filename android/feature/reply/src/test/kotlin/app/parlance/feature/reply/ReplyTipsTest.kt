package app.parlance.feature.reply

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.Speaker
import app.parlance.core.replycheck.ReplyTipKind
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
 * Tests for on-device draft and suggestion tips in `:feature:reply` (issue #188) across Galaxy Z
 * Fold8 cover, cover sideways, and inner sizes plus fold/unfold. TEST DATA throughout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReplyTipsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var lastReplies: FakeReplyRepository

    private fun makeViewModel(
        suggestions: List<ReplySuggestion> = listOf(
            ReplySuggestion("Sounds fun — Friday works well for me.", why = "Clear and easy to answer."),
            ReplySuggestion("WHY AREN'T YOU ANSWERING ME????", why = "Test fixture only."),
        ),
    ): ReplyViewModel {
        val replies = FakeReplyRepository(ReplyOutcome.Suggestions(suggestions))
        return ReplyViewModel(
            replies.also { lastReplies = it },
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
    }

    @Test
    fun bridgeSkipsUnknownSendersAndUsesFixedMeAndThem() {
        val bubbles = listOf(
            ChatBubble(speaker = null, text = "Unknown sender message that must be skipped"),
            ChatBubble(speaker = Speaker.THEM, text = "Hey how is your week going?"),
            ChatBubble(speaker = Speaker.ME, text = "Pretty good, just wrapped up a hike!"),
        )
        val recent = ReplyTipsBridge.recentMessagesFrom(bubbles)
        assertEquals(2, recent.size)

        // Trailing ME triggers DOUBLE_TEXTING; unknown sender is never included
        val tips = ReplyTipsBridge.checkText("Still free this weekend?", bubbles)
        assertTrue(tips.any { it.kind == ReplyTipKind.DOUBLE_TEXTING })

        // Clean reply after THEM triggers zero tips
        val cleanBubbles = listOf(ChatBubble(speaker = Speaker.THEM, text = "Want to grab coffee Saturday?"))
        assertTrue(ReplyTipsBridge.checkText("Saturday morning sounds great!", cleanBubbles).isEmpty())
    }

    private fun runDraftAndSuggestionTipsFlow() {
        val vm = makeViewModel()
        composeRule.setContent {
            ParlanceTheme {
                ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = vm)
            }
        }
        composeRule.waitForIdle()

        // Get reply ideas: clean idea 0 gets NO tips; pressure/caps fixture idea 1 gets tips + dismiss works
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo()
            .performTextInput("Them: Free on Friday?")
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyTipsTags.suggestionTips(0)).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyTipsTags.suggestionTips(1)).performScrollTo().assertIsDisplayed()
        // Copy stays enabled even when a CAUTION tip is shown
        composeRule.onNodeWithTag(ReplyScreenTags.copy(1)).performScrollTo().assertIsEnabled()

        composeRule.onNodeWithTag(ReplyTipsTags.suggestionTipDismiss(1, ReplyTipKind.PRESSURE))
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReplyTipsTags.suggestionTipDismiss(1, ReplyTipKind.PRESSURE))
            .assertDoesNotExist()

        // Check my own message: live tips, highlighted preview, dismissible, never blocks Copy, redacted toString
        val draft = "Why aren't you answering me????"
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_INPUT).performScrollTo().performTextInput(draft)
        composeRule.waitForIdle()

        assertFalse(vm.state.toString().contains("Why aren't you answering"))
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_HIGHLIGHT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_TIPS).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_COPY).performScrollTo().assertIsEnabled()

        // Dismiss the pressure tip -> tip disappears, draft stays untouched (never rewritten)
        composeRule.onNodeWithTag(ReplyTipsTags.draftTipDismiss(ReplyTipKind.PRESSURE))
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(draft, vm.state.draftCheckText)
        assertTrue(vm.state.draftCheckTips.none { it.kind == ReplyTipKind.PRESSURE })
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenDraftAndSuggestionTips() = runDraftAndSuggestionTipsFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysDraftAndSuggestionTips() = runDraftAndSuggestionTipsFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenDraftAndSuggestionTips() = runDraftAndSuggestionTipsFlow()

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsDraftCheckTextAndClearDropsIt() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        val vm = makeViewModel()
        composeRule.setContent {
            ParlanceTheme {
                ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = vm)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_INPUT).performScrollTo()
            .performTextInput("Want to grab coffee? Or lunch? Or dinner? (TEST DATA)")
        composeRule.waitForIdle()

        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()

        assertEquals("Want to grab coffee? Or lunch? Or dinner? (TEST DATA)", vm.state.draftCheckText)
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_TIPS).performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_CLEAR).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("", vm.state.draftCheckText)
    }

    @Test
    @Config(qualifiers = COVER)
    fun ownMessageIsRewrittenOnlyWhenAskedAndTheChosenOneIsUsed() {
        val vm = makeViewModel(listOf(ReplySuggestion("TEST Friday at 7 works for me!", "Clear."), ReplySuggestion("TEST Count me in for Friday.", null)))
        composeRule.setContent {
            ParlanceTheme { ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = vm) }
        }
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_REWRITE).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_INPUT).performScrollTo().performTextInput("TEST friday 7 is ok")
        composeRule.waitForIdle()
        assertTrue(lastReplies.requests.isEmpty())
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_REWRITE).performScrollTo().performClick()
        composeRule.waitForIdle()
        val sent = lastReplies.requests.single()
        assertEquals("TEST friday 7 is ok", sent.draft)
        assertTrue(sent.profileFacts.isEmpty() && !sent.isOpener)
        composeRule.onNodeWithTag(ReplyTipsTags.useRewrite(1)).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("TEST Count me in for Friday.", vm.state.draftCheckText)
        assertTrue(vm.state.draftRewrites.isEmpty())
    }

    @Test
    fun askingAgainSendsWhatHeSawAndLeavesOutRepeats() {
        val vm = makeViewModel(listOf(ReplySuggestion("Would you like to get tacos on Friday night?", null)))
        vm.onConversationChange("Them: TEST what are you up to this week?")
        vm.onToneChange(app.parlance.core.gateway.ReplyTone.CUSTOM)
        vm.onCustomToneChange("TEST like a kind neighbor")
        vm.onGetReplies()
        assertEquals("TEST like a kind neighbor", lastReplies.requests.single().customTone)
        lastReplies.outcome = ReplyOutcome.Suggestions(
            listOf(
                ReplySuggestion("Would you like to get tacos on Friday night", null),
                ReplySuggestion("There's a street fair this weekend. Want to wander around it with me?", null),
            ),
        )
        vm.onGetReplies()
        assertEquals(listOf("Would you like to get tacos on Friday night?"), lastReplies.requests.last().seenIdeas)
        assertEquals(1, (vm.state.outcome as ReplyOutcome.Suggestions).suggestions.size)
        // A changed chat starts afresh.
        vm.onConversationChange("Them: TEST something else")
        vm.onGetReplies()
        assertTrue(lastReplies.requests.last().seenIdeas.isEmpty())
    }

    private fun hostHandlesFoldAndUnfoldLikeMainActivity() {
        val context = RuntimeEnvironment.getApplication()
        val packageManager = context.packageManager
        val host = packageManager.getActivityInfo(ComponentName(context, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or FOLD_CONFIG_CHANGES
        shadowOf(packageManager).addOrUpdateActivity(host)
    }

    private companion object {
        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
        const val COVER = "w475dp-h751dp"
        const val COVER_SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
    }
}
