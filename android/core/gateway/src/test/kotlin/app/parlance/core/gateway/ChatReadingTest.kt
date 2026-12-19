package app.parlance.core.gateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Merging overlapping screenshots and building the request that works out senders. Made-up chats only. */
class ChatReadingTest {

    private fun them(text: String) = ConversationMessage(Speaker.THEM, text)

    private fun me(text: String) = ConversationMessage(Speaker.ME, text)

    @Test
    fun aRunRepeatedByOverlappingScreenshotsIsKeptOnce() {
        val a = them("Free on Friday?")
        val b = me("Maybe!")
        val c = them("Tacos?")
        val d = me("Yes please")

        assertEquals(listOf(a, b, c, d), dropRepeatedRuns(listOf(a, b, c, b, c, d)))
        assertEquals(listOf(a, b, c, d), dropRepeatedRuns(listOf(a, b, c, a, b, c, d)))
        // Three screenshots, each overlapping the one before.
        assertEquals(listOf(a, b, c, d), dropRepeatedRuns(listOf(a, b, b, c, c, d)))
    }

    @Test
    fun theSameWordsFromTheOtherPersonAreNotARepeat() {
        val messages = listOf(them("haha"), me("haha"), them("ok"), me("ok"))
        assertEquals(messages, dropRepeatedRuns(messages))
        assertEquals(emptyList<ConversationMessage>(), dropRepeatedRuns(emptyList()))
    }

    private fun line(text: String, speaker: Speaker? = null) = ChatLine(speaker, text)

    @Test
    fun noRequestWhenEverySenderIsKnown() {
        assertNull(SenderSortRequestBuilder.build(emptyList()))
        assertNull(SenderSortRequestBuilder.build(listOf(line("hi", Speaker.THEM), line("hey", Speaker.ME))))
        val request = SenderSortRequestBuilder.build(listOf(line("hi", Speaker.THEM), line("hey")), names = listOf(" Sam ", ""))!!
        assertEquals(0, request.firstIndex)
        assertEquals(listOf(Speaker.THEM, null), request.lines.map { it.speaker })
        assertEquals(listOf("Sam"), request.names)
        assertFalse("hey" in request.toString())
        assertFalse("Sam" in request.toString())
    }

    @Test
    fun onlyTheLatestMessagesThatFitAreSent() {
        val many = List(250) { line("message $it") }

        val request = SenderSortRequestBuilder.build(many)!!

        assertEquals(50, request.firstIndex)
        assertEquals(ChatReadLimits.MAX_SORT_MESSAGES, request.lines.size)
        assertEquals("message 249", request.lines.last().text)
    }

    @Test
    fun longMessagesAreCutWhenQuotedAndTheWindowStaysWithinTheByteLimit() {
        val long = "x".repeat(5_000)
        val quoted = line(long).quoted()
        assertEquals(UNKNOWN_SENDER, quoted.from)
        assertEquals(ChatReadLimits.MAX_SORT_MESSAGE_LENGTH, quoted.text.length)

        // 200 messages of 300 three-byte characters don't fit 64 KB together: the oldest are left out.
        val wide = List(200) { line("€".repeat(400)) }
        val request = SenderSortRequestBuilder.build(wide)!!
        assertTrue(request.firstIndex > 0)
        val size = encodeConversation(request.lines.map { it.quoted() }).encodeToByteArray().size
        assertTrue("$size bytes", size <= ReplyLimits.MAX_CONVERSATION_BYTES)
        // Every message a reply request could hold is still in the window.
        assertTrue(request.lines.size >= ReplyLimits.MAX_MESSAGES)
        assertEquals("The full text is kept for matching the answer", 400, request.lines[0].text.length)
    }

    @Test
    fun cuttingNeverSplitsAnEmoji() {
        val text = "a".repeat(299) + "😀"
        assertEquals("a".repeat(299), text.cutTo(300))
        assertEquals("short", "short".cutTo(300))
    }

    @Test
    fun theOwnersUsernamesAreKeptApartFromOtherNamesAndAuthorsAreQuoted() {
        // Invented test data (issue #61).
        val request = SenderSortRequestBuilder.build(
            listOf(ChatLine(null, "hey", author = "MOONL1GHT", fromScreen = true)),
            names = listOf("MOONL1GHT", "nightowl_88"),
            ownNames = listOf(" NightOwl_88 "),
        )!!

        assertEquals(listOf("MOONL1GHT"), request.names)
        assertEquals(listOf("NightOwl_88"), request.ownNames)
        assertTrue(request.mayHoldNonMessages)
        assertFalse(request.toString().contains("NightOwl") || request.toString().contains("MOONL1GHT"))
        assertEquals("MOONL1GHT", ChatLine(null, "hi", author = " MOONL1GHT ", fromScreen = true).quoted().author)
        assertNull(line("hi").quoted().author)
        assertFalse(ChatLine(null, "hi", author = "MOONL1GHT").toString().contains("MOONL1GHT"))
    }
}
