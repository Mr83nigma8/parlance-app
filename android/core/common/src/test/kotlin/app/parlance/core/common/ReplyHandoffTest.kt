package app.parlance.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyHandoffTest {

    private var now = 0L
    private val handoff = ReplyHandoff(timeToLiveMillis = 1_000, clock = { now })

    @Test
    fun theKeyboardGetsTheChosenReplyOnce() {
        handoff.offer("Friday works!")

        assertTrue(handoff.hasPending())
        assertEquals("Friday works!", handoff.take())
        assertNull(handoff.take())
        assertFalse(handoff.hasPending())
    }

    @Test
    fun aNewChoiceReplacesTheOldOne() {
        handoff.offer("First idea")
        handoff.offer("Second idea")

        assertEquals("Second idea", handoff.take())
    }

    @Test
    fun severalIdeasWaitAndNextGoesAround() {
        handoff.offer(listOf("First", "Second", "Third"), first = 1)

        assertEquals(3, handoff.count)
        assertEquals("Second", handoff.peek())
        assertEquals("Third", handoff.next())
        assertEquals(2, handoff.position)
        assertEquals("First", handoff.next())
        now = 1_001
        assertNull("They expire together", handoff.next())
        assertEquals(0, handoff.count)
    }

    @Test
    fun aReplyIsStillFreshAtTheLimit() {
        handoff.offer("Friday works!")
        now = 1_000

        assertEquals("Friday works!", handoff.take())
    }

    @Test
    fun anUnusedReplyExpires() {
        handoff.offer("Friday works!")
        now = 1_001

        assertFalse(handoff.hasPending())
        assertNull(handoff.take())
    }

    @Test
    fun peekShowsTheReplyWithoutTakingIt() {
        handoff.offer("Friday works!")

        assertEquals("Friday works!", handoff.peek())
        assertEquals("Friday works!", handoff.peek())
        assertTrue(handoff.hasPending())
    }

    @Test
    fun peekForgetsAnExpiredReply() {
        handoff.offer("Friday works!")
        now = 1_001

        assertNull(handoff.peek())
        // Forgotten, not just hidden: turning the clock back doesn't bring it back.
        now = 0
        assertNull(handoff.peek())
    }

    @Test
    fun clearAfterInsertingLeavesNothingWaiting() {
        handoff.offer("Friday works!")
        assertEquals("Friday works!", handoff.peek())

        handoff.clear()

        assertNull(handoff.peek())
        assertFalse(handoff.hasPending())
    }

    @Test
    fun clearForgetsTheReply() {
        handoff.offer("Friday works!")
        handoff.clear()

        assertNull(handoff.take())
    }

    @Test(expected = IllegalArgumentException::class)
    fun aBlankReplyIsRefused() {
        handoff.offer("   ")
    }
}
