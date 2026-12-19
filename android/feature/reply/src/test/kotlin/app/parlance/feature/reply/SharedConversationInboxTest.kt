package app.parlance.feature.reply

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Android's addresses need Robolectric (Android 17); every chat and address here is made-up test data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SharedConversationInboxTest {

    private val inbox = SharedConversationInbox()

    @Test
    fun handsTheConversationOverOnce() {
        inbox.deliver("Them: Free on Friday?")

        assertEquals("Them: Free on Friday?", inbox.take())
        assertNull(inbox.take())
    }

    @Test
    fun blankTextIsIgnored() {
        inbox.deliver("  \n ")

        assertNull(inbox.take())
    }

    @Test
    fun keepsTheLatestPartOfAVeryLongChatFromAWholeLine() {
        inbox.deliver((1..20_000).joinToString("\n") { "Them: message $it" })

        val kept = inbox.take()!!
        assertTrue(kept.length <= SharedConversationInbox.MAX_CHARS)
        assertTrue(kept.startsWith("Them: message "))
        assertTrue(kept.endsWith("Them: message 20000"))
    }

    @Test
    fun handsSharedScreenshotsOverOnceInOrder() {
        val shared = testPictures(3, prefix = "content://test.shared/")
        inbox.deliverScreenshots(shared)

        assertEquals(shared, inbox.takeScreenshots())
        assertTrue(inbox.takeScreenshots().isEmpty())
        assertNull("Screenshots aren't text", inbox.take())
    }

    @Test
    fun eachShareReplacesWhateverWasWaiting() {
        inbox.deliverScreenshots(testPictures(2))
        inbox.deliver("Them: Free on Friday?")
        assertTrue("Old screenshots never come with new text", inbox.takeScreenshots().isEmpty())
        assertEquals("Them: Free on Friday?", inbox.take())

        inbox.deliver("Them: Free on Friday?")
        inbox.deliverScreenshots(testPictures(1))
        assertNull("Old text never comes with new screenshots", inbox.take())
        assertEquals(1, inbox.takeScreenshots().size)
    }

    @Test
    fun toStringShowsNeitherTheTextNorTheAddresses() {
        inbox.deliverScreenshots(testPictures(2, prefix = "content://test.shared/Screenshot_WhatsApp_"))

        val shown = inbox.toString()

        assertFalse(shown, shown.contains("test.shared") || shown.contains("WhatsApp"))
        assertTrue(shown, shown.contains("2"))
    }
}
