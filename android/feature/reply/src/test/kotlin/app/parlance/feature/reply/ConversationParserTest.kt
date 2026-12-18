package app.parlance.feature.reply

import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.gateway.Speaker.ME
import app.parlance.core.gateway.Speaker.THEM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ConversationParserTest {

    private fun parse(text: String) = ConversationParser.parse(text).map { it.speaker to it.text }

    @Test
    fun labelsSayWhoSentEachLine() {
        assertEquals(
            listOf(THEM to "Free on Friday?", ME to "Maybe! Why?", THEM to "Tacos?"),
            parse("Them: Free on Friday?\nMe: Maybe! Why?\n  them :  Tacos?  "),
        )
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
    fun unlabelledLinesBeforeAnyLabelAreTheirs() {
        assertEquals(listOf(THEM to "hey", THEM to "you there?"), parse("hey\nyou there?"))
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
        assertEquals(
            listOf(THEM to "Meet me at 8", THEM to "Them all: ready?", THEM to "Note: bring snacks"),
            parse("Meet me at 8\nThem all: ready?\nNote: bring snacks"),
        )
    }

    @Test
    fun onlyTheFirstLabelIsRead() {
        assertEquals(listOf(THEM to "me: the best cook"), parse("Them: me: the best cook"))
    }

    @Test
    fun switchingAMessageLabelsEveryLine() {
        assertEquals("Them: hey\nMe: you there?", ConversationParser.withSpeakerSwitched("hey\nyou there?", 1))
    }

    @Test
    fun switchingLeavesTheOtherMessagesWithTheirSender() {
        assertEquals(
            "Them: hi\nMe: how are you?",
            ConversationParser.withSpeakerSwitched("Me: hi\nhow are you?", 0),
        )
    }

    @Test
    fun switchingAMessageThatIsNotThereChangesNothing() {
        assertEquals("hey", ConversationParser.withSpeakerSwitched("hey", 3))
    }

    @Test
    fun messagesKeepTheirTextOutOfToString() {
        assertFalse("secret" in PastedMessage(ME, "my secret").toString())
    }

    @Test
    fun aChatReadFromTheScreenGetsALabelOnEveryMessage() {
        val read = listOf(
            CapturedMessage("You matched on Monday", CapturedSender.NOT_SURE),
            CapturedMessage("Free on Friday?", CapturedSender.THEM),
            CapturedMessage("me: maybe!", CapturedSender.ME),
            CapturedMessage("What did you\n  have in mind?", CapturedSender.NOT_SURE),
            CapturedMessage("  ", CapturedSender.THEM),
        )

        val text = ConversationParser.fromCapture(read)

        assertEquals("Them: You matched on Monday\nThem: Free on Friday?\nMe: me: maybe!\nMe: What did you have in mind?", text)
        assertEquals(
            listOf(
                PastedMessage(THEM, "You matched on Monday"),
                PastedMessage(THEM, "Free on Friday?"),
                PastedMessage(ME, "me: maybe!"),
                PastedMessage(ME, "What did you have in mind?"),
            ),
            ConversationParser.parse(text),
        )
        assertEquals("", ConversationParser.fromCapture(emptyList()))
    }
}
