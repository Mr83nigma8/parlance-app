package app.parlance.feature.reply

import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.gateway.Speaker.ME
import app.parlance.core.gateway.Speaker.THEM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading the text field (made-up chats only). Labels are optional since issue #51. */
class ConversationParserTest {

    private fun parse(text: String) = ConversationParser.parse(text).lines.map { it.speaker to it.text }

    @Test
    fun labelsSayWhoSentEachLine() {
        assertEquals(
            listOf(THEM to "Free on Friday?", ME to "Maybe! Why?", THEM to "Tacos?"),
            parse("Them: Free on Friday?\nMe: Maybe! Why?\n  them :  Tacos?  "),
        )
        assertTrue(ConversationParser.parse("Them: hi").labelled)
    }

    @Test
    fun labelsIgnoreCapitals() {
        assertEquals(listOf(ME to "hi", THEM to "hey"), parse("ME: hi\nTHEM: hey"))
    }

    @Test
    fun unlabelledLinesFollowTheLastLabel() {
        assertEquals(
            listOf(ME to "hi", ME to "how are you?", THEM to "good", THEM to "you?"),
            parse("Me: hi\nhow are you?\nThem: good\nyou?"),
        )
    }

    @Test
    fun withoutLabelsNoSenderIsKnownYet() {
        val parsed = ConversationParser.parse("hey\nyou there?")

        assertFalse(parsed.labelled)
        assertEquals(listOf(null to "hey", null to "you there?"), parsed.lines.map { it.speaker to it.text })
    }

    @Test
    fun linesAboveTheFirstLabelHaveNoSenderFromTheParser() {
        assertEquals(listOf(null to "hey", ME to "hi"), parse("hey\nMe: hi"))
    }

    @Test
    fun aLabelAloneNamesTheLinesBelowIt() {
        assertEquals(
            listOf(ME to "hi", ME to "how are you?", THEM to "good"),
            parse("Me:\nhi\nhow are you?\nThem:\ngood"),
        )
    }

    @Test
    fun blankLinesAndWindowsLineEndingsAreIgnored() {
        assertEquals(listOf(THEM to "hi", ME to "hey"), parse("Them: hi\r\n\r\n   \r\nMe: hey\r\n"))
    }

    @Test
    fun wordsThatOnlyLookLikeLabelsStayText() {
        val parsed = ConversationParser.parse("Meet me at 8\nThem all: ready?\nNote: bring snacks")
        assertFalse(parsed.labelled)
        assertEquals(listOf("Meet me at 8", "Them all: ready?", "Note: bring snacks"), parsed.lines.map { it.text })
    }

    @Test
    fun onlyTheFirstLabelIsRead() {
        assertEquals(listOf(THEM to "me: the best cook"), parse("Them: me: the best cook"))
    }

    @Test
    fun labelledTextKeepsEverySenderAndPlace() {
        assertEquals(
            "Them: hey\nMe: you there?\nThem: not sure",
            ConversationParser.labelled(listOf(ChatBubble(THEM, "hey"), ChatBubble(ME, "you there?"), ChatBubble(null, "not sure"))),
        )
    }

    @Test
    fun bubblesNeverShowTheirTextInToString() {
        assertFalse("secret" in ChatBubble(ME, "my secret").toString())
        assertFalse("secret" in ConversationParser.parse("my secret").toString())
    }

    @Test
    fun aChatReadFromTheScreenBecomesBubbles() {
        // Made-up test data, as Parlance Assist hands it over.
        val read = listOf(
            CapturedMessage("You matched on Monday", CapturedSender.NOT_SURE),
            CapturedMessage("Free on Friday?", CapturedSender.THEM),
            CapturedMessage("me: maybe!", CapturedSender.ME),
            CapturedMessage("What did you\n  have in mind?", CapturedSender.NOT_SURE),
            CapturedMessage("   ", CapturedSender.THEM),
        )

        assertEquals(
            listOf(
                ChatBubble(THEM, "You matched on Monday"),
                ChatBubble(THEM, "Free on Friday?"),
                ChatBubble(ME, "me: maybe!"),
                ChatBubble(ME, "What did you have in mind?"),
            ),
            ConversationParser.fromCapture(read),
        )
        assertEquals(emptyList<ChatBubble>(), ConversationParser.fromCapture(emptyList()))
    }

    @Test
    fun removingALineKeepsEveryOtherLineAsTyped() {
        val text = "  Free on Friday?\n\nToday\r\nMaybe!  \n"

        assertEquals("  Free on Friday?\n\nMaybe!  \n", ConversationParser.withoutLine(text, 1))
        assertEquals("\nToday\nMaybe!  \n", ConversationParser.withoutLine(text, 0))
        assertEquals("Only messages count, never blank lines", text, ConversationParser.withoutLine(text, 3))
    }
}
