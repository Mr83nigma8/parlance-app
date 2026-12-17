package app.parlance.prototype.assist

import org.junit.Assert.assertEquals
import org.junit.Test

class SenderGuessTest {

    private val chat = Box(0, 0, 1000, 2000)

    @Test
    fun leftIsThemAndRightIsMe() {
        assertEquals(Sender.THEM, SenderGuess.guess(Box(40, 100, 300, 160), chat))
        assertEquals(Sender.ME, SenderGuess.guess(Box(700, 100, 960, 160), chat))
    }

    @Test
    fun centeredOrFullWidthLinesAreNotGuessed() {
        assertEquals(Sender.UNKNOWN, SenderGuess.guess(Box(400, 100, 600, 160), chat))
        assertEquals(Sender.UNKNOWN, SenderGuess.guess(Box(20, 100, 980, 160), chat))
        // Only 5% off center: too close to call.
        assertEquals(Sender.UNKNOWN, SenderGuess.guess(Box(450, 100, 600, 160), chat))
    }

    @Test
    fun rightToLeftLanguagesSwapTheSides() {
        assertEquals(Sender.ME, SenderGuess.guess(Box(40, 100, 300, 160), chat, rtl = true))
        assertEquals(Sender.THEM, SenderGuess.guess(Box(700, 100, 960, 160), chat, rtl = true))
    }

    @Test
    fun guessesInsideTheConversationPaneNotTheWindow() {
        val line = Box(1040, 100, 1400, 160)
        // Left side of the right-hand pane on the Fold's inner screen: their message.
        assertEquals(Sender.THEM, SenderGuess.guess(line, Box(1000, 0, 2000, 2000)))
        // Measured against the whole window it would wrongly look like yours.
        assertEquals(Sender.ME, SenderGuess.guess(line, Box(0, 0, 2000, 2000)))
    }

    @Test
    fun linesOutsideTheAreaOrAnEmptyAreaAreNotGuessed() {
        assertEquals(Sender.UNKNOWN, SenderGuess.guess(Box(1100, 100, 1200, 160), chat))
        assertEquals(Sender.UNKNOWN, SenderGuess.guess(Box(40, 100, 300, 160), Box(0, 0, 0, 0)))
    }
}
