package app.parlance.feature.assist

import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Every chat line here is made-up test data, not anything read from a real screen.
class ChatExtractorTest {

    private fun node(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        text: String? = null,
        description: String? = null,
        visible: Boolean = true,
        sensitive: Boolean = false,
        editable: Boolean = false,
        list: Boolean = false,
        clickable: Boolean = false,
        children: List<ScreenNode> = emptyList(),
    ) = ScreenNode(Box(left, top, right, bottom), text, description, visible, sensitive, editable, list, clickable, children)

    private fun Extraction.messageTexts() = messages.map { it.text }

    private fun Extraction.senders() = messages.map { it.sender }

    private fun Extraction.kindOf(text: String) = lines.single { it.text == text }.kind

    @Test
    fun readsMessagesInScreenOrderEvenWhenTheTreeListsThemBackwards() {
        val conversation = node(
            0, 200, 1000, 1700, list = true,
            children = listOf(
                node(600, 900, 960, 960, text = "See you at 8"),
                node(40, 700, 500, 760, text = "Dinner on Friday?"),
                node(40, 500, 560, 560, text = "Hey! How was the hike?"),
            ),
        )
        val result = ChatExtractor.extract(node(0, 0, 1000, 2000, children = listOf(conversation)))

        assertEquals(listOf("Hey! How was the hike?", "Dinner on Friday?", "See you at 8"), result.messageTexts())
        assertEquals(listOf(Sender.THEM, Sender.THEM, Sender.ME), result.senders())
        assertTrue(result.foundConversation)
    }

    @Test
    fun neverReadsPasswordFieldsTypedTextOrAnythingInsideThem() {
        val root = node(
            0, 0, 1000, 2000,
            children = listOf(
                node(
                    0, 200, 1000, 1700, list = true,
                    children = listOf(node(40, 300, 400, 360, text = "Hi there")),
                ),
                node(40, 1500, 600, 1560, text = "hunter2", sensitive = true),
                node(
                    20, 1750, 980, 1850, text = "half-written reply", sensitive = true, editable = true,
                    children = listOf(node(30, 1760, 900, 1840, text = "inside the message box")),
                ),
            ),
        )
        val everything = ChatExtractor.extract(root).lines.joinToString(" ") { it.text }

        assertEquals("Hi there", everything)
        assertFalse(everything.contains("hunter2"))
        assertFalse(everything.contains("half-written"))
        assertFalse(everything.contains("inside the message box"))
    }

    @Test
    fun findsTheConversationBesideAChatListOnTheInnerScreen() {
        // The Fold's inner screen: chat list on the left, conversation on the right,
        // message box under the conversation. The list has more text than the conversation.
        val chatList = node(
            0, 100, 800, 1500, list = true,
            children = listOf(
                node(40, 150, 300, 200, text = "Alex"),
                node(40, 210, 600, 260, text = "See you soon"),
                node(40, 300, 300, 350, text = "Sam"),
                node(40, 360, 600, 410, text = "Lunch tomorrow?"),
                node(40, 450, 300, 500, text = "Jordan"),
                node(40, 510, 600, 560, text = "Thanks!"),
            ),
        )
        val conversation = node(
            800, 100, 2000, 1300, list = true,
            children = listOf(
                node(840, 200, 1300, 260, text = "Hi Alex"),
                node(1500, 300, 1960, 360, text = "Hey! What's up?"),
                node(840, 400, 1400, 460, text = "Want to get coffee?"),
            ),
        )
        val messageBox = node(820, 1350, 1980, 1450, sensitive = true, editable = true)
        val result = ChatExtractor.extract(node(0, 0, 2000, 1500, children = listOf(chatList, conversation, messageBox)))

        assertEquals(listOf("Hi Alex", "Hey! What's up?", "Want to get coffee?"), result.messageTexts())
        // Measured against the conversation pane, not the window (where "Hi Alex" sits right of center).
        assertEquals(listOf(Sender.THEM, Sender.ME, Sender.THEM), result.senders())
        assertEquals(LineKind.OUTSIDE, result.kindOf("Lunch tomorrow?"))
    }

    @Test
    fun prefersTheMessageListInsideAPagerOverTheWholePager() {
        val messages = node(
            0, 100, 1000, 1500, list = true,
            children = listOf(
                node(40, 200, 400, 260, text = "One"),
                node(600, 300, 960, 360, text = "Two"),
                node(40, 400, 400, 460, text = "Three"),
                node(600, 500, 960, 560, text = "Four"),
            ),
        )
        val quickReplies = node(
            0, 1600, 1000, 1700, list = true,
            children = listOf(
                node(20, 1610, 300, 1690, text = "Sounds good"),
                node(320, 1610, 500, 1690, text = "Haha"),
            ),
        )
        val pager = node(0, 0, 1000, 2000, list = true, children = listOf(messages, quickReplies))
        val result = ChatExtractor.extract(node(0, 0, 1000, 2000, children = listOf(pager)))

        assertEquals(listOf("One", "Two", "Three", "Four"), result.messageTexts())
        assertEquals(listOf(Sender.THEM, Sender.ME, Sender.THEM, Sender.ME), result.senders())
        assertEquals(LineKind.OUTSIDE, result.kindOf("Sounds good"))
    }

    @Test
    fun leavesOutTimesReceiptsDateSeparatorsAndTheTitleBar() {
        val conversation = node(
            0, 200, 1000, 1800, list = true,
            children = listOf(
                node(450, 220, 550, 260, text = "Today"),
                node(40, 300, 400, 360, text = "Hey there"),
                node(300, 370, 400, 400, text = "10:42 PM"),
                node(880, 600, 960, 630, text = "Seen"),
                node(40, 700, 200, 760, text = "Today"),
            ),
        )
        val title = node(150, 60, 400, 120, text = "Alex")
        val result = ChatExtractor.extract(node(0, 0, 1000, 2000, children = listOf(title, conversation)))

        // A centered "Today" is a date separator; a "Today" in their bubble is a reply.
        assertEquals(listOf("Hey there", "Today"), result.messageTexts())
        assertEquals(listOf(Sender.THEM, Sender.THEM), result.senders())
        assertEquals(LineKind.OUTSIDE, result.kindOf("Alex"))
        assertEquals(LineKind.LABEL, result.kindOf("10:42 PM"))
        assertEquals(LineKind.LABEL, result.kindOf("Seen"))
        assertEquals(LineKind.LABEL, result.lines.first { it.text == "Today" }.kind)
    }

    /** A browser gives the page's title as the text of the whole page. It came in as a message (2026-12-28). */
    @Test
    fun aPagesTitleIsNotAMessageButABubbleWithPartsIs() {
        val bubbles = List(5) { node(0, 200 + it * 100, 600, 280 + it * 100, text = "TEST message $it") }
        val page = node(0, 100, 1000, 1900, text = "TEST Riverdate messages", children = bubbles)
        assertEquals(List(5) { "TEST message $it" }, ChatExtractor.extract(page, chatArea = Box(0, 100, 1000, 1900)).messageTexts())

        val bubble = node(
            0, 200, 600, 320, text = "TEST See you at eight",
            children = listOf(node(0, 290, 100, 320, text = "TEST heart"), node(100, 290, 200, 320, text = "TEST edited")),
        )
        assertTrue("TEST See you at eight" in ChatExtractor.extract(bubble, chatArea = Box(0, 100, 1000, 1900)).messageTexts())
    }

    @Test
    fun usesADescriptionOnlyWhenNothingInsideHasText() {
        val conversation = node(
            0, 200, 1000, 1800, list = true,
            children = listOf(
                node(40, 300, 500, 600, description = "Photo of a beach at sunset"),
                node(
                    40, 700, 500, 780, description = "Alex: Hi there",
                    children = listOf(node(50, 710, 490, 770, text = "Hi there")),
                ),
                node(880, 1700, 960, 1760, description = "Send", clickable = true),
            ),
        )
        val result = ChatExtractor.extract(node(0, 0, 1000, 2000, children = listOf(conversation)))

        assertEquals(listOf("Photo of a beach at sunset", "Hi there"), result.messageTexts())
        assertFalse(result.lines.any { it.text == "Alex: Hi there" })
        assertEquals(LineKind.LABEL, result.kindOf("Send"))
    }

    @Test
    fun skipsHiddenTextAndReadsRepeatedTextOnce() {
        val conversation = node(
            0, 200, 1000, 1800, list = true,
            children = listOf(
                node(40, 300, 500, 380, text = "Hidden draft", visible = false),
                node(
                    40, 400, 500, 480, text = "Hello",
                    children = listOf(node(50, 410, 490, 470, text = "Hello")),
                ),
            ),
        )
        val result = ChatExtractor.extract(node(0, 0, 1000, 2000, children = listOf(conversation)))

        assertEquals(listOf("Hello"), result.lines.map { it.text })
    }

    @Test
    fun usesTheWholeWindowWhenNothingScrolls() {
        val root = node(
            0, 0, 1000, 2000,
            children = listOf(node(40, 300, 300, 360, text = "Hi"), node(700, 400, 960, 460, text = "Hey")),
        )
        val result = ChatExtractor.extract(root)

        assertFalse(result.foundConversation)
        assertEquals(listOf(Sender.THEM, Sender.ME), result.senders())
    }

    @Test
    fun rightToLeftLanguagesSwapTheSides() {
        val root = node(
            0, 0, 1000, 2000,
            children = listOf(node(40, 300, 300, 360, text = "Hi"), node(700, 400, 960, 460, text = "Hey")),
        )
        assertEquals(listOf(Sender.ME, Sender.THEM), ChatExtractor.extract(root, rtl = true).senders())
    }

    @Test
    fun cleansUpWhitespaceAndInvisibleCharacters() {
        val root = node(0, 0, 1000, 2000, children = listOf(node(40, 300, 600, 400, text = "\u2068Hey\u2069\n  how   are\u00A0you?")))
        assertEquals(listOf("Hey how are you?"), ChatExtractor.extract(root).messageTexts())
    }

    @Test
    fun textNeverAppearsInToString() {
        val secret = "a very private message"
        val snapshot = node(0, 0, 10, 10, text = secret, description = secret)
        val line = ChatLine(secret, LineKind.MESSAGE, Sender.ME)
        val extraction = ChatExtractor.extract(node(0, 0, 1000, 2000, children = listOf(node(40, 40, 400, 100, text = secret))))
        val result = CaptureFlow.conversationOf(listOf(line), CaptureMethod.SCREEN_READING)
        val reading = ScreenReading.Found(listOf(line))
        val recognized = RecognizedLine(secret, Box(0, 0, 10, 10))

        val descriptions = listOf(snapshot, line, extraction, result, reading, recognized).map { it.toString() }
        for (described in descriptions) {
            assertFalse(described, described.contains("private"))
        }
    }

    /**
     * An invented web page like a dating site's chat (issue #61): a menu, an upgrade banner and a list
     * of who's online around a conversation that sits in no list of its own, with usernames, times, a
     * safety notice and typing dots among the messages.
     */
    private val datingPage = node(
        0, 0, 1248, 1972,
        children = listOf(
            node(0, 60, 300, 140, text = "Menu"),
            node(320, 60, 520, 140, text = "NEW"),
            node(0, 160, 1248, 260, text = "Upgrade to Lifetime! 9 days left"),
            node(
                900, 280, 1248, 1800, list = true,
                children = listOf(node(920, 400, 1240, 460, text = "Online now: 214"), node(920, 480, 1240, 540, text = "Velvet_Fox")),
            ),
            node(40, 420, 300, 470, text = "MOONL1GHT"),
            node(40, 480, 500, 520, text = "Nov 3, 2026 - 2 days, 5 hours."),
            node(40, 530, 640, 590, text = "Hey you, love the profile pic"),
            node(40, 620, 300, 670, text = "NightOwl_88"),
            node(40, 680, 500, 720, text = "Nov 3, 2026 - 1 day, 3 hours."),
            node(40, 730, 500, 790, text = "Thanks! Yours too"),
            node(40, 1500, 860, 1600, text = "At NightOwl, we will never ask for sensitive information like your bank details or password."),
            node(40, 1620, 120, 1660, text = "..."),
            node(0, 1800, 1248, 1900, sensitive = true, editable = true),
        ),
    )

    /** The chat area the owner framed: the conversation, left of the list of who's online. */
    private val chatArea = Box(0, 400, 900, 1700)

    @Test
    fun withoutAFrameTheWrongListIsReadAsTheChat() {
        // What the owner saw on a website before frames: the page's own text came in as the chat.
        assertEquals(listOf("Online now: 214", "Velvet_Fox"), ChatExtractor.extract(datingPage).messageTexts())
        assertEquals(Box(900, 280, 1248, 1800), ChatExtractor.conversationArea(datingPage))
    }

    @Test
    fun aChatAreaFrameKeepsOnlyWhatIsInsideItWithoutThePagesText() {
        val framed = ChatExtractor.extract(datingPage, chatArea = chatArea)

        assertEquals(listOf("MOONL1GHT", "Hey you, love the profile pic", "NightOwl_88", "Thanks! Yours too"), framed.messageTexts())
        for (outside in listOf("Menu", "NEW", "Upgrade to Lifetime! 9 days left", "Online now: 214", "Velvet_Fox")) {
            assertEquals(outside, LineKind.OUTSIDE, framed.kindOf(outside))
        }
        for (label in listOf("Nov 3, 2026 - 2 days, 5 hours.", "...", "At NightOwl, we will never ask for sensitive information like your bank details or password.")) {
            assertEquals(label, LineKind.LABEL, framed.kindOf(label))
        }
    }

    @Test
    fun onAWebsiteTheUsernamesAreFoundAndOneSidedGuessesAreLeftOpen() {
        val source = ChatSource("com.android.chrome", "nightowl-social.example")

        val conversation = CaptureFlow.conversationOf(ChatExtractor.extract(datingPage, chatArea = chatArea).lines, CaptureMethod.SCREEN_READING, source)!!

        assertEquals(listOf("MOONL1GHT", "NightOwl_88"), conversation.names)
        assertEquals(List(4) { CapturedSender.UNKNOWN }, conversation.messages.map { it.sender })
        assertEquals(source, conversation.source)
    }
}
