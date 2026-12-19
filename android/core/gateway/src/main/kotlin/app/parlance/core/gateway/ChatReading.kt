package app.parlance.core.gateway

/**
 * Limits for reading a chat with Gemini (issue #51): screenshots read with its vision, and the
 * senders of pasted text worked out. They keep each request's size and cost bounded.
 */
object ChatReadLimits {
    /** Screenshots in one reading. */
    const val MAX_SCREENSHOTS = 10

    /** Pictures one screenshot may become: a very tall one, such as a scroll capture, is cut into overlapping parts. */
    const val MAX_PARTS_PER_SCREENSHOT = 3

    /**
     * Every picture of one reading together, in bytes as made on the phone. Gemini takes at most
     * 20 MB per request in all, and base64 makes pictures a third bigger.
     */
    const val MAX_PICTURE_BYTES = 10 * 1024 * 1024

    /** Messages kept from one reading: the latest ones. */
    const val MAX_READ_MESSAGES = 150

    /** Messages quoted when working out who sent them: the latest ones. */
    const val MAX_SORT_MESSAGES = 200

    /** Characters of each message quoted when working out who sent it: enough to tell. */
    const val MAX_SORT_MESSAGE_LENGTH = 300
}

/** One picture for Gemini, made on the phone: a JPEG without the photo's metadata. [toString] shows only its size. */
class ChatImage(val mimeType: String, val bytes: ByteArray) {
    override fun toString(): String = "ChatImage($mimeType, ${bytes.size} bytes)"
}

/**
 * The screenshots of one reading. Each holds one picture, or the parts of a tall screenshot from
 * top to bottom. [toString] shows only counts.
 */
class ScreenshotReading private constructor(val screenshots: List<List<ChatImage>>) {
    override fun toString(): String = "ScreenshotReading(${screenshots.size} screenshots)"

    companion object {
        /** The reading, or null when there's nothing to read or it doesn't fit [ChatReadLimits]. */
        fun of(screenshots: List<List<ChatImage>>): ScreenshotReading? {
            val fits = screenshots.size in 1..ChatReadLimits.MAX_SCREENSHOTS &&
                screenshots.all { it.size in 1..ChatReadLimits.MAX_PARTS_PER_SCREENSHOT } &&
                screenshots.sumOf { pictures -> pictures.sumOf { it.bytes.size.toLong() } } <= ChatReadLimits.MAX_PICTURE_BYTES
            return if (fits) ScreenshotReading(screenshots.map { it.toList() }) else null
        }
    }
}

/** A message whose sender may not be known yet: [speaker] is null until it's worked out. [toString] leaves the text out. */
data class ChatLine(val speaker: Speaker?, val text: String) {
    override fun toString(): String = "ChatLine(speaker=$speaker, ${text.length} characters)"
}

/**
 * A request to work out who sent the messages whose sender isn't known, for the latest messages
 * of a conversation that fit [ChatReadLimits]. [toString] leaves the text and names out.
 *
 * @property firstIndex where [lines] start in the conversation the request was built from.
 * @property lines the messages, in order, with their full text.
 * @property names people's names to hide from Gemini.
 */
class PreparedSortRequest internal constructor(val firstIndex: Int, val lines: List<ChatLine>, val names: List<String>) {
    override fun toString(): String = "PreparedSortRequest(from=$firstIndex, ${lines.size} messages, ${names.size} names)"
}

/** Builds the request that works out who sent each message of pasted text. */
object SenderSortRequestBuilder {

    /**
     * Keeps the latest [ChatReadLimits.MAX_SORT_MESSAGES] messages that fit
     * [ReplyLimits.MAX_CONVERSATION_BYTES] once each is cut to
     * [ChatReadLimits.MAX_SORT_MESSAGE_LENGTH] characters. That's never fewer messages than a
     * reply request holds, so every message a reply uses gets a sender. Null when none of them is
     * waiting for one.
     */
    fun build(lines: List<ChatLine>, names: List<String> = emptyList()): PreparedSortRequest? {
        if (lines.isEmpty()) return null
        var first = maxOf(0, lines.size - ChatReadLimits.MAX_SORT_MESSAGES)
        val sizes = lines.map { utf8Size(GeminiJson.encodeToString(MessageDto.serializer(), it.quoted())) }
        var total = 2 + sizes.subList(first, sizes.size).sum() + (lines.size - first - 1)
        while (total > ReplyLimits.MAX_CONVERSATION_BYTES && first < lines.lastIndex) {
            total -= sizes[first] + 1
            first++
        }
        val window = lines.subList(first, lines.size)
        if (window.none { it.speaker == null }) return null
        return PreparedSortRequest(first, window.toList(), cleanNames(names))
    }
}

/** The message as it's quoted to work out senders: trimmed, cut short, and "unknown" when its sender isn't known. */
internal fun ChatLine.quoted(): MessageDto =
    MessageDto(speaker?.wireName ?: UNKNOWN_SENDER, text.trimForGateway().cutTo(ChatReadLimits.MAX_SORT_MESSAGE_LENGTH))

internal const val UNKNOWN_SENDER = "unknown"

/** At most [max] UTF-16 units, never ending between a surrogate pair. */
internal fun String.cutTo(max: Int): String {
    if (length <= max) return this
    val end = if (this[max - 1].isHighSurrogate()) max - 1 else max
    return substring(0, end)
}

/** The speaker Gemini named in its answer ("me" or "them"), or null for anything else. */
internal fun speakerFromWire(value: String): Speaker? = Speaker.entries.firstOrNull { it.wireName == value }

/** Why a request to Gemini gave nothing usable. */
sealed interface GeminiProblem {
    /** No Gemini API key is saved in Settings yet. Nothing was sent. */
    data object NoKey : GeminiProblem

    /** A key is saved but can't be read. Nothing was sent. */
    data object KeyUnreadable : GeminiProblem

    /** Gemini refused the key. */
    data object KeyRejected : GeminiProblem

    /** The phone's own daily limit of [limit] requests is used up. Nothing was sent. */
    data class DailyLimitReached(val limit: Int) : GeminiProblem

    /** Gemini says the key is out of quota or credit, or billing isn't set up. */
    data object QuotaExhausted : GeminiProblem

    /** The phone couldn't reach Gemini. */
    data object NoConnection : GeminiProblem

    /** Gemini refused Parlance's request itself, or the model is gone: Parlance needs an update. */
    data object NeedsUpdate : GeminiProblem

    /** Gemini's safety filters declined. */
    data object Blocked : GeminiProblem

    /** Gemini failed, or its answer couldn't be read. */
    data object Unavailable : GeminiProblem
}

/** What came back from reading screenshots. */
sealed interface ChatReadOutcome {
    /** The chat, oldest first, with who sent each message. Their text stays out of [toString]. */
    data class Read(val messages: List<ConversationMessage>) : ChatReadOutcome

    /** Gemini found no chat messages in the screenshots. */
    data object NothingFound : ChatReadOutcome

    data class Failed(val problem: GeminiProblem) : ChatReadOutcome
}

/** What came back from working out who sent each message. */
sealed interface SenderSortOutcome {
    /** Who sent each message of the request, in its order. Known senders are as they were. */
    data class Sorted(val speakers: List<Speaker>) : SenderSortOutcome

    data class Failed(val problem: GeminiProblem) : SenderSortOutcome
}

/**
 * Reads a chat with Gemini, so nobody has to type "Me:" or "Them:" (owner decision, 2026-12-18).
 * Problems come back as values rather than exceptions (cancellation aside), and nothing is logged
 * or stored.
 */
interface ChatReader {
    /** Reads the messages in chat screenshots, with who sent each, in one request. */
    suspend fun readScreenshots(reading: ScreenshotReading): ChatReadOutcome

    /** Works out who sent each message whose sender isn't known, from the text alone. */
    suspend fun sortSenders(request: PreparedSortRequest): SenderSortOutcome
}

/**
 * Removes a run of messages that repeats the run just before it, as when two overlapping
 * screenshots are read one after the other: a, b, c, b, c, d becomes a, b, c, d. Longer runs are
 * checked first. Gemini is asked to merge overlaps itself; this catches any it misses. A message
 * sent twice in a row is kept once, which changes nothing for a reply.
 */
internal fun dropRepeatedRuns(messages: List<ConversationMessage>): List<ConversationMessage> {
    val kept = ArrayList<ConversationMessage>(messages.size)
    var next = 0
    while (next < messages.size) {
        val longest = minOf(kept.size, messages.size - next)
        val repeat = (longest downTo 1).firstOrNull { run ->
            (0 until run).all { kept[kept.size - run + it] == messages[next + it] }
        }
        if (repeat != null) {
            next += repeat
        } else {
            kept += messages[next]
            next++
        }
    }
    return kept
}
