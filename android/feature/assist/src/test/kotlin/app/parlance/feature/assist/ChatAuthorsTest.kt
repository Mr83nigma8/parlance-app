package app.parlance.feature.assist

import org.junit.Assert.assertEquals
import org.junit.Test

/** Usernames found in a chat read from a website (issue #61). Every line and name here is invented test data. */
class ChatAuthorsTest {

    private fun message(text: String) = ChatLine(text, LineKind.MESSAGE, Sender.THEM)

    private fun label(text: String) = ChatLine(text, LineKind.LABEL, Sender.UNKNOWN)

    @Test
    fun aUsernameAboveATimeIsFound() {
        val lines = listOf(
            message("MOONL1GHT"), label("Nov 3, 2026 - 2 days, 5 hours."), message("Hey you, love the profile pic"),
            message("NightOwl_88"), label("Nov 3, 2026 - 1 day, 3 hours."), message("Thanks! Yours too"),
        )

        assertEquals(listOf("MOONL1GHT", "NightOwl_88"), ChatAuthors.namesIn(lines))
    }

    @Test
    fun aUsernameShownTwiceIsFound() {
        val lines = listOf(message("Velvet_Fox"), message("hi"), message("Velvet_Fox"), message("you there?"))

        assertEquals(listOf("Velvet_Fox"), ChatAuthors.namesIn(lines))
    }

    @Test
    fun namesWrittenBeforeMessagesAreFound() {
        val lines = listOf(message("VELVET7: hey"), message("NightOwl_88: hi!"), message("VELVET7: how's your week?"))

        assertEquals(listOf("VELVET7"), ChatAuthors.namesIn(lines))
    }

    @Test
    fun wordsAndNamesSeenOnceInPassingAreNotUsernames() {
        val lines = listOf(message("Hey"), label("10:42 PM"), message("haha"), message("haha"), message("SamTheMan"), message("Free on Friday?"))

        assertEquals(emptyList<String>(), ChatAuthors.namesIn(lines))
    }

    @Test
    fun atMostSixNamesAreOffered() {
        val lines = (1..9).flatMap { listOf(message("User_$it"), label("10:4$it PM"), message("message $it")) }

        assertEquals(ChatAuthors.MAX_NAMES, ChatAuthors.namesIn(lines).size)
    }
}
