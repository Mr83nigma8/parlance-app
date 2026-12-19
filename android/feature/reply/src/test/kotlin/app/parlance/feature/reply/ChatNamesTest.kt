package app.parlance.feature.reply

import app.parlance.core.gateway.Speaker
import org.junit.Assert.assertEquals
import org.junit.Test

/** Who's who (issue #61): usernames shown above messages. Every line and name here is invented test data. */
class ChatNamesTest {

    private fun bubble(text: String, speaker: Speaker? = null) = ChatBubble(speaker, text)

    private fun List<ChatBubble>.textsAndAuthors() = map { it.text to it.author }

    @Test
    fun usernameLinesLeaveTheChatAndNameTheMessagesBelowThem() {
        val chat = listOf(
            bubble("MOONL1GHT"), bubble("Hey you, love the profile pic"), bubble("Still there?"),
            bubble("NightOwl_88"), bubble("Thanks! Yours too"),
        )

        val named = ChatNames.attribute(chat, listOf("MOONL1GHT", "NightOwl_88"))

        assertEquals(
            listOf("Hey you, love the profile pic" to "MOONL1GHT", "Still there?" to "MOONL1GHT", "Thanks! Yours too" to "NightOwl_88"),
            named.textsAndAuthors(),
        )
        assertEquals(listOf(1, 1, 2), named.map { it.nameRun })
    }

    @Test
    fun aNameWrittenBeforeAMessageIsTakenOutOfIt() {
        val chat = listOf(bubble("velvet7: hey"), bubble("so how's your week?"))

        assertEquals(listOf("hey" to "VELVET7", "so how's your week?" to null), ChatNames.attribute(chat, listOf("VELVET7")).textsAndAuthors())
    }

    @Test
    fun aNameStopsWhereSomeoneElsesMessagesStart() {
        val chat = listOf(bubble("MOONL1GHT"), bubble("hey there", Speaker.THEM), bubble("Members online", null), bubble("hi!", Speaker.ME))

        assertEquals(
            listOf("hey there" to "MOONL1GHT", "Members online" to "MOONL1GHT", "hi!" to null),
            ChatNames.attribute(chat, listOf("MOONL1GHT")).textsAndAuthors(),
        )
    }

    @Test
    fun aNameFoundLaterNamesOnlyTheMessagesOfItsOwnLine() {
        // The owner's username wasn't spotted as a name at first, so it sat under the other person's.
        val first = ChatNames.attribute(
            listOf(
                bubble("MOONL1GHT"), bubble("Hey you, love the profile pic"), bubble("NightOwl_88"), bubble("Thanks! Yours too"),
                bubble("MOONL1GHT"), bubble("So what brings you here?"),
            ),
            listOf("MOONL1GHT"),
        )

        val later = ChatNames.attribute(first, listOf("NightOwl_88"))

        assertEquals(
            listOf(
                "Hey you, love the profile pic" to "MOONL1GHT", "Thanks! Yours too" to "NightOwl_88", "So what brings you here?" to "MOONL1GHT",
            ),
            later.textsAndAuthors(),
        )
    }

    @Test
    fun onlyNamesWithMessagesAreOffered() {
        val chat = listOf(ChatBubble(null, "hi", author = "MOONL1GHT"))

        assertEquals(listOf("MOONL1GHT"), ChatNames.inUse(listOf("MOONL1GHT", "moonl1ght", "NightOwl_88"), chat))
    }
}
