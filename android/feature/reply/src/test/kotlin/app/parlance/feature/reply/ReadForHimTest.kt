package app.parlance.feature.reply

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.common.TurnLog
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySpice
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.ListedApps
import app.parlance.core.model.Provenance
import app.parlance.core.vault.ConnectionVault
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
import org.robolectric.shadows.ShadowToast

/**
 * A chat the bubble's pictures were read from (2026-12-28): its ideas are written at once and come
 * first, whose profile to use stays his answer, and each app starts where he left off. TEST DATA only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp")
class ReadForHimTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val ideas = listOf(
        ReplySuggestion("TEST Thursday it is, bring the dog", "It gives a day"),
        ReplySuggestion("TEST Only if you judge fairly", null),
    )
    private val replies = FakeReplyRepository(ReplyOutcome.Suggestions(ideas))
    private val chats = ConversationHandoff()
    private val keyboard = ReplyHandoff()
    private val choices = PhoneLastChoices(RuntimeEnvironment.getApplication())
    private val turns = object : TurnLog {
        val log = mutableListOf<String>()
        override suspend fun chatRead(personId: String, unanswered: Int) {
            log += "$personId read $unanswered"
        }

        override suspend fun answered(personId: String) {
            log += "$personId answered"
        }
    }

    private fun model(vault: ConnectionVault = EmptyTestVault()) = ReplyViewModel(
        replies, FakeChatReader(), keyboard, SharedConversationInbox(), chats, FakeKeyboardSetup(),
        FakeScreenshotPreparer(), FakeMyUsernames(), FakeChatAreaFrames(), vault, lastChoices = choices, turns = turns,
    )

    private fun read(person: String? = "CanyonSage42", source: ChatSource? = ChatSource("com.android.chrome", "sdc.com", "Chrome")) = chats.offer(
        CapturedConversation(
            listOf(
                CapturedMessage("TEST I stand by my chili", CapturedSender.ME),
                CapturedMessage("TEST So when do I get to judge it?", CapturedSender.THEM),
            ),
            CaptureMethod.RECORDING,
            source = source,
            person = person,
        ),
    )

    private fun show(model: ReplyViewModel) = composeRule.setContent {
        ParlanceTheme { ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = model) }
    }

    private fun settle(done: () -> Boolean) = composeRule.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        done()
    }

    @Test
    fun theIdeasAreWrittenAtOnceAndComeFirst() {
        read()
        val model = model()
        show(model)
        composeRule.waitForIdle()

        assertEquals(2, replies.requests.single().messages.size)
        assertTrue("The name on the screen is hidden from Gemini", "CanyonSage42" in replies.requests.single().names)
        composeRule.onNodeWithText("TEST Thursday it is, bring the dog").assertIsDisplayed()
        composeRule.onNodeWithText("CanyonSage42").assertIsDisplayed()
        composeRule.onNodeWithText("SDC · 2 messages").assertIsDisplayed()
        composeRule.onNodeWithText("They wrote: TEST So when do I get to judge it?").assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.MESSAGES).assertDoesNotExist()

        composeRule.onNodeWithTag(ReplyScreenTags.SHOW_ALL).performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.MESSAGES).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.HIDE_CHAT).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.MESSAGES).assertDoesNotExist()
        assertEquals("Opening it asked Gemini nothing", 1, replies.requests.size)
    }

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun onTheInnerScreenTheChatIsBesideTheIdeas() {
        read()
        show(model())
        composeRule.waitForIdle()

        composeRule.onNodeWithText("TEST Thursday it is, bring the dog").assertIsDisplayed()
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertIsDisplayed()
    }

    @Test
    fun oneTapCopiesAnIdeaAndGoesBackToTheChat() {
        read()
        show(model())
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyScreenTags.copyAndGoBack(0)).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue("Parlance steps aside", shadowOf(composeRule.activity).isTaskMovedToBack)
        assertEquals("Copied. Touch and hold the message box, then tap Paste.", ShadowToast.getTextOfLatestToast())
        assertEquals("Every idea waits in the keyboard too", 2, keyboard.count)
        assertEquals("TEST Thursday it is, bring the dog", keyboard.peek())
    }

    @Test
    fun aChatHeAddedHimselfHasNowhereToGoBackTo() {
        read(source = null)
        show(model())
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReplyScreenTags.copyAndGoBack(0)).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.copy(0)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun hisAnswerComesBeforeTheIdeasWhenItCouldBeSomeoneHeSaved() {
        ReplyTestVault().use { people ->
            val cici = people.createPerson("TEST Cici") { facts.add(FactCategory.HOBBY, "TEST Sourdough", Provenance.USER_ENTERED) }
            people.link(cici, ListedApps.SDC, "canyonsage42")
            read()
            val model = model(people.vault)
            settle { model.state.detectedPerson != null }

            assertTrue("Nothing is written before he says who it is", replies.requests.isEmpty())
            assertTrue(model.state.waitsForPerson)
            model.onConfirmDetectedPerson()
            settle { replies.requests.isNotEmpty() && model.state.work == null }

            assertEquals(cici, model.state.selectedPerson?.id)
            assertTrue("What he saved about her goes along", replies.requests.single().profileFacts.any { it.text == "TEST Sourdough" })
            assertFalse(model.state.waitsForPerson)
            settle { turns.log.isNotEmpty() }
            assertEquals(listOf("${cici.value} read 0"), turns.log)
            model.onCopied(0)
            settle { turns.log.size == 2 }
            assertEquals("${cici.value} answered", turns.log.last())
        }
    }

    @Test
    fun notThemMeansTheirDetailsStayOut() {
        ReplyTestVault().use { people ->
            val cici = people.createPerson("TEST Cici")
            people.link(cici, ListedApps.SDC, "CanyonSage42")
            read()
            val model = model(people.vault)
            settle { model.state.detectedPerson != null }

            model.onDismissDetectedPerson()
            settle { replies.requests.isNotEmpty() }

            assertNull(model.state.selectedPerson)
            assertTrue(replies.requests.single().profileFacts.isEmpty())
        }
    }

    /** BLK shows first names. The same name is only ever a question, and never for two people or another app. */
    @Test
    fun aFirstNameIsOnlyAQuestionAndOnlyWhenItFitsOnePerson() {
        val blk = ChatSource("com.affinityapps.blk", appName = "BLK")
        fun matchFor(seed: (ReplyTestVault) -> Unit): DetectedPersonMatch? = ReplyTestVault().use { people ->
            seed(people)
            replies.requests.clear()
            read(person = "Kayla", source = blk)
            val model = model(people.vault)
            settle { model.state.detectedPerson != null || replies.requests.isNotEmpty() }
            model.state.detectedPerson
        }
        fun ReplyTestVault.known(name: String, from: Channel): ConnectionId =
            createPerson(name) { facts.add(FactCategory.NOTE, ListedApps.knownFrom(from), Provenance.USER_ENTERED) }

        val match = matchFor { it.known("kayla", ListedApps.BLK) }
        assertTrue("Asked, as a name only", match != null && match.byName)
        assertNull("Two of them", matchFor { it.known("Kayla", ListedApps.BLK); it.known("Kayla", ListedApps.BLK) })
        assertNull("Known from somewhere else", matchFor { it.known("Kayla", ListedApps.SDC) })
        assertNull("Only similar", matchFor { it.known("Kaylah", ListedApps.BLK) })
    }

    @Test
    fun aNameAloneIsNeverEnoughWhereChatsShowUsernames() {
        ReplyTestVault().use { people ->
            people.createPerson("CanyonSage42") { facts.add(FactCategory.NOTE, ListedApps.knownFrom(ListedApps.SDC), Provenance.USER_ENTERED) }
            read()
            val model = model(people.vault)
            settle { replies.requests.isNotEmpty() }
            assertNull(model.state.detectedPerson)
        }
    }

    @Test
    fun savingThemStartsFromWhatTheChatShows() {
        read()
        val onSdc = model()
        composeRule.waitForIdle()
        onSdc.onStartCreatePerson()
        val site = onSdc.state.personPicker as PersonPickerStep.CreatePerson
        assertEquals("", site.name)
        assertEquals("CanyonSage42", site.handle)
        assertEquals(ListedApps.SDC, site.platform.resolved)

        read(person = "Kayla", source = ChatSource("com.affinityapps.blk", appName = "BLK"))
        val onBlk = model()
        composeRule.waitForIdle()
        onBlk.onStartCreatePerson()
        val app = onBlk.state.personPicker as PersonPickerStep.CreatePerson
        assertEquals("BLK shows first names", "Kayla", app.name)
        assertEquals("", app.handle)
        assertEquals(ListedApps.BLK, app.platform.resolved)
    }

    @Test
    fun eachAppStartsWhereHeLeftOff() {
        read()
        val first = model()
        composeRule.waitForIdle()
        first.onGoalChange(ReplyGoal.FLIRT)
        first.onToneChange(ReplyTone.PLAYFUL)
        first.onSpiceChange(ReplySpice.HOT)
        composeRule.waitForIdle()

        read()
        val again = model()
        composeRule.waitForIdle()
        assertEquals(listOf(ReplyGoal.FLIRT, ReplyTone.PLAYFUL, ReplySpice.HOT), again.state.run { listOf(goal, tone, spice) })
        assertTrue(again.state.sameAsLastTime)
        // A goal for one awkward chat isn't a habit, and neither are his own words for a tone.
        again.onGoalChange(ReplyGoal.END_KINDLY)
        again.onToneChange(ReplyTone.CUSTOM)
        again.onCustomToneChange("TEST like a pirate")
        again.onGetReplies()
        composeRule.waitForIdle()
        assertEquals(LastChoice(ReplyGoal.FLIRT, ReplyTone.PLAYFUL, ReplySpice.HOT), choices.on(ChatSource("com.android.chrome", "sdc.com")))

        read(source = ChatSource("com.affinityapps.blk", appName = "BLK"))
        val elsewhere = model()
        composeRule.waitForIdle()
        assertEquals(ReplySpice.OFF, elsewhere.state.spice)
        assertFalse(elsewhere.state.sameAsLastTime)
        val kept = RuntimeEnvironment.getApplication().getSharedPreferences("reply_last_choices", 0).all.toString()
        assertFalse("Only the place and the choices are kept", "TEST" in kept || "CanyonSage42" in kept)
    }

    @Test
    fun theStyleOpensOnePartAtATime() {
        read()
        val model = model()
        show(model)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Hot and heavy").assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.stylePill("SPICE")).performClick()
        composeRule.onNodeWithTag(ReplyScreenTags.spice(ReplySpice.HOT)).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("Its ideas come without another tap", listOf(ReplySpice.OFF, ReplySpice.HOT), replies.requests.map { it.spice })
        composeRule.onNodeWithTag(ReplyScreenTags.STALE_BANNER).assertDoesNotExist()
        // The same choice again asks for nothing.
        composeRule.runOnIdle { model.onSpiceChange(ReplySpice.HOT) }
        assertEquals(2, replies.requests.size)
    }
}
