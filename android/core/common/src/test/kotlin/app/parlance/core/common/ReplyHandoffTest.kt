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
