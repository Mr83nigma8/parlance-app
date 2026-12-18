package app.parlance.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hand-off that carries a chat read from the screen to the reply screen (issue #47). */
class ConversationHandoffTest {

    private var now = 0L
    private val handoff = ConversationHandoff(timeToLiveMillis = 1_000, clock = { now })

    private val chat = CapturedConversation(
        listOf(
            CapturedMessage("Free on Friday?", CapturedSender.THEM),
            CapturedMessage("Maybe! What did you have in mind?", CapturedSender.ME),
        ),
        CaptureMethod.SCREEN_READING,
    )

    @Test
    fun theReplyScreenGetsTheConversationOnce() {
        handoff.offer(chat)

        assertTrue(handoff.hasPending())
        assertEquals(chat, handoff.take())
        assertNull(handoff.take())
        assertFalse(handoff.hasPending())
    }

    @Test
    fun aNewReadingReplacesTheOldOne() {
        val screenshot = CapturedConversation(listOf(CapturedMessage("Tacos?", CapturedSender.NOT_SURE)), CaptureMethod.SCREENSHOT)
        handoff.offer(chat)
        handoff.offer(screenshot)

        assertEquals(screenshot, handoff.take())
    }

    @Test
    fun aConversationIsStillFreshAtTheLimit() {
        handoff.offer(chat)
        now = 1_000

        assertEquals(chat, handoff.take())
    }

    @Test
    fun anOldConversationIsDroppedAndForgotten() {
        handoff.offer(chat)
        now = 1_001

        assertFalse(handoff.hasPending())
        assertNull(handoff.take())
        now = 0
        assertNull("An expired conversation must not come back", handoff.take())
    }

    @Test
    fun itExpiresAfterTenMinutesByDefault() {
        var clock = 0L
        val defaultHandoff = ConversationHandoff(clock = { clock })
        defaultHandoff.offer(chat)

        clock = 10 * 60 * 1000L
        assertTrue(defaultHandoff.hasPending())
        clock += 1
        assertNull(defaultHandoff.take())
    }

    @Test
    fun clearForgetsTheConversation() {
        handoff.offer(chat)
        handoff.clear()

        assertNull(handoff.take())
    }

    @Test
    fun anEmptyReadingIsNotHandedOver() {
        assertThrows(IllegalArgumentException::class.java) {
            handoff.offer(CapturedConversation(emptyList(), CaptureMethod.SCREENSHOT))
        }
        assertFalse(handoff.hasPending())
    }

    @Test
    fun theTextNeverAppearsInToString() {
        val described = listOf(chat.toString(), chat.messages.first().toString())

        for (text in described) {
            assertFalse(text, text.contains("Friday") || text.contains("mind"))
        }
    }
}
