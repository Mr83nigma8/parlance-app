package app.parlance.feature.reply

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
