package app.parlance.prototype.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Made-up chat text for the tests.
class SharedTextParserTest {

    private fun List<ChatLine>.described() = map { Triple(it.text, it.sender, it.basis) }

    @Test
    fun labelsNameTheSenderAndUnlabeledLinesFollowTheLastLabel() {
        val lines = SharedTextParser.parse("Them: Hey!\nHow was your day?\nMe: Great, you?\n\n  me :  Want to get dinner?  ")
        assertEquals(
            listOf(
                Triple("Hey!", Sender.THEM, SenderBasis.LABEL),
                Triple("How was your day?", Sender.THEM, SenderBasis.LABEL),
                Triple("Great, you?", Sender.ME, SenderBasis.LABEL),
                Triple("Want to get dinner?", Sender.ME, SenderBasis.LABEL),
            ),
            lines.described(),
        )
    }

    @Test
    fun linesBeforeAnyLabelAreAGuessedThem() {
        val lines = SharedTextParser.parse("hello there\nMe:\non my way")
        assertEquals(
            listOf(Triple("hello there", Sender.THEM, SenderBasis.GUESS), Triple("on my way", Sender.ME, SenderBasis.LABEL)),
            lines.described(),
        )
    }

    @Test
    fun wordsThatStartLikeALabelAreKept() {
        assertEquals(listOf("Meet me at 5"), SharedTextParser.parse("Meet me at 5").map { it.text })
    }

    @Test
    fun blankTextGivesNothing() {
        assertTrue(SharedTextParser.parse(" \n\t\n").isEmpty())
    }
}
