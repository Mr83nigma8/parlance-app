package app.parlance.feature.reply

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySpice
import app.parlance.core.gateway.ReplySuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Spice (owner request, 2026-12-27) on the reply screen. TEST DATA: invented chats, and Gemini is a fake. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SpiceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val replies = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST Friday can't come soon enough", null))))

    private val model by lazy {
        ReplyViewModel(
            replies, FakeChatReader(), ReplyHandoff(), SharedConversationInbox(), ConversationHandoff(), FakeKeyboardSetup(),
            FakeScreenshotPreparer(), FakeMyUsernames(), FakeChatAreaFrames(), EmptyTestVault(),
        )
    }

    private fun show(chat: String = "Them: TEST You have no idea what you do to me") {
        model.onConversationChange(chat)
        composeRule.setContent { ParlanceTheme { ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = model) } }
    }

    private fun tap(tag: String) = composeRule.onNodeWithTag(tag).performScrollTo().performClick()

    private fun note() = composeRule.onNodeWithTag(ReplyScreenTags.SPICE_NOTE).performScrollTo()

    private fun turnsItUpAStepAtATime() {
        show()
        composeRule.onNodeWithTag(ReplyScreenTags.spice(ReplySpice.OFF)).performScrollTo().assertIsSelected()
        tap(ReplyScreenTags.GET_IDEAS)

        tap(ReplyScreenTags.MAKE_SPICIER)
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).assertIsDisplayed()
        tap(ReplyScreenTags.MAKE_SPICIER)

        assertEquals(listOf(ReplySpice.OFF, ReplySpice.WARM_UP, ReplySpice.HOT), replies.requests.map { it.spice })
        composeRule.onNodeWithTag(ReplyScreenTags.MAKE_SPICIER).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.spice(ReplySpice.HOT)).performScrollTo().assertIsSelected()
        note().assertIsDisplayed()

        // Turned down again, the ideas on screen no longer match.
        tap(ReplyScreenTags.spice(ReplySpice.WARM_UP))
        composeRule.runOnIdle { assertTrue(model.state.ideasAreStale && !model.state.canMakeSpicier) }
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun coverScreen() = turnsItUpAStepAtATime()

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun coverScreenSideways() = turnsItUpAStepAtATime()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun innerScreen() = turnsItUpAStepAtATime()

    @Test
    fun aGoalThatCalmsThingsDownHasNone() {
        show()
        composeRule.runOnIdle { model.onSpiceChange(ReplySpice.HOT) }
        for (goal in ReplyGoal.entries) {
            composeRule.runOnIdle { model.onGoalChange(goal) }
            val fits = goal in setOf(ReplyGoal.KEEP_IT_GOING, ReplyGoal.ASK_THEM_OUT, ReplyGoal.MAKE_PLANS, ReplyGoal.FLIRT)
            composeRule.runOnIdle { assertEquals(goal.name, if (fits) ReplySpice.HOT else ReplySpice.OFF, model.state.spiceUsed) }
            val group = composeRule.onNodeWithTag(ReplyScreenTags.spice(ReplySpice.HOT))
            if (fits) group.assertExists() else group.assertDoesNotExist()
        }
    }

    @Test
    fun aFirstMessageGoesUpToWarmItUp() {
        show("Me: TEST Hi there")
        tap(ReplyScreenTags.spice(ReplySpice.HOT))
        note().assertTextEquals("First messages go up to Warm it up. Hot and heavy starts once they've written back.")

        tap(ReplyScreenTags.GET_IDEAS)
        assertEquals(ReplySpice.WARM_UP, replies.requests.single().spice)
        composeRule.onNodeWithTag(ReplyScreenTags.MAKE_SPICIER).assertDoesNotExist()

        composeRule.runOnIdle { model.onConversationChange("Me: TEST Hi there\nThem: TEST Took you long enough") }
        composeRule.runOnIdle { assertEquals(ReplySpice.HOT, model.state.spiceUsed) }
    }

    /** A refusal costs him a tap no more: the same is asked for again, one step cooler (2026-12-28). */
    @Test
    fun whenGeminiWontGoThatHotHeGetsCoolerOnes() {
        show()
        replies.blocksAbove = ReplySpice.WARM_UP
        tap(ReplyScreenTags.spice(ReplySpice.HOT))
        tap(ReplyScreenTags.GET_IDEAS)

        assertEquals(listOf(ReplySpice.HOT, ReplySpice.WARM_UP), replies.requests.map { it.spice })
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).assertExists()
        composeRule.onNodeWithTag(ReplyScreenTags.COOLED_DOWN).performScrollTo().assertTextEquals("Gemini wouldn't go as hot as you asked, so these are cooler.")
        composeRule.onNodeWithTag(ReplyScreenTags.MAKE_SPICIER).assertDoesNotExist()
        composeRule.runOnIdle { assertEquals("His own choice stays", ReplySpice.HOT, model.state.spice) }
    }

    @Test
    fun whenGeminiSaysNoAtAnyHeatItSaysSoOnce() {
        show()
        replies.outcome = ReplyOutcome.Blocked
        tap(ReplyScreenTags.spice(ReplySpice.HOT))
        tap(ReplyScreenTags.GET_IDEAS)

        assertEquals("At most three tries", ReplySpice.entries.reversed(), replies.requests.map { it.spice })
        composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo().assertTextEquals("Gemini wouldn't suggest replies for this conversation.")
    }

    @Test
    fun someoneUnder18GetsNoIdeas() {
        show()
        replies.outcome = ReplyOutcome.Under18
        tap(ReplyScreenTags.GET_IDEAS)
        composeRule.onNodeWithText("They say they're under 18", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun hisOwnMessageCanBeHeatedUpToo() {
        show()
        composeRule.runOnIdle {
            model.onSpiceChange(ReplySpice.HOT)
            model.onDraftCheckChange("TEST See you Friday")
            model.onRewriteDraft()
        }
        composeRule.runOnIdle {
            assertEquals(ReplySpice.HOT, replies.requests.single().spice)
            model.onClear()
            assertEquals(ReplySpice.OFF, model.state.spice)
            assertFalse(model.state.canMakeSpicier)
        }
    }
}
