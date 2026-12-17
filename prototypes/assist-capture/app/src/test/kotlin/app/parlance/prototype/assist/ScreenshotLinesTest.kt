package app.parlance.prototype.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Made-up text recognition results, not a real screenshot.
class ScreenshotLinesTest {

    private fun block(vararg lines: Pair<String, Box>) = RecognizedBlock(lines.map { RecognizedLine(it.first, it.second) })

    @Test
    fun turnsBlocksIntoOrderedMessagesAndLeavesOutBarsTimesAndDates() {
        val blocks = listOf(
            block("Yes! Saturday works" to Box(600, 500, 960, 540)),
            block(
                "Hey, are you" to Box(40, 300, 500, 340),
                "free this weekend?" to Box(40, 345, 400, 385),
                "10:42 PM" to Box(420, 390, 500, 410),
            ),
            block("9:41" to Box(40, 20, 120, 60)),
            block("Type a message" to Box(40, 1940, 500, 1980)),
            block("Today" to Box(450, 200, 550, 240)),
        )
        val lines = ScreenshotLines.toChatLines(blocks, Box(0, 0, 1000, 2000), topBar = 100, bottomBar = 80)

        assertEquals(
            listOf("9:41", "Today", "Hey, are you free this weekend?", "10:42 PM", "Yes! Saturday works", "Type a message"),
            lines.map { it.text },
        )
        assertEquals(
            listOf(LineKind.OUTSIDE, LineKind.LABEL, LineKind.MESSAGE, LineKind.LABEL, LineKind.MESSAGE, LineKind.OUTSIDE),
            lines.map { it.kind },
        )
        assertEquals(listOf(Sender.THEM, Sender.ME), lines.filter { it.kind == LineKind.MESSAGE }.map { it.sender })
    }

    @Test
    fun blankRecognitionResultsGiveNothing() {
        val lines = ScreenshotLines.toChatLines(listOf(block("  " to Box(0, 0, 10, 10)), RecognizedBlock(emptyList())), Box(0, 0, 1000, 2000))
        assertTrue(lines.isEmpty())
    }
}
