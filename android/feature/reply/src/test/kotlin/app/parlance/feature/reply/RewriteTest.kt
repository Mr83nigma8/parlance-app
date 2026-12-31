package app.parlance.feature.reply

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ProfileHandoff
import app.parlance.core.common.ProfileLine
import app.parlance.core.common.RecordedProfile
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.AboutNote
import app.parlance.core.gateway.AboutUser
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySpice
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.RewriteKind
import app.parlance.core.gateway.RewriteTurn
import app.parlance.core.vault.ConnectionVault
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * His own message, turned into ones that fit them (owner request, 2026-12-30: it had felt like a grammar
 * correction that never looked at the profile). TEST DATA: everyone is invented, and Gemini is a fake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp")
class RewriteTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val idea = "TEST u into board games? im undefeated lol we should play"
    private val corrected = ReplySuggestion("TEST You into board games? I'm undefeated, lol. We should play.", "TEST Fixed the grammar.", RewriteKind.YOURS)
    private val soup = ReplySuggestion("TEST Rainy days, soup and a rematch you'll never win. I'm in.", "TEST Builds on their rainy days.", RewriteKind.THEM)
    private val bold = ReplySuggestion("TEST Fair warning: I haven't lost a board game since 2019.", "TEST One confident line.", RewriteKind.FRESH)
    private val note = AboutNote("TEST Hosts a game night", "What I'm into")

    private val replies = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST Soup first or games first?", "TEST Easy to answer."))))
    private val profiles = ProfileHandoff()
    private var notes = listOf(note)

    private fun model(vault: ConnectionVault = EmptyTestVault()) = ReplyViewModel(
        replies, FakeChatReader(), ReplyHandoff(), SharedConversationInbox(), ConversationHandoff(), FakeKeyboardSetup(),
        FakeScreenshotPreparer(), FakeMyUsernames(), FakeChatAreaFrames(), vault,
        profiles = profiles,
        aboutUser = AboutUser { notes },
    )

    /** Someone's profile the bubble read, so there are ideas already and an app to go back to. */
    private fun offerProfile() = profiles.offer(
        RecordedProfile(
            lines = listOf(ProfileLine("nickname", "TEST Robin"), ProfileLine("note", "TEST Rainy days are for soup and board games")),
            username = "TEST_robin",
            source = ChatSource("com.example.blk", appName = "TEST App"),
        ),
    )

    private fun rewrites(vararg which: ReplySuggestion) = ReplyOutcome.Suggestions(which.toList())

    private fun settle(done: () -> Boolean) = composeRule.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        done()
    }

    @Test
    fun theirProfileAndWhatParlanceKnowsAboutHimGoAlong() {
        offerProfile()
        val model = model()
        assertEquals("Ideas know him too", listOf(note), replies.requests.single().about)
        replies.outcome = rewrites(soup, bold)
        model.onDraftCheckChange(idea)
        model.onRewriteDraft()

        val sent = replies.requests.last()
        assertEquals(idea, sent.draft)
        assertTrue(sent.fromProfile)
        assertEquals(listOf("TEST Robin", "TEST Rainy days are for soup and board games"), sent.profileFacts.map { it.text })
        assertEquals(listOf(note), sent.about)
        assertTrue("Their username stays hidden", "TEST_robin" in sent.names)
        assertNull(sent.turn)
        assertEquals(listOf(soup, bold), model.state.draftRewrites)
        assertFalse("undefeated" in model.state.toString())
    }

    @Test
    fun hisOwnSentenceCorrectedIsNeverARewrite() {
        val model = model()
        model.onDraftCheckChange(idea)
        replies.outcome = rewrites(corrected, soup, bold)
        model.onRewriteDraft()
        assertEquals(listOf(soup, bold), model.state.draftRewrites)
        assertEquals(1, replies.requests.size)

        // Nothing but his own sentence again: Gemini is asked once more, and told what he has seen.
        model.onDraftCheckChange("$idea sometime")
        replies.first += rewrites(corrected)
        replies.outcome = rewrites(soup)
        model.onRewriteDraft()
        assertEquals(3, replies.requests.size)
        assertEquals(listOf(corrected.text), replies.requests.last().seenIdeas)
        assertEquals(listOf(soup), model.state.draftRewrites)

        // Still nothing better: what there is, rather than an endless loop or an empty screen.
        model.onDraftCheckChange(idea)
        replies.outcome = rewrites(corrected)
        model.onRewriteDraft()
        assertEquals(5, replies.requests.size)
        assertEquals(listOf(corrected), model.state.draftRewrites)
    }

    @Test
    fun askingAgainOrAnotherWayGivesDifferentOnes() {
        val model = model()
        model.onDraftCheckChange(idea)
        replies.outcome = rewrites(soup)
        model.onRewriteDraft()
        replies.outcome = rewrites(soup, bold)
        model.onRewriteDraft(RewriteTurn.SHORTER)

        assertEquals(RewriteTurn.SHORTER, replies.requests.last().turn)
        assertEquals(listOf(soup.text), replies.requests.last().seenIdeas)
        assertEquals("One he has seen isn't shown again", listOf(bold), model.state.draftRewrites)

        model.onRewriteDraft(RewriteTurn.FUNNIER)
        assertEquals(listOf(soup.text, bold.text), replies.requests.last().seenIdeas)

        // Another message starts afresh.
        model.onDraftCheckChange("TEST something else entirely")
        model.onRewriteDraft()
        assertTrue(replies.requests.last().seenIdeas.isEmpty())
        model.onClear()
        assertEquals("", model.state.draftCheckText)
        assertTrue(model.state.draftRewrites.isEmpty())
    }

    @Test
    fun aCoolerRewriteIsBetterThanNone() {
        val model = model()
        model.onSpiceChange(ReplySpice.HOT)
        model.onDraftCheckChange(idea)
        replies.blocksAbove = ReplySpice.OFF
        replies.outcome = rewrites(soup)
        model.onRewriteDraft()
        assertEquals(listOf(ReplySpice.HOT, ReplySpice.WARM_UP, ReplySpice.OFF), replies.requests.map { it.spice })
        assertEquals(listOf(soup), model.state.draftRewrites)
    }

    /** Wrong-person protection: only what he confirmed about her goes along, and never into someone else's chat. */
    @Test
    fun onlyConfirmedDetailsGoAlongAndAnAnswerForSomeoneElseIsDropped() {
        ReplyTestVault().use { people ->
            val cici = people.seedCici()
            val model = model(people.vault)
            model.onSelectPerson(cici)
            settle { model.state.selectedPerson?.id == cici }
            replies.outcome = rewrites(soup, bold)
            replies.gate = CompletableDeferred()
            model.onDraftCheckChange(idea)
            model.onRewriteDraft()
            settle { replies.requests.isNotEmpty() }

            val told = replies.requests.single().profileFacts.map { it.text }
            assertTrue(ReplyTestPeople.CICI_HOBBY in told)
            assertFalse(ReplyTestPeople.CICI_UNCONFIRMED_SECRET in told)
            assertTrue("Her name is hidden", ReplyTestPeople.CICI_REAL in replies.requests.single().names)

            model.onClearPerson()
            replies.gate!!.complete(Unit)
            settle { model.state.work == null }
            assertTrue("These were written for her", model.state.draftRewrites.isEmpty())

            replies.gate = null
            model.onRewriteDraft()
            settle { model.state.draftRewrites.isNotEmpty() }
            assertTrue("Nobody is chosen now", replies.requests.last().profileFacts.isEmpty())
            model.onSelectPerson(cici)
            assertTrue("And these weren't written for her", model.state.draftRewrites.isEmpty())
        }
    }

    // ---- On the screen ----

    private var openedAboutYou = 0

    private fun show(model: ReplyViewModel) = composeRule.setContent {
        ParlanceTheme { ReplyScreen(onBack = {}, onOpenSettings = {}, onOpenAboutYou = { openedAboutYou++ }, viewModel = model) }
    }

    private fun typesAnIdeaAndTakesOneBack() {
        offerProfile()
        val model = model()
        show(model)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_REWRITE).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_INPUT).performScrollTo().performTextInput(idea)
        replies.outcome = rewrites(soup, bold)
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_REWRITE).performScrollTo().performClick()
        composeRule.waitForIdle()

        // The keyboard is out of the way, and what came back is in view.
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_INPUT).assertIsNotFocused()
        composeRule.onNodeWithText("Made for them").assertIsDisplayed()
        composeRule.onNodeWithText(soup.text).assertIsDisplayed()
        composeRule.onNodeWithText("TEST Builds on their rainy days.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("A fresh take").performScrollTo().assertIsDisplayed()

        val flirtier = composeRule.onNodeWithTag(ReplyTipsTags.rewriteTurn(RewriteTurn.FLIRTIER)).performScrollTo()
        assertTrue(
            "Where he is once he has read them",
            flirtier.getUnclippedBoundsInRoot().top >= composeRule.onNodeWithTag(ReplyTipsTags.rewrite(1)).getUnclippedBoundsInRoot().bottom,
        )
        flirtier.performClick()
        composeRule.waitForIdle()
        assertEquals(RewriteTurn.FLIRTIER, replies.requests.last().turn)

        composeRule.onNodeWithTag(ReplyTipsTags.rewriteGoBack(0)).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue("Parlance steps aside", shadowOf(composeRule.activity).isTaskMovedToBack)
        assertEquals("Copied. Touch and hold the message box, then tap Paste.", ShadowToast.getTextOfLatestToast())
        assertEquals(0, model.state.copiedRewrite)
    }

    @Test
    fun coverScreen() = typesAnIdeaAndTakesOneBack()

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun coverScreenSideways() = typesAnIdeaAndTakesOneBack()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun innerScreen() = typesAnIdeaAndTakesOneBack()

    @Test
    fun anIdeaCanBeEditedInHisOwnWords() {
        offerProfile()
        val model = model()
        show(model)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyScreenTags.edit(0)).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("TEST Soup first or games first?", model.state.draftCheckText)
        composeRule.onNodeWithText("Say it in your words").assertIsDisplayed()
        assertEquals("Editing asks Gemini nothing", 1, replies.requests.size)
    }

    /** His recording, 2026-12-30: the box kept the cursor, so the keyboard came back over the ideas. */
    @Test
    fun comingBackToParlanceDoesntBringTheKeyboardBack() {
        show(model())
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_INPUT).performScrollTo().performTextInput(idea)
        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_INPUT).assertIsFocused()

        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyTipsTags.DRAFT_INPUT).performScrollTo().assertIsNotFocused()
        composeRule.onNodeWithText(idea).assertIsDisplayed()
    }

    @Test
    fun aboutYouIsOfferedOnlyWhileParlanceKnowsNothing() {
        notes = emptyList()
        val model = model()
        show(model)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReplyScreenTags.ABOUT_YOU).performScrollTo().performClick()
        assertEquals(1, openedAboutYou)

        notes = listOf(note)
        composeRule.runOnIdle { model.onScreenResumed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReplyScreenTags.ABOUT_YOU).assertDoesNotExist()
    }
}
