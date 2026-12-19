package app.parlance.feature.assist

import app.parlance.feature.assist.TextCleanup.LabelKind
import org.junit.Assert.assertEquals
import org.junit.Test

class TextCleanupTest {

    @Test
    fun joinsWhitespaceIntoSingleSpaces() {
        assertEquals("Hey there how are you?", TextCleanup.normalize("  Hey\u00A0there\n how   are\tyou?  "))
    }

    @Test
    fun removesInvisibleFormattingButKeepsEmojiJoiners() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals("Family $family", TextCleanup.normalize("\u200EFamily $family\u200F"))
        assertEquals("Alex said hi", TextCleanup.normalize("\u2068Alex\u2069\u200B said\u00AD hi\uFEFF"))
    }

    @Test
    fun recognizesTimesAndReadReceipts() {
        val labels = listOf(
            "10:42", "10:42 PM", "9:05 a.m.", "21.30", "Yesterday 9:15 PM", "Yesterday at 9:15 PM",
            "Mon 10:42", "Dec 14, 2026 at 10:42 PM", "Dec 14, 10:42 PM", "12/14/26, 10:42 PM", "Today \u2022 10:42",
            "Seen", "Read 10:42 AM", "Delivered", "Sent", "Sending...", "Typing\u2026", "Seen just now",
            "Active now", "Active 5m ago", "5m ago", "2 hours ago", "Alex is typing\u2026", "Seen yesterday", "Edited",
        )
        for (text in labels) assertEquals(text, LabelKind.TIME_OR_STATUS, TextCleanup.labelKind(text))
    }

    @Test
    fun recognizesNarrowSpacesInAndroidTimes() {
        assertEquals(LabelKind.TIME_OR_STATUS, TextCleanup.labelKind(TextCleanup.normalize("10:42\u202FPM")))
    }

    @Test
    fun recognizesDays() {
        val days = listOf(
            "Today", "Yesterday", "Mon, Dec 14", "December 14, 2026", "14 December 2026", "Sat 13 Dec",
            "12/14/2026", "2026-12-14", "Sunday", "Mar 3",
        )
        for (text in days) assertEquals(text, LabelKind.DAY, TextCleanup.labelKind(text))
    }

    @Test
    fun leavesRealMessagesAlone() {
        val messages = listOf(
            "See you at 10:30", "Today was fun", "I read it", "Sunday works?", "Seen it", "Read me", "May I?",
            "\uD83D\uDE02", "Sent you a photo", "10", "Now", "Typing this from my phone", "Delivered today was great",
        )
        for (text in messages) assertEquals(text, LabelKind.NONE, TextCleanup.labelKind(text))
    }

    // Invented lines that look like what a dating site showed around its chat (issue #61).

    @Test
    fun recognizesAWebsitesOwnText() {
        val page = listOf(
            "Go Premium! 12 days left", "Upgrade to Lifetime! 9 days left", "Menu", "NEW", "...", "\u2026", "\u2022 \u2022 \u2022",
            "At NightOwl, we will never ask for sensitive information like your bank details or password.",
            "For your safety, never send money to someone you haven't met.", "Load earlier messages",
        )
        for (text in page) assertEquals(text, LabelKind.PAGE, TextCleanup.labelKind(text))
    }

    @Test
    fun recognizesHowLongAgoAfterADate() {
        val times = listOf(
            "Nov 3, 2026 - 2 days, 5 hours.", "Nov 3, 2026 - 2 days, 5 hours", "Dec 1, 2026 - 3 hours ago", "1 day, 22 hours ago",
            "Nov 3, 2026 \u2022 10:42 PM.",
        )
        for (text in times) assertEquals(text, LabelKind.TIME_OR_STATUS, TextCleanup.labelKind(text))
    }

    @Test
    fun leavesMessagesThatSoundLikeThePageAlone() {
        val messages = listOf(
            "13 days left until my trip!", "I'd never ask for your password lol", "2 hours", "New phone who dis", "More please",
            "We should get premium seats", "Can you send more pics?", "Home", "More", "Menu?",
        )
        for (text in messages) assertEquals(text, LabelKind.NONE, TextCleanup.labelKind(text))
    }
}
