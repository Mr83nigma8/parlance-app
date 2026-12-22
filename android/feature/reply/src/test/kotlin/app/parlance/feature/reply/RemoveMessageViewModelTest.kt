package app.parlance.feature.reply

import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.SenderSortOutcome
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.Speaker.ME
import app.parlance.core.gateway.Speaker.THEM
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Removing a stray message, with Undo (issue #57). Gemini is a test fake, and every chat here is
 * made-up test data: "Today" plays the stray line, such as a date between messages.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class RemoveMessageViewModelTest {

    private val repository = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("Tacos at 7 then!", null))))
    private val reader = FakeChatReader(
        readOutcome = ChatReadOutcome.Read(
            listOf(
                ConversationMessage(THEM, "Free on Friday?"),
                ConversationMessage(THEM, "Today"),
                ConversationMessage(ME, "Maybe! What did you have in mind?"),
            ),
        ),
    )

    @Before
    fun useATestMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun restoreTheMainDispatcher() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = ReplyViewModel(
        repository,
        reader,
        ReplyHandoff(),
        SharedConversationInbox(),
        ConversationHandoff(),
        FakeKeyboardSetup(),
        FakeScreenshotPreparer(),
        FakeMyUsernames(),
        FakeChatAreaFrames(),
        EmptyTestVault(),
    )

    /** Picks and reads two screenshots, which the fake reads as three messages, "Today" among them. */
    private fun readScreenshots(): ReplyViewModel = viewModel().apply {
        onScreenshotsPicked(testPictures(2))
        onReadScreenshots()
    }

    private val ReplyViewModel.bubbles: List<Pair<Speaker?, String>>
        get() = state.messages.map { it.speaker to it.text }

    @Test
    fun aRemovedMessageIsLeftOutOfReplyIdeas() {
        val viewModel = readScreenshots()

        viewModel.onRemoveMessage(1)

        assertEquals(listOf(THEM to "Free on Friday?", ME to "Maybe! What did you have in mind?"), viewModel.bubbles)
        viewModel.onGetReplies()
        assertEquals(
            listOf(THEM to "Free on Friday?", ME to "Maybe! What did you have in mind?"),
            repository.requests.single().messages.map { it.speaker to it.text },
        )
    }

    @Test
    fun undoPutsItBackWhereItWasWithItsSender() {
        val viewModel = readScreenshots()
        val before = viewModel.bubbles

        viewModel.onRemoveMessage(1)
        assertNotNull("Undo is offered", viewModel.state.undoableRemoval)
        viewModel.onUndoRemoval()

        assertEquals(before, viewModel.bubbles)
        assertNull("Undo works once", viewModel.state.undoableRemoval)
        assertTrue("Removing and undoing send nothing", reader.readings.size == 1 && repository.requests.isEmpty())
    }

    @Test
    fun anUnlabelledLineLeavesTheTextAndLaterDecisionsMoveUpWithTheirLines() {
        val viewModel = viewModel()
        viewModel.onConversationChange("Free on Friday?\n\nToday\nMaybe!")
        viewModel.onSwitchSpeaker(2) // "Maybe!" is the owner's.

        viewModel.onRemoveMessage(1)

        assertEquals("Free on Friday?\n\nMaybe!", viewModel.state.conversationText)
        assertEquals(listOf(null to "Free on Friday?", ME to "Maybe!"), viewModel.bubbles)

        viewModel.onUndoRemoval()

        assertEquals("Free on Friday?\n\nToday\nMaybe!", viewModel.state.conversationText)
        assertEquals(listOf(null to "Free on Friday?", null to "Today", ME to "Maybe!"), viewModel.bubbles)
    }

    @Test
    fun aLabelledLineIsRemovedWithoutChangingAnyOtherSender() {
        val viewModel = viewModel()
        // "ok" is the other person's because the label above it says so.
        viewModel.onConversationChange("Them: Free on Friday?\nok\nMe: Maybe!")

        viewModel.onRemoveMessage(0)

        assertEquals(listOf(THEM to "ok", ME to "Maybe!"), viewModel.bubbles)
        assertEquals("Them: ok\nMe: Maybe!", viewModel.state.conversationText)
    }

    @Test
    fun aLineBelowTheReadChatIsRemovedFromTheText() {
        val viewModel = readScreenshots()
        viewModel.onConversationChange("Tacos?")

        viewModel.onRemoveMessage(3)

        assertEquals("", viewModel.state.conversationText)
        assertEquals(3, viewModel.state.messages.size)
    }

    @Test
    fun anyOtherChangeOrARequestEndsTheUndo() {
        val viewModel = readScreenshots()

        viewModel.onRemoveMessage(1)
        viewModel.onSwitchSpeaker(0)
        assertNull("A tap on another message ends it", viewModel.state.undoableRemoval)
        viewModel.onUndoRemoval()
        assertEquals("Nothing comes back", 2, viewModel.state.messages.size)

        viewModel.onRemoveMessage(0)
        viewModel.onConversationChange("Tacos?")
        assertNull("Typing ends it", viewModel.state.undoableRemoval)

        viewModel.onRemoveMessage(0)
        viewModel.onGetReplies()
        assertNull("Asking Gemini ends it", viewModel.state.undoableRemoval)
    }

    @Test
    fun onlyTheLatestRemovalCanBeUndoneAndItsOfferCanRunOut() {
        val viewModel = readScreenshots()

        viewModel.onRemoveMessage(0)
        val first = viewModel.state.undoableRemoval!!
        viewModel.onRemoveMessage(0)
        val second = viewModel.state.undoableRemoval!!
        assertTrue(second != first)

        viewModel.onRemovalSettled(first)
        assertEquals("An old offer running out changes nothing", second, viewModel.state.undoableRemoval)
        viewModel.onUndoRemoval()
        assertEquals(listOf(THEM to "Today", ME to "Maybe! What did you have in mind?"), viewModel.bubbles)

        viewModel.onRemoveMessage(0)
        viewModel.onRemovalSettled(viewModel.state.undoableRemoval!!)
        assertNull(viewModel.state.undoableRemoval)
        viewModel.onUndoRemoval()
        assertEquals(listOf(ME to "Maybe! What did you have in mind?"), viewModel.bubbles)
    }

    @Test
    fun messagesStayWhileGeminiWorksOutTheirSenders() {
        val gate = CompletableDeferred<Unit>()
        reader.gate = gate
        reader.sortAnswer = { SenderSortOutcome.Sorted(listOf(THEM, THEM, ME)) }
        val viewModel = viewModel()
        viewModel.onConversationChange("Free on Friday?\nToday\nMaybe!")

        viewModel.onSortSenders()
        assertFalse(viewModel.state.canRemoveMessages)
        viewModel.onRemoveMessage(1)
        assertEquals(3, viewModel.state.messages.size)

        gate.complete(Unit)
        assertTrue(viewModel.state.canRemoveMessages)
        viewModel.onRemoveMessage(1)
        assertEquals(listOf(THEM to "Free on Friday?", ME to "Maybe!"), viewModel.bubbles)
    }

    @Test
    fun clearForgetsTheRemovedMessageToo() {
        val viewModel = readScreenshots()
        viewModel.onRemoveMessage(1)

        viewModel.onClear()

        assertNull(viewModel.state.undoableRemoval)
        viewModel.onUndoRemoval()
        assertTrue(viewModel.state.messages.isEmpty())
    }

    @Test
    fun noRemovalEverShowsTheTextInToString() {
        val viewModel = readScreenshots()
        viewModel.onRemoveMessage(1)

        assertFalse(viewModel.state.toString().contains("Today"))
    }
}
