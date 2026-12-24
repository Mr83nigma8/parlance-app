package app.parlance.feature.reply

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.WritingStyle
import app.parlance.feature.keyboard.KeyboardReadiness
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReplyViewModelTest {

    private val repository = FakeReplyRepository(
        ReplyOutcome.Suggestions(listOf(ReplySuggestion("Friday at 7 works for me!", null))),
    )
    private val handoff = ReplyHandoff()
    private val inbox = SharedConversationInbox()
    private val captures = ConversationHandoff()

    /** Made-up test data, as if read from the screen when the bubble was tapped. */
    private fun captured(method: CaptureMethod = CaptureMethod.SCREEN_READING) = CapturedConversation(
        listOf(
            CapturedMessage("Free on Friday?", CapturedSender.THEM),
            CapturedMessage("Maybe! What did you have in mind?", CapturedSender.ME),
            CapturedMessage("Tacos?", CapturedSender.NOT_SURE),
        ),
        method,
    )

    @Before
    fun useATestMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun restoreTheMainDispatcher() {
        Dispatchers.resetMain()
    }

    private val keyboards = FakeKeyboardSetup()
    private val reader = FakeChatReader()

    private fun viewModel(style: WritingStyle = WritingStyle { null }) =
        ReplyViewModel(repository, reader, handoff, inbox, captures, keyboards, FakeScreenshotPreparer(), FakeMyUsernames(), FakeChatAreaFrames(), EmptyTestVault(), style)

    @Test
    fun aTopicFromAnotherScreenStartsAChatUntilItsLeftOut() {
        inbox.deliverStart(ReplyStart(person = null, topic = "Best trip so far?"))
        val viewModel = viewModel()
        assertEquals("Best trip so far?", viewModel.state.topic)
        assertNull("Handed over once", inbox.takeStart())

        viewModel.onGetReplies()
        assertEquals("Best trip so far?", repository.requests.single().topic)
        assertTrue(repository.requests.single().isOpener)

        viewModel.onRemoveTopic()
        assertTrue(viewModel.state.ideasAreStale)
        assertFalse("Nothing left to ask about", viewModel.state.canAsk)
    }

    @Test
    fun ideasAreAskedForInTheOwnersStyleAndStillComeWithoutIt() {
        val styled = viewModel { "Short messages, mostly lowercase." }
        styled.onConversationChange("Them: Free on Friday?")
        styled.onGetReplies()
        assertEquals("Short messages, mostly lowercase.", repository.requests.single().writingStyle)

        val unreadable = viewModel { error("test: can't be read") }
        unreadable.onConversationChange("Them: Free on Friday?")
        unreadable.onGetReplies()
        assertEquals(2, repository.requests.size)
        assertNull(repository.requests.last().writingStyle)
        assertTrue(unreadable.state.outcome is ReplyOutcome.Suggestions)
    }

    @Test
    fun startsWithTheChatReadFromTheScreenAndTakesItOnce() {
        captures.offer(captured())

        val viewModel = viewModel()

        // Bubbles, not "Me:" and "Them:" lines in the text field (issue #51).
        assertEquals("", viewModel.state.conversationText)
        assertEquals(
            listOf(Speaker.THEM to "Free on Friday?", Speaker.ME to "Maybe! What did you have in mind?", Speaker.ME to "Tacos?"),
            viewModel.state.messages.map { it.speaker to it.text },
        )
        assertEquals(ChatOrigin.SCREEN_READING, viewModel.state.origin)
        assertTrue(viewModel.state.canAsk)
        assertFalse(viewModel.state.needsSorting)
        assertFalse(captures.hasPending())
        val next = viewModel()
        assertTrue(next.state.messages.isEmpty())
        assertNull(next.state.origin)
    }

    @Test
    fun aGuessedSenderIsFixedWithATapAndTheNoteStays() {
        captures.offer(captured(CaptureMethod.SCREENSHOT))
        val viewModel = viewModel()

        viewModel.onSwitchSpeaker(2)

        assertEquals(listOf(Speaker.THEM, Speaker.ME, Speaker.THEM), viewModel.state.messages.map { it.speaker })
        assertEquals(ChatOrigin.ASSIST_SCREENSHOT, viewModel.state.origin)
        viewModel.onGetReplies()
        assertEquals(
            "The reply uses the fixed sender",
            listOf(Speaker.THEM, Speaker.ME, Speaker.THEM),
            repository.requests.single().messages.map { it.speaker },
        )
        assertTrue("Nothing needed working out", reader.sortRequests.isEmpty())
    }

    @Test
    fun sharedTextWinsAndBothHandOffsAreEmptied() {
        captures.offer(captured())
        inbox.deliver("Them: Shared text")

        val viewModel = viewModel()

        assertEquals("Them: Shared text", viewModel.state.conversationText)
        assertNull(viewModel.state.origin)
        assertFalse(captures.hasPending())
        assertNull(inbox.take())
    }

    @Test
    fun typedLinesGoBelowTheChatReadFromTheScreenAndClearDropsBoth() {
        captures.offer(captured())
        val viewModel = viewModel()

        viewModel.onConversationChange("Them: Typed by hand")
        assertEquals(4, viewModel.state.messages.size)
        assertEquals(ChatBubble(Speaker.THEM, "Typed by hand"), viewModel.state.messages.last())
        viewModel.onConversationChange("")
        assertEquals("Emptying the text field keeps the chat that was read", 3, viewModel.state.messages.size)
        assertEquals(ChatOrigin.SCREEN_READING, viewModel.state.origin)

        viewModel.onClear()
        assertNull(viewModel.state.origin)
        assertTrue(viewModel.state.messages.isEmpty())
        assertFalse(viewModel.state.canClear)
    }

    @Test
    fun startsWithTheSharedConversationAndTakesItOnce() {
        inbox.deliver("Them: Free on Friday?")

        val viewModel = viewModel()

        assertEquals("Them: Free on Friday?", viewModel.state.conversationText)
        assertNull(inbox.take())
    }

    @Test
    fun asksWithTheLabelledMessagesGoalAndTone() {
        val viewModel = viewModel()
        viewModel.onConversationChange("Them: Free on Friday?\nMe: Maybe!\nThem: Tacos?")
        viewModel.onGoalChange(ReplyGoal.MAKE_PLANS)
        viewModel.onToneChange(ReplyTone.PLAYFUL)

        viewModel.onGetReplies()

        val sent = repository.requests.single()
        assertEquals(
            listOf(Speaker.THEM to "Free on Friday?", Speaker.ME to "Maybe!", Speaker.THEM to "Tacos?"),
            sent.messages.map { it.speaker to it.text },
        )
        assertEquals(ReplyGoal.MAKE_PLANS, sent.goal)
        assertEquals(ReplyTone.PLAYFUL, sent.tone)
        assertEquals(5, sent.count)
        assertEquals(repository.outcome, viewModel.state.outcome)
    }

    @Test
    fun cannotAskWithoutAMessage() {
        val viewModel = viewModel()
        assertFalse(viewModel.state.canAsk)

        viewModel.onConversationChange("   \n﻿")
        viewModel.onGetReplies()

        assertFalse(viewModel.state.canAsk)
        assertTrue(repository.requests.isEmpty())
    }

    @Test
    fun useWithKeyboardHandsTheReplyOver() {
        val viewModel = viewModel()
        viewModel.onConversationChange("Them: Free on Friday?")
        viewModel.onGetReplies()

        viewModel.onUseWithKeyboard(0)

        assertEquals(0, viewModel.state.savedForKeyboardIndex)
        assertEquals("Friday at 7 works for me!", handoff.take())
    }

    @Test
    fun theKeyboardIsCheckedWhenAReplyIsHandedOverAndWhenTheScreenComesBack() {
        keyboards.parlanceOn = false
        val viewModel = viewModel()
        viewModel.onConversationChange("Them: Free on Friday?")
        viewModel.onGetReplies()

        viewModel.onUseWithKeyboard(0)
        assertEquals(KeyboardReadiness.TURNED_OFF, viewModel.state.keyboardReadiness)

        // The owner turned Parlance Keyboard on in the phone's settings, but chose no main keyboard.
        keyboards.parlanceOn = true
        keyboards.main = null
        viewModel.onScreenResumed()
        assertEquals(KeyboardReadiness.NO_MAIN_KEYBOARD, viewModel.state.keyboardReadiness)

        keyboards.main = TEST_MAIN_KEYBOARD
        viewModel.onScreenResumed()
        assertEquals(KeyboardReadiness.READY, viewModel.state.keyboardReadiness)
    }

    @Test
    fun clearStopsARequestInFlightAndForgetsEverything() {
        val gate = CompletableDeferred<Unit>()
        repository.gate = gate
        val viewModel = viewModel()
        viewModel.onConversationChange("Them: Free on Friday?")
        viewModel.onGetReplies()
        assertTrue(viewModel.state.isLoading)
        handoff.offer("An earlier reply")

        viewModel.onClear()
        gate.complete(Unit)

        assertFalse(viewModel.state.isLoading)
        assertNull(viewModel.state.outcome)
        assertEquals("", viewModel.state.conversationText)
        assertTrue(viewModel.state.messages.isEmpty())
        assertNull(handoff.take())
    }

    @Test
    fun leavingTheScreenForgetsTheConversationButKeepsTheKeyboardReply() {
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = viewModel() as T
        }
        val viewModel = ViewModelProvider(store, factory)[ReplyViewModel::class.java]
        viewModel.onConversationChange("Them: Free on Friday?")
        viewModel.onGetReplies()
        viewModel.onUseWithKeyboard(0)

        store.clear()

        assertEquals("", viewModel.state.conversationText)
        assertNull(viewModel.state.outcome)
        assertEquals("Friday at 7 works for me!", handoff.take())
    }
}
