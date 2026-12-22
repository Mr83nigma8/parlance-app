package app.parlance.feature.reply

import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.gateway.ChatReadLimits
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.SenderSortOutcome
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * No "Me:" or "Them:" typing (issue #51): pasted lines and screenshots get their senders from
 * Gemini (a test fake here), only when the owner taps, and a tap fixes any of them. Every chat
 * and picture here is made-up test data.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ChatReadingViewModelTest {

    private val repository = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("Tacos at 7 then!", null))))
    private val reader = FakeChatReader()
    private val pictures = FakeScreenshotPreparer()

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
        pictures,
        FakeMyUsernames(),
        FakeChatAreaFrames(),
        EmptyTestVault(),
    )

    private fun speakers(viewModel: ReplyViewModel) = viewModel.state.messages.map { it.speaker }

    private val pasted = "Free on Friday?\nMaybe! What did you have in mind?\nTacos?"

    /** The fake's answer for [pasted]: them, me, them. */
    private fun answerThemMeThem() {
        reader.sortAnswer = { request ->
            assertEquals(listOf(null, null, null), request.lines.map { it.speaker })
            SenderSortOutcome.Sorted(listOf(THEM, ME, THEM))
        }
    }

    @Test
    fun unlabelledTextWaitsAndNothingIsSentUntilATap() {
        val viewModel = viewModel()

        viewModel.onConversationChange(pasted)

        assertEquals(listOf(null, null, null), speakers(viewModel))
        assertTrue(viewModel.state.needsSorting)
        assertTrue("Get reply ideas can still be tapped", viewModel.state.canAsk)
        assertTrue(reader.sortRequests.isEmpty())
        assertTrue(repository.requests.isEmpty())
    }

    @Test
    fun workingOutSendersFillsOnlyTheUnknownOnesAndKeepsTheTextAsTyped() {
        answerThemMeThem()
        val viewModel = viewModel()
        viewModel.onConversationChange(pasted)

        viewModel.onSortSenders()

        assertEquals(listOf(THEM, ME, THEM), speakers(viewModel))
        assertEquals("No labels are written into the text", pasted, viewModel.state.conversationText)
        assertFalse(viewModel.state.needsSorting)
        assertEquals(ChatOrigin.SORTED_TEXT, viewModel.state.origin)
        assertTrue("Asking costs nothing on its own", repository.requests.isEmpty())
    }

    @Test
    fun labelledLinesKeepTheirLabelsAndNeedNoRequest() {
        val viewModel = viewModel()

        viewModel.onConversationChange("Them: Free on Friday?\nMe: Maybe!")

        assertEquals(listOf(THEM, ME), speakers(viewModel))
        assertFalse(viewModel.state.needsSorting)
        viewModel.onGetReplies()
        assertTrue(reader.sortRequests.isEmpty())
        assertEquals(listOf(THEM, ME), repository.requests.single().messages.map { it.speaker })
    }

    @Test
    fun getReplyIdeasWorksOutSendersFirstThenUsesTheFixedConversation() {
        answerThemMeThem()
        val viewModel = viewModel()
        viewModel.onConversationChange(pasted)

        viewModel.onGetReplies()

        assertEquals(1, reader.sortRequests.size)
        assertEquals(listOf(THEM, ME, THEM), repository.requests.single().messages.map { it.speaker })
        assertEquals(repository.outcome, viewModel.state.outcome)

        // The last one was the owner's: one tap fixes it, and the next ideas use the fix.
        viewModel.onSwitchSpeaker(2)
        viewModel.onGetReplies()

        assertEquals("Nothing more to work out", 1, reader.sortRequests.size)
        assertEquals(listOf(THEM, ME, ME), repository.requests.last().messages.map { it.speaker })
    }

    @Test
    fun aProblemWorkingOutSendersShowsWhereIdeasGoAndAsksForNothingElse() {
        reader.sortAnswer = { SenderSortOutcome.Failed(GeminiProblem.NoKey) }
        val viewModel = viewModel()
        viewModel.onConversationChange(pasted)

        viewModel.onGetReplies()

        assertEquals(ReplyOutcome.NoKey, viewModel.state.outcome)
        assertTrue(repository.requests.isEmpty())
        assertFalse(viewModel.state.isLoading)

        viewModel.onSortSenders()
        assertEquals(ChatNotice.Failed(GeminiProblem.NoKey), viewModel.state.chatNotice)
    }

    @Test
    fun tapsChooseSendersWithoutGeminiAndAnEditedLineIsUnknownAgain() {
        val viewModel = viewModel()
        viewModel.onConversationChange("Free on Friday?\nMaybe!")

        viewModel.onSwitchSpeaker(0)
        viewModel.onSwitchSpeaker(1)
        viewModel.onSwitchSpeaker(1)

        assertEquals("A tap makes an unknown sender the owner, the next one the other person", listOf(ME, THEM), speakers(viewModel))
        assertFalse(viewModel.state.needsSorting)

        viewModel.onConversationChange("Free on Friday?\nMaybe! Why?\nTacos")
        assertEquals(listOf(ME, null, null), speakers(viewModel))
        assertTrue(viewModel.state.needsSorting)
    }

    @Test
    fun swapFlipsEveryKnownSender() {
        answerThemMeThem()
        val viewModel = viewModel()
        viewModel.onConversationChange(pasted)
        viewModel.onSortSenders()

        viewModel.onSwapSpeakers()

        assertEquals(listOf(ME, THEM, ME), speakers(viewModel))

        val labelled = viewModel()
        labelled.onConversationChange("Them: hi\nMe: hey")
        labelled.onSwapSpeakers()
        assertEquals("Me: hi\nThem: hey", labelled.state.conversationText)
    }

    private val readChat = ChatReadOutcome.Read(
        listOf(ConversationMessage(THEM, "Free on Friday?"), ConversationMessage(ME, "Maybe! What did you have in mind?")),
    )

    @Test
    fun pickedScreenshotsWaitInMemoryUntilReadIsTapped() {
        reader.readOutcome = readChat
        val viewModel = viewModel()

        viewModel.onScreenshotsPicked(testPictures(3))

        assertEquals(3, viewModel.state.screenshots.size)
        assertFalse(viewModel.state.screenshotsRead)
        assertTrue("Nothing is sent when pictures are picked", reader.readings.isEmpty())
        assertNull(viewModel.state.work)

        viewModel.onReadScreenshots()

        val reading = reader.readings.single()
        assertEquals(3, reading.screenshots.size)
        assertEquals(
            listOf(THEM to "Free on Friday?", ME to "Maybe! What did you have in mind?"),
            viewModel.state.messages.map { it.speaker to it.text },
        )
        assertEquals(ChatOrigin.SCREENSHOTS, viewModel.state.origin)
        assertTrue(viewModel.state.screenshotsRead)
        assertEquals("", viewModel.state.conversationText)

        viewModel.onSwitchSpeaker(0)
        viewModel.onGetReplies()
        assertEquals(listOf(ME, ME), repository.requests.single().messages.map { it.speaker })
        assertTrue(reader.sortRequests.isEmpty())
    }

    @Test
    fun aNewReadingReplacesTheOldOneAndKeepsTypedLines() {
        reader.readOutcome = readChat
        val viewModel = viewModel()
        viewModel.onConversationChange("Them: Tacos?")
        viewModel.onScreenshotsPicked(testPictures(1))
        viewModel.onReadScreenshots()
        assertEquals(3, viewModel.state.messages.size)

        viewModel.onScreenshotsPicked(testPictures(1, prefix = "content://test.more/"))
        assertFalse("A new picture needs reading again", viewModel.state.screenshotsRead)
        reader.readOutcome = ChatReadOutcome.Read(listOf(ConversationMessage(THEM, "Only this")))
        viewModel.onReadScreenshots()

        assertEquals(2, reader.readings.last().screenshots.size)
        assertEquals(listOf("Only this", "Tacos?"), viewModel.state.messages.map { it.text })
    }

    @Test
    fun oneReadingTakesTenScreenshotsAndUnreadablePicturesAreCounted() {
        val viewModel = viewModel()

        viewModel.onScreenshotsPicked(testPictures(2, prefix = "content://broken/") + testPictures(12))

        assertEquals(ChatReadLimits.MAX_SCREENSHOTS, viewModel.state.screenshots.size)
        assertEquals(PickNote(unreadable = 2, overLimit = 2), viewModel.state.pickNote)

        viewModel.onRemoveScreenshot(0)
        assertEquals(9, viewModel.state.screenshots.size)
        assertNull(viewModel.state.pickNote)
    }

    @Test
    fun picturesStopAtTheSizeOneRequestCanCarry() {
        pictures.bytesEach = ChatReadLimits.MAX_PICTURE_BYTES / 3
        val viewModel = viewModel()

        viewModel.onScreenshotsPicked(testPictures(5))

        assertEquals(3, viewModel.state.screenshots.size)
        assertEquals(PickNote(unreadable = 0, overLimit = 2), viewModel.state.pickNote)
    }

    @Test
    fun aReadingThatFindsNothingOrFailsSaysSoBesideTheChat() {
        val viewModel = viewModel()
        viewModel.onScreenshotsPicked(testPictures(1))

        reader.readOutcome = ChatReadOutcome.NothingFound
        viewModel.onReadScreenshots()
        assertEquals(ChatNotice.NothingFound, viewModel.state.chatNotice)

        reader.readOutcome = ChatReadOutcome.Failed(GeminiProblem.DailyLimitReached(50))
        viewModel.onReadScreenshots()
        assertEquals(ChatNotice.Failed(GeminiProblem.DailyLimitReached(50)), viewModel.state.chatNotice)
        assertTrue(viewModel.state.messages.isEmpty())
        assertFalse(viewModel.state.screenshotsRead)
    }

    @Test
    fun oneThingAtATimeAndClearForgetsThePictures() {
        val gate = CompletableDeferred<Unit>()
        reader.gate = gate
        reader.readOutcome = readChat
        val viewModel = viewModel()
        viewModel.onScreenshotsPicked(testPictures(2))
        viewModel.onReadScreenshots()
        assertEquals(ChatWork.READING_SCREENSHOTS, viewModel.state.work)

        viewModel.onReadScreenshots()
        viewModel.onConversationChange("Them: hi")
        viewModel.onGetReplies()
        assertEquals("Nothing more is sent while Gemini reads", 1, reader.readings.size)
        assertTrue(repository.requests.isEmpty())
        assertFalse(viewModel.state.canAsk)

        viewModel.onClear()
        gate.complete(Unit)

        assertNull(viewModel.state.work)
        assertTrue(viewModel.state.screenshots.isEmpty())
        assertTrue(viewModel.state.messages.isEmpty())
        assertNull(viewModel.state.origin)
    }

    @Test
    fun stateNeverShowsTheChatInToString() {
        reader.readOutcome = readChat
        val viewModel = viewModel()
        viewModel.onScreenshotsPicked(testPictures(1))
        viewModel.onReadScreenshots()

        val shown = viewModel.state.toString()
        assertFalse(shown, "Friday" in shown)
    }
}
