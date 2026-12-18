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

    private fun viewModel() = ReplyViewModel(repository, handoff, inbox, captures, keyboards)

    @Test
    fun startsWithTheChatReadFromTheScreenAndTakesItOnce() {
        captures.offer(captured())

        val viewModel = viewModel()

        assertEquals("Them: Free on Friday?\nMe: Maybe! What did you have in mind?\nMe: Tacos?", viewModel.state.conversationText)
        assertEquals(listOf(Speaker.THEM, Speaker.ME, Speaker.ME), viewModel.state.messages.map { it.speaker })
        assertEquals(CaptureMethod.SCREEN_READING, viewModel.state.capturedBy)
        assertTrue(viewModel.state.canAsk)
        assertFalse(captures.hasPending())
        val next = viewModel()
        assertEquals("", next.state.conversationText)
        assertNull(next.state.capturedBy)
    }

    @Test
    fun aGuessedSenderIsFixedWithATapAndTheNoteStays() {
        captures.offer(captured(CaptureMethod.SCREENSHOT))
        val viewModel = viewModel()

        viewModel.onSwitchSpeaker(2)

        assertEquals(listOf(Speaker.THEM, Speaker.ME, Speaker.THEM), viewModel.state.messages.map { it.speaker })
        assertEquals(CaptureMethod.SCREENSHOT, viewModel.state.capturedBy)
    }

    @Test
    fun sharedTextWinsAndBothHandOffsAreEmptied() {
        captures.offer(captured())
        inbox.deliver("Them: Shared text")

        val viewModel = viewModel()

        assertEquals("Them: Shared text", viewModel.state.conversationText)
        assertNull(viewModel.state.capturedBy)
        assertFalse(captures.hasPending())
        assertNull(inbox.take())
    }

    @Test
    fun clearAndAnEmptyConversationDropTheNote() {
        captures.offer(captured())
        val viewModel = viewModel()

        viewModel.onConversationChange("Them: Free on Friday?")
        assertEquals("An edit keeps the note", CaptureMethod.SCREEN_READING, viewModel.state.capturedBy)
        viewModel.onConversationChange("")
        viewModel.onConversationChange("Them: Typed by hand")
        assertNull("Typed after emptying it, so not read from the screen", viewModel.state.capturedBy)

        captures.offer(captured())
        val another = viewModel()
        another.onClear()
        assertNull(another.state.capturedBy)
        assertEquals("", another.state.conversationText)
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
