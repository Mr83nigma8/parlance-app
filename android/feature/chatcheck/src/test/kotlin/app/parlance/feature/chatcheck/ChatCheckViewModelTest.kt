package app.parlance.feature.chatcheck

import android.os.Looper
import app.parlance.core.momentum.Sender
import app.parlance.core.shield.FindingType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Allow the on-phone checks to return to Android's main looper. Never put the input into a failure. */
internal fun ChatCheckViewModel.awaitCheck(): ChatCheck {
    val end = System.nanoTime() + 10_000_000_000L
    while (state.result == null && !state.checkFailed) {
        check(System.nanoTime() < end) { "Chat check timed out" }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }
    return checkNotNull(state.result)
}

/** TEST DATA only. No real messages or clipboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ChatCheckViewModelTest {
    @Test
    fun senderTapsRecheckBothEnginesAndCanReturnToUnknown() {
        val model = ChatCheckViewModel()
        model.paste { "I lost my job\nSend me money" }
        assertTrue(model.awaitCheck().findings.isEmpty())
        model.assign(1, Sender.THEM)
        assertEquals(FindingType.MONEY_REQUEST, model.awaitCheck().findings.single().type)
        model.assign(0, Sender.THEM)
        val updated = model.awaitCheck()
        assertEquals(FindingType.DISTRESS_THEN_MONEY, updated.findings.first().type)
        assertEquals(2, updated.momentum.balance.themMessageCount)
        model.assign(0, Sender.ME)
        assertEquals(1, model.awaitCheck().momentum.balance.meMessageCount)
        model.assign(1, Sender.UNKNOWN)
        assertTrue(model.awaitCheck().findings.isEmpty())
        assertEquals(1, model.state.result!!.momentum.balance.unknownMessageCount)
    }

    @Test
    fun keepCorrectionsOnUnchangedLinesButNeverAcrossANewPaste() {
        val model = ChatCheckViewModel()
        model.edit("Hi\nSend me money")
        model.assign(0, Sender.ME)
        model.assign(1, Sender.THEM)
        assertTrue(model.awaitCheck().protectMoneyOrCodes)
        model.edit("Hi\nSend me your password")
        assertTrue(model.awaitCheck().findings.isEmpty())
        assertEquals(listOf(Sender.ME, Sender.UNKNOWN), model.state.lines.map { it.message.sender })
        model.paste { "Hi\nSend me your password" }
        assertEquals(2, model.awaitCheck().momentum.balance.unknownMessageCount)
        model.edit(" \n")
        assertNull(model.state.result)
        assertTrue(model.state.lines.isEmpty())
    }

    @Test
    fun unavailableClipboardKeepsInputAndAllowsRetry() {
        val model = ChatCheckViewModel()
        model.paste { "Them: Hello" }
        val before = model.awaitCheck()
        model.paste { throw SecurityException("TEST DATA") }
        assertTrue(model.state.pasteFailed)
        model.paste { throw UnsatisfiedLinkError("TEST DATA") }
        assertTrue(model.state.pasteFailed)
        model.paste { null }
        assertTrue(model.state.pasteFailed)
        assertEquals(before, model.state.result)
        model.paste { "Me: Hello" }
        assertFalse(model.state.pasteFailed)
        assertEquals(1, model.awaitCheck().momentum.balance.meMessageCount)
    }

    @Test
    fun clearDropsExistingResultsAndCancelsPendingOnes() {
        val model = ChatCheckViewModel()
        model.paste { "Them: Send me the login code" }
        assertTrue(model.awaitCheck().protectMoneyOrCodes)
        model.onClear()
        assertEquals(ChatCheckState(), model.state)
        model.edit("Them: Send cash\n".repeat(50))
        model.onClear()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(ChatCheckState(), model.state)
        model.edit("Me: Hello")
        assertTrue(model.awaitCheck().findings.isEmpty())
        assertEquals(1, model.state.lines.size)
    }
}
