package app.parlance.feature.assist

import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.core.common.Usernames

/** What screen reading found when the bubble was tapped. Lives in memory only; [toString] leaves text out. */
sealed interface ScreenReading {
    /** Screen reading (the accessibility service) isn't turned on. */
    data object ReaderOff : ScreenReading

    /** No other app's window was on screen to read. */
    data object NoOtherApp : ScreenReading

    /** Reading the other app failed. Only the kind of error is known, never any text. */
    data object Failed : ScreenReading

    /** Every line that was read, in screen order, chat and left-out text alike. */
    class Found(val lines: List<ChatLine>) : ScreenReading {
        override fun toString(): String = "Found(lines=${lines.size})"
    }
}

/** What happens after screen reading. */
sealed interface NextStep {
    /** Messages were found: open the reply screen with them. */
    class Reply(val conversation: CapturedConversation) : NextStep {
        override fun toString(): String = "Reply($conversation)"
    }

    /** Nothing usable was read: try one screenshot instead (Android asks the owner first, every time). */
    data object TryScreenshot : NextStep

    /** No other app was on screen: say so, and read nothing. */
    data object NoChatOnScreen : NextStep
}

/** Decides what the bubble does with a reading, and turns read lines into the reply screen's conversation. */
object CaptureFlow {

    /**
     * Messages go to the reply screen. When screen reading is off, fails or finds no messages (some
     * apps hide their text from it), the screenshot backup is next. With no other app on screen
     * there's nothing to read, so nothing more happens.
     */
    fun afterScreenReading(reading: ScreenReading, source: ChatSource? = null): NextStep = when (reading) {
        ScreenReading.NoOtherApp -> NextStep.NoChatOnScreen
        ScreenReading.ReaderOff, ScreenReading.Failed -> NextStep.TryScreenshot
        is ScreenReading.Found ->
            conversationOf(reading.lines, CaptureMethod.SCREEN_READING, source)?.let { NextStep.Reply(it) } ?: NextStep.TryScreenshot
    }

    /**
     * The chat messages among [lines], in order, with their sender guesses; null if there are none.
     * Times, read receipts, button labels, the page's own text and text outside the conversation are
     * left out. Usernames found among the messages go with them (see [ChatAuthors]), for the reply
     * screen's That's me and That's them (issue #61).
     *
     * In a web browser ([source]), a site that shows everyone's messages on the same side says nothing
     * about who sent them, so when no message sits on the other side, every sender is left unknown for
     * Gemini or a tap to decide.
     */
    fun conversationOf(lines: List<ChatLine>, method: CaptureMethod, source: ChatSource? = null): CapturedConversation? {
        val kept = lines.filter { it.kind == LineKind.MESSAGE && it.text.isNotBlank() }
        if (kept.isEmpty()) return null
        val names = ChatAuthors.namesIn(lines)
        val said = kept.filter { line -> names.none { Usernames.same(it, line.text) } }
        val oneSided = source != null && BrowserSites.isBrowser(source.app) &&
            !(said.any { it.sender == Sender.ME } && said.any { it.sender == Sender.THEM })
        val messages = kept.map { CapturedMessage(it.text, if (oneSided) CapturedSender.UNKNOWN else it.sender.toCaptured()) }
        return CapturedConversation(messages, method, source, names)
    }

    private fun Sender.toCaptured(): CapturedSender = when (this) {
        Sender.ME -> CapturedSender.ME
        Sender.THEM -> CapturedSender.THEM
        Sender.UNKNOWN -> CapturedSender.NOT_SURE
    }
}
