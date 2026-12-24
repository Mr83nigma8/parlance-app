package app.parlance.feature.dashboard

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** TEST DATA only. Covers receiver crash resilience and reminder text boundary truncation. */
class DashboardBugHuntTest {

    @Test
    fun receiverRunSafelySwallowsExceptionsAndLinkageErrors() = runBlocking {
        DashboardReceiver.runSafely {
            throw IllegalStateException("TEST DATA keystore locked on boot")
        }
        DashboardReceiver.runSafely {
            throw UnsatisfiedLinkError("TEST DATA sqlcipher native library unavailable")
        }
    }

    @Test
    fun receiverRunSafelyRethrowsCancellationException() = runBlocking {
        try {
            DashboardReceiver.runSafely {
                throw CancellationException("TEST DATA broadcast timeout")
            }
            fail("CancellationException must not be swallowed")
        } catch (_: CancellationException) {
            // Expected.
        }
    }

    @Test
    fun formatReminderTextHandlesEndingLongerThanMaxWithoutThrowing() {
        val longEnding = ", " + "x".repeat(MAX_REMINDER_TEXT + 25)
        val formatted = QuickReminder.formatReminderText("TEST DATA Coffee with Sam", longEnding)
        assertTrue(formatted.isNotBlank())
        assertTrue(formatted.length <= MAX_REMINDER_TEXT)
    }

    @Test
    fun formatReminderTextNeverLeavesLoneHighSurrogateOnEmojiBoundary() {
        val ending = ", Fri 7 PM"
        val maxChars = 20
        val room = maxChars - ending.length // 10 chars
        // 9 ASCII chars + 2-char UTF-16 emoji puts the high surrogate at index 9 (right on the cutoff).
        val title = "123456789\uD83C\uDF55 dinner"

        val formatted = QuickReminder.formatReminderText(title, ending, maxChars = maxChars)

        assertTrue(formatted.length <= maxChars)
        assertTrue(formatted.endsWith(ending))
        assertFalse(
            "Truncated title must not end with an unpaired UTF-16 surrogate",
            formatted.any { it.isSurrogate() },
        )
        assertTrue(formatted.startsWith("123456789"))
        assertTrue("Sanity check boundary setup", room == 10)
    }
}
