package app.parlance.feature.reply

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.CapRecord
import app.parlance.core.gateway.CapStorage
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.GeminiKeySource
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.StoredKey
import app.parlance.core.gateway.geminiService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The reply screen on the JVM with Robolectric, on Android 17 (SDK 37). Suggestions and the phone's
 * keyboards come from test fakes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReplyScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val suggestions = ReplyOutcome.Suggestions(
        listOf(
            ReplySuggestion("Friday at 7 works for me!", "Specific and warm."),
            ReplySuggestion("Tacos on Friday sounds great.", null),
        ),
    )
    private val repository = FakeReplyRepository(suggestions)
    private val handoff = ReplyHandoff()
    private val inbox = SharedConversationInbox()
    private val keyboards = FakeKeyboardSetup()
    private lateinit var context: Context

    private var settingsOpened = 0

    private fun showScreen(replies: ReplyRepository = repository, lifecycle: HandMovedLifecycle? = null): ReplyViewModel {
        val viewModel = ReplyViewModel(replies, FakeChatReader(), handoff, inbox, ConversationHandoff(), keyboards, FakeScreenshotPreparer(), FakeMyUsernames(), FakeChatAreaFrames(), EmptyTestVault())
        hunted = viewModel
        HuntLog.start()
        composeRule.setContent {
            context = LocalContext.current
            CompositionLocalProvider(LocalLifecycleOwner provides (lifecycle ?: LocalLifecycleOwner.current)) {
                ParlanceTheme {
                    ReplyScreen(onBack = {}, onOpenSettings = { settingsOpened++ }, viewModel = viewModel)
                }
            }
        }
        return viewModel
    }

    /** Pastes a chat, gets ideas, and taps Use with Parlance Keyboard under suggestion [index]. */
    private fun handToKeyboard(index: Int) {
        typeConversation("Them: Free on Friday?")
        getReplyIdeas()
        lookFor(index)
        composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(index)).performScrollTo().performClick()
    }

    private var hunted: ReplyViewModel? = null

    private var before = ""

    private fun place(tag: String): String = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().joinToString { node ->
        val disabled = androidx.compose.ui.semantics.SemanticsProperties.Disabled in node.config
        "$tag at ${node.boundsInRoot} size=${node.size} disabled=$disabled"
    }

    private fun scrolls(): String = composeRule.onAllNodes(androidx.compose.ui.test.hasScrollAction()).fetchSemanticsNodes().joinToString { node ->
        node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)
            ?.let { "scrolled ${it.value()} of ${it.maxValue()} in ${node.boundsInRoot}" } ?: "sideways"
    }

    private fun lookFor(index: Int) {
        val there = composeRule.onAllNodesWithTag(ReplyScreenTags.useWithKeyboard(index)).fetchSemanticsNodes().size
        val vm = hunted
        if (there == 1 || vm == null) return
        println("HUNT there=$there taps=${vm.taps} outcome=${vm.state.outcome} work=${vm.state.work} requests=${repository.requests.size} canAsk=${vm.state.canAsk}")
        HuntLog.all().forEach { println("HUNT log $it") }
        val level = runCatching {
            val file = Class.forName("androidx.compose.runtime.SnapshotStateKt__DerivedStateKt")
            val field = file.getDeclaredField("calculationBlockNestedLevel").apply { isAccessible = true }.get(null)
            val ref = field.javaClass.methods.first { it.name == "get" && it.parameterCount == 0 }.invoke(field)
            ref?.javaClass?.declaredFields?.joinToString { f -> f.isAccessible = true; "${f.name}=${f.get(ref)}" }
        }
        println("HUNT derived level: $level")
        println("HUNT after: ${place(ReplyScreenTags.GET_IDEAS)} | ${place(ReplyScreenTags.CONVERSATION)} | ${scrolls()} | clock ${composeRule.mainClock.currentTime}")
        println("HUNT threads: ${Thread.getAllStackTraces().keys.filter { it.isAlive }.map { "${it.name}:${it.state}" }}")
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performClick()
        println("HUNT second tap: taps=${vm.taps} outcome=${vm.state.outcome} ${place(ReplyScreenTags.GET_IDEAS)} | ${scrolls()}")
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        println("HUNT third tap: taps=${vm.taps} outcome=${vm.state.outcome} ${place(ReplyScreenTags.GET_IDEAS)} | ${scrolls()}")
        error("HUNT caught")
    }

    @Test
    fun hunt00() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt01() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt02() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt03() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt04() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt05() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt06() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt07() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt08() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt09() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt10() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt11() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt12() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt13() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt14() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt15() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt16() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt17() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt18() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt19() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt20() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt21() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt22() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt23() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt24() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt25() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt26() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt27() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt28() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt29() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt30() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt31() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt32() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt33() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt34() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt35() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt36() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt37() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt38() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt39() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt40() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt41() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt42() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt43() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt44() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt45() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt46() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt47() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt48() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt49() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt50() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt51() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt52() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt53() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt54() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt55() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt56() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt57() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt58() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    @Test
    fun hunt59() {
        showScreen()
        handToKeyboard(1)
        guide()
    }

    private fun guide() = composeRule.onNodeWithTag(ReplyScreenTags.KEYBOARD_GUIDE).performScrollTo()

    private fun typeConversation(text: String) {
        composeRule.onNodeWithTag(ReplyScreenTags.CONVERSATION).performTextInput(text)
    }

    private fun getReplyIdeas() {
        HuntLog.add("scrolls")
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
        HuntLog.add("tapped")
    }

    private fun clipboardText(): String? =
        context.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.toString()

    @Test
    fun whatNowSetsTheGoalThatFits() {
        val viewModel = showScreen()
        typeConversation("Them: TEST Are you free on Friday?")
        composeRule.runOnIdle { viewModel.onGoalChange(ReplyGoal.END_KINDLY) }
        // It's worked out off the main thread.
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithTag(ReplyScreenTags.USE_GOAL).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag(ReplyScreenTags.USE_GOAL).performScrollTo().assertTextEquals("Set the goal: Keep it going").performClick()
        composeRule.runOnIdle { assertEquals(ReplyGoal.KEEP_IT_GOING, viewModel.state.goal) }
        composeRule.onNodeWithTag(ReplyScreenTags.USE_GOAL).assertDoesNotExist()
        assertEquals("Nothing was sent", 0, repository.requests.size)
    }

    @Test
    fun pasteChooseAGoalAndToneThenCopyASuggestion() {
        showScreen()

        typeConversation("Them: Free on Friday?\nMe: Maybe! What did you have in mind?\nThem: Tacos?")
        composeRule.onNodeWithText("Make plans").performScrollTo().performClick()
        composeRule.onNodeWithText("Playful").performScrollTo().performClick()
        getReplyIdeas()

        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).performScrollTo()
            .assert(hasAnyDescendant(hasText("Friday at 7 works for me!")))
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(1)).performScrollTo()
            .assert(hasAnyDescendant(hasText("Tacos on Friday sounds great.")))
        val sent = repository.requests.single()
        assertEquals(
            listOf(
                Speaker.THEM to "Free on Friday?",
                Speaker.ME to "Maybe! What did you have in mind?",
                Speaker.THEM to "Tacos?",
            ),
            sent.messages.map { it.speaker to it.text },
        )
        assertEquals(ReplyGoal.MAKE_PLANS, sent.goal)
        assertEquals(ReplyTone.PLAYFUL, sent.tone)

        composeRule.onNodeWithTag(ReplyScreenTags.copy(0)).performScrollTo().assertTextEquals("Copy").performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.copy(0)).assertTextEquals("Copied")
        assertEquals("Friday at 7 works for me!", clipboardText())
    }

    @Test
    fun withoutAKeyItSaysToAddOneInSettingsAndSendsNothing() {
        // The app's real Gemini client, with no key saved yet. Nothing can leave the phone.
        val noKey = object : GeminiKeySource {
            override suspend fun storedKey(): StoredKey = StoredKey.Missing
        }
        val counts = object : CapStorage {
            var record: CapRecord? = null

            override fun read(): CapRecord? = record

            override fun write(record: CapRecord) {
                this.record = record
            }
        }
        showScreen(geminiService(noKey, DailyRequestCap(counts)))

        typeConversation("Them: Free on Friday?")
        getReplyIdeas()

        composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo()
            .assertTextEquals("Add your Gemini API key in Settings to get reply ideas.")
        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).assertDoesNotExist()
        assertNull("Nothing was counted, because nothing was sent", counts.record)
        composeRule.onNodeWithTag(ReplyScreenTags.OPEN_SETTINGS).performScrollTo().performClick()
        assertEquals(1, settingsOpened)
    }

    @Test
    fun theGearOpensSettings() {
        showScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.SETTINGS).performClick()
        assertEquals(1, settingsOpened)
    }

    @Test
    fun explainsProblemsInPlainWords() {
        showScreen()
        typeConversation("Them: Free on Friday?")
        val cases = listOf(
            ReplyOutcome.NoKey to "Add your Gemini API key in Settings to get reply ideas.",
            ReplyOutcome.KeyUnreadable to "Parlance can't read your saved Gemini key. Open Settings and paste your key again.",
            ReplyOutcome.KeyRejected to "Gemini didn't accept your API key. Open Settings to test it, or paste it again.",
            ReplyOutcome.DailyLimitReached(1) to
                "You've used today's limit of 1 request. The count starts again at midnight, or you can raise the limit in Settings.",
            ReplyOutcome.DailyLimitReached(50) to
                "You've used today's limit of 50 requests. The count starts again at midnight, or you can raise the limit in Settings.",
            ReplyOutcome.QuotaExhausted to
                "Gemini says your key is out of quota or credit, or billing isn't set up for it. Check aistudio.google.com/billing, or try again later.",
            ReplyOutcome.NoConnection to "Couldn't reach Gemini. Check your internet connection and try again.",
            ReplyOutcome.NeedsUpdate to "Gemini refused Parlance's request, so Parlance needs an update. Tell Claude what happened.",
            ReplyOutcome.Blocked to "Gemini wouldn't suggest replies for this conversation.",
            ReplyOutcome.Unavailable to "Reply ideas aren't available right now. Try again in a moment.",
        )

        for ((outcome, message) in cases) {
            repository.outcome = outcome
            getReplyIdeas()
            composeRule.onNodeWithTag(ReplyScreenTags.PROBLEM).performScrollTo().assertTextEquals(message)
            val fixedInSettings = outcome == ReplyOutcome.NoKey || outcome == ReplyOutcome.KeyUnreadable ||
                outcome == ReplyOutcome.KeyRejected || outcome is ReplyOutcome.DailyLimitReached
            if (fixedInSettings) {
                composeRule.onNodeWithTag(ReplyScreenTags.OPEN_SETTINGS).assertExists()
            } else {
                composeRule.onNodeWithTag(ReplyScreenTags.OPEN_SETTINGS).assertDoesNotExist()
            }
        }
    }

    @Test
    fun namesToHideGoWithTheRequest() {
        val viewModel = showScreen()
        typeConversation("Them: Hi, it's Jordan!")
        composeRule.onNodeWithTag(ReplyScreenTags.NAMES).performScrollTo().performTextInput("Jordan Lee, Sam")
        getReplyIdeas()

        assertEquals(listOf("Jordan Lee", "Sam"), repository.requests.single().names)
        assertFalse("Jordan" in viewModel.state.toString())

        composeRule.onNodeWithTag(ReplyScreenTags.CLEAR).performClick()
        assertEquals("", viewModel.state.namesText)
    }

    @Test
    fun theButtonWaitsForAMessage() {
        showScreen()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().assertIsNotEnabled()

        typeConversation("Them: Free on Friday?")

        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().assertIsEnabled()
    }

    @Test
    fun tappingALabelledMessageSwitchesWhoSentItAndTheLabel() {
        val viewModel = showScreen()
        typeConversation("Them: Free on Friday?\nMe: Maybe! What did you have in mind?")
        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).performScrollTo().assertTextContains("Me")

        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).assertTextContains("Them")
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Them")
        // Labels typed by hand are rewritten, so the text says the same as the bubbles.
        assertEquals("Them: Free on Friday?\nThem: Maybe! What did you have in mind?", viewModel.state.conversationText)
    }

    @Test
    fun unlabelledLinesNeedNoLabelsAndATapChoosesWithoutTouchingTheText() {
        val viewModel = showScreen()
        // The old instruction to start each line with "Me:" or "Them:" is gone (issue #51).
        composeRule.onNodeWithText("Start each line", substring = true).assertDoesNotExist()
        typeConversation("Free on Friday?\nMaybe! What did you have in mind?")
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).performScrollTo().assertTextContains("Not sure yet")
        composeRule.onNodeWithTag(ReplyScreenTags.SORT_SENDERS).performScrollTo().assertIsEnabled()
        composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().assertIsEnabled()

        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).performScrollTo().performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).assertTextContains("Me")
        assertEquals("Free on Friday?\nMaybe! What did you have in mind?", viewModel.state.conversationText)
    }

    @Test
    fun whyThisWorksShowsTheExplanationOnRequest() {
        showScreen()
        typeConversation("Them: Free on Friday?")
        getReplyIdeas()
        composeRule.onNodeWithText("Specific and warm.").assertDoesNotExist()

        composeRule.onNodeWithTag(ReplyScreenTags.why(0)).performScrollTo().performClick()

        composeRule.onNodeWithText("Specific and warm.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun useWithParlanceKeyboardCanBeTappedUnderEverySuggestion() {
        showScreen()
        typeConversation("Them: Free on Friday?")
        getReplyIdeas()

        listOf(0, 1).forEach { index ->
            composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(index)).performScrollTo()
                .assertTextEquals("Use with Parlance Keyboard")
                .assertIsEnabled()
        }
        composeRule.onNodeWithTag(ReplyScreenTags.KEYBOARD_GUIDE).assertDoesNotExist()
    }

    @Test
    fun whenTheKeyboardIsReadyTheReplyWaitsWithHowToInsertIt() {
        showScreen()

        handToKeyboard(1)

        composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(1)).assertTextEquals("Ready for Parlance Keyboard")
        composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(0)).assertTextEquals("Use with Parlance Keyboard")
        guide().assert(hasAnyDescendant(hasText("Tap Insert reply", substring = true)))
        composeRule.onNodeWithTag(ReplyScreenTags.OPEN_KEYBOARD_LIST).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.CHOOSE_MAIN_KEYBOARD).assertDoesNotExist()
        assertEquals("Tacos on Friday sounds great.", handoff.peek())
    }

    @Test
    fun choosingAnotherSuggestionHandsThatOneOverInstead() {
        showScreen()
        handToKeyboard(1)

        composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(0)).performScrollTo().performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(0)).assertTextEquals("Ready for Parlance Keyboard")
        composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(1)).assertTextEquals("Use with Parlance Keyboard")
        assertEquals("Friday at 7 works for me!", handoff.peek())
    }

    @Test
    fun whenTheKeyboardIsOffTheStepsToTurnItOnAppear() {
        keyboards.parlanceOn = false
        showScreen()

        handToKeyboard(0)

        guide().assert(hasAnyDescendant(hasText("Turn on Parlance Keyboard first (just once)")))
            .assert(hasAnyDescendant(hasText("tap General management, then Keyboard list and default", substring = true)))
        composeRule.onNodeWithTag(ReplyScreenTags.OPEN_KEYBOARD_LIST).performScrollTo().performClick()

        val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Settings.ACTION_INPUT_METHOD_SETTINGS, opened.action)
        assertEquals("The reply waits while the keyboard is turned on", "Friday at 7 works for me!", handoff.peek())
    }

    @Test
    fun withoutAMainKeyboardItSuggestsChoosingOneInSettings() {
        keyboards.main = null
        showScreen()

        handToKeyboard(0)

        guide().assert(hasAnyDescendant(hasText("Tap Insert reply", substring = true)))
            .assert(hasAnyDescendant(hasText("choose your main keyboard in Settings", substring = true)))
        composeRule.onNodeWithTag(ReplyScreenTags.CHOOSE_MAIN_KEYBOARD).performScrollTo().performClick()
        assertEquals(1, settingsOpened)
    }

    @Test
    fun turningTheKeyboardOnIsNoticedWhenTheOwnerComesBack() {
        keyboards.parlanceOn = false
        val lifecycle = HandMovedLifecycle()
        showScreen(lifecycle = lifecycle)
        handToKeyboard(0)
        composeRule.onNodeWithTag(ReplyScreenTags.OPEN_KEYBOARD_LIST).assertExists()

        // The owner goes to the phone's keyboard list, turns Parlance Keyboard on, and comes back.
        composeRule.runOnIdle { lifecycle.registry.currentState = Lifecycle.State.STARTED }
        keyboards.parlanceOn = true
        composeRule.runOnIdle { lifecycle.registry.currentState = Lifecycle.State.RESUMED }

        composeRule.onNodeWithTag(ReplyScreenTags.OPEN_KEYBOARD_LIST).assertDoesNotExist()
        guide().assert(hasAnyDescendant(hasText("Tap Insert reply", substring = true)))
    }

    @Test
    fun clearForgetsTheConversationSuggestionsAndKeyboardReply() {
        val viewModel = showScreen()
        typeConversation("Them: Free on Friday?")
        getReplyIdeas()
        composeRule.onNodeWithTag(ReplyScreenTags.useWithKeyboard(0)).performScrollTo().performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.CLEAR).performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.suggestion(0)).assertDoesNotExist()
        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertDoesNotExist()
        assertEquals("", viewModel.state.conversationText)
        assertNull(handoff.take())
    }

    @Test
    fun aSharedConversationIsReadyToUse() {
        inbox.deliver("Them: Free on Friday?\nMe: Maybe!")

        showScreen()

        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Free on Friday?")
        composeRule.onNodeWithTag(ReplyScreenTags.message(1)).assertTextContains("Me")
    }

    @Test
    fun pasteAddsTheClipboardText() {
        val viewModel = showScreen()
        composeRule.runOnIdle {
            context.getSystemService(ClipboardManager::class.java)!!
                .setPrimaryClip(ClipData.newPlainText("chat", "Them: Free on Friday?"))
        }

        composeRule.onNodeWithTag(ReplyScreenTags.PASTE).performScrollTo().performClick()

        composeRule.onNodeWithTag(ReplyScreenTags.message(0)).assertTextContains("Free on Friday?")
        assertEquals("Them: Free on Friday?", viewModel.state.conversationText)
    }
}

/** TEST FAKE: a screen lifecycle the test moves by hand, in place of the activity's. It starts resumed. */
class HandMovedLifecycle : LifecycleOwner {
    val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }

    override val lifecycle: Lifecycle get() = registry
}
