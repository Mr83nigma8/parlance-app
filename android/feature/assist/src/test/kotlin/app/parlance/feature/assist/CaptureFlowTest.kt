package app.parlance.feature.assist

import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Every chat line here is made-up test data, not anything read from a real screen.
class CaptureFlowTest {

    private val chat = listOf(
        ChatLine("Alex", LineKind.OUTSIDE, Sender.UNKNOWN),
        ChatLine("Today", LineKind.LABEL, Sender.UNKNOWN),
        ChatLine("Free on Friday?", LineKind.MESSAGE, Sender.THEM),
        ChatLine("10:42 PM", LineKind.LABEL, Sender.UNKNOWN),
        ChatLine("Maybe! What did you have in mind?", LineKind.MESSAGE, Sender.ME),
        ChatLine("You matched on Monday", LineKind.MESSAGE, Sender.UNKNOWN),
        ChatLine("Seen", LineKind.LABEL, Sender.UNKNOWN),
    )

    @Test
    fun onlyMessagesGoToTheReplyScreenWithTheirSenderGuesses() {
        val conversation = CaptureFlow.conversationOf(chat, CaptureMethod.SCREEN_READING)!!

        assertEquals(
            listOf(
                CapturedMessage("Free on Friday?", CapturedSender.THEM),
                CapturedMessage("Maybe! What did you have in mind?", CapturedSender.ME),
                CapturedMessage("You matched on Monday", CapturedSender.NOT_SURE),
            ),
            conversation.messages,
        )
        assertEquals(CaptureMethod.SCREEN_READING, conversation.method)
    }

    @Test
    fun aReadingWithoutMessagesIsNoConversation() {
        val labelsOnly = chat.filter { it.kind != LineKind.MESSAGE } + ChatLine(" ", LineKind.MESSAGE, Sender.ME)

        assertNull(CaptureFlow.conversationOf(labelsOnly, CaptureMethod.SCREENSHOT))
        assertNull(CaptureFlow.conversationOf(emptyList(), CaptureMethod.SCREENSHOT))
    }

    @Test
    fun messagesOpenTheReplyScreen() {
        val next = CaptureFlow.afterScreenReading(ScreenReading.Found(chat))

        assertTrue(next.toString(), next is NextStep.Reply)
        assertEquals(3, (next as NextStep.Reply).conversation.messages.size)
    }

    @Test
    fun whenScreenReadingFindsNothingTheScreenshotBackupIsNext() {
        val noMessages = ScreenReading.Found(chat.filter { it.kind != LineKind.MESSAGE })

        assertEquals(NextStep.TryScreenshot, CaptureFlow.afterScreenReading(noMessages))
        assertEquals(NextStep.TryScreenshot, CaptureFlow.afterScreenReading(ScreenReading.Found(emptyList())))
        assertEquals(NextStep.TryScreenshot, CaptureFlow.afterScreenReading(ScreenReading.Failed))
        assertEquals(NextStep.TryScreenshot, CaptureFlow.afterScreenReading(ScreenReading.ReaderOff))
    }

    @Test
    fun withNoOtherAppOnScreenNothingIsRead() {
        assertEquals(NextStep.NoChatOnScreen, CaptureFlow.afterScreenReading(ScreenReading.NoOtherApp))
    }

    @Test
    fun theTextNeverAppearsInToString() {
        val described = listOf(
            ScreenReading.Found(chat).toString(),
            CaptureFlow.afterScreenReading(ScreenReading.Found(chat)).toString(),
        )

        for (text in described) {
            assertTrue(text, chat.none { line -> text.contains(line.text) })
        }
    }
}
