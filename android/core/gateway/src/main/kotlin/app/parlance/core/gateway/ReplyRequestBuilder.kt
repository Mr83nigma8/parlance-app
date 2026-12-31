package app.parlance.core.gateway

/**
 * A request for reply suggestions (or profile-based openers) that already fits every limit in
 * [ReplyLimits]. [toString] leaves the conversation, profile details and names out.
 *
 * @property messages the messages that will be sent, cleaned and split to fit. Empty for profile openers.
 * @property count how many suggestions to ask for.
 * @property leftOutMessages how many of the oldest messages didn't fit, in full or in part.
 * @property names people's names to hide from Gemini; placeholders stand in for them.
 * @property profileFacts confirmed details from the chosen person's X Vault profile (issue #62).
 * @property isOpener true when starting a conversation from a profile with an empty chat.
 * @property askForLearnedFacts true when Gemini should also notice new facts in the chat to suggest saving.
 * @property writingStyle a summary of how the owner writes, on one line, or null (issue #142).
 * @property topic something the owner wants to bring up, on one line, or null (issue #166).
 * @property customTone the tone in the owner's own words, on one line, for [ReplyTone.CUSTOM].
 * @property draft a message the owner wrote, to be rewritten instead of answering the chat.
 * @property seenIdeas ideas he's already seen for this chat, so new ones are different.
 * @property freeTimes when he's free, in words. Never what's in his calendar.
 * @property fromProfile some of [profileFacts] are what the other person's own profile says.
 * @property spice how much heat, never more than fits: see [ReplyRequestBuilder.spiceThatFits].
 * @property about what the owner has noted about himself, so ideas can say true things about him.
 * @property turn which way he wants a rewrite of [draft] to go, or null for three different ones.
 */
class PreparedReplyRequest internal constructor(
    val messages: List<ConversationMessage>,
    val goal: ReplyGoal,
    val tone: ReplyTone,
    val count: Int,
    val leftOutMessages: Int,
    val names: List<String>,
    val profileFacts: List<ProfileFact> = emptyList(),
    val isOpener: Boolean = false,
    val askForLearnedFacts: Boolean = false,
    val writingStyle: String? = null,
    val topic: String? = null,
    val customTone: String? = null,
    val draft: String? = null,
    val seenIdeas: List<String> = emptyList(),
    val fromProfile: Boolean = false,
    val freeTimes: List<String> = emptyList(),
    val spice: ReplySpice = ReplySpice.OFF,
    val about: List<AboutNote> = emptyList(),
    val turn: RewriteTurn? = null,
) {
    /** The longest suggestion that's usable. A long message of his own may come back about as long. */
    internal val maxSuggestionLength: Int
        get() = if (draft == null) ReplyLimits.MAX_SUGGESTION_LENGTH else maxOf(ReplyLimits.MAX_SUGGESTION_LENGTH, rewriteLength(draft) + 200)

    /** The other person says they're under 18, in the chat or on their profile. */
    val showsUnder18: Boolean by lazy {
        messages.any { it.speaker == Speaker.THEM && saysUnder18(it.text) } ||
            profileFacts.any { saysUnder18(it.text) || (fromProfile && profileLineSaysUnder18(it.text)) }
    }

    override fun toString(): String =
        "PreparedReplyRequest(${messages.size} messages, ${names.size} names, ${profileFacts.size} profileFacts, " +
            "goal=$goal, tone=$tone, count=$count, leftOut=$leftOutMessages, opener=$isOpener, learn=$askForLearnedFacts, styled=${writingStyle != null}, topic=${topic != null}, draft=${draft != null}, seen=${seenIdeas.size}, spice=$spice, about=${about.size}, turn=$turn)"
}

/**
 * How the user's Names-to-hide list fits [ReplyLimits] (issue #62). [toString] reports counts only.
 */
data class NamesInspection(
    val usable: List<String>,
    val tooLongCount: Int,
    val overLimitCount: Int,
) {
    val hasIssues: Boolean get() = tooLongCount > 0 || overLimitCount > 0

    override fun toString(): String =
        "NamesInspection(${usable.size} usable, $tooLongCount tooLong, $overLimitCount overLimit)"
}

/** Turns the person's labelled messages (and optional confirmed profile details) into a request that fits [ReplyLimits]. */
object ReplyRequestBuilder {

    /**
     * Checks a list of names against [ReplyLimits.MAX_NAMES] and [ReplyLimits.MAX_NAME_LENGTH],
     * returning the usable names plus counts of any that were too long or past the limit.
     */
    fun inspectNames(names: List<String>): NamesInspection {
        val trimmed = names.map { it.trimForGateway() }.filter { it.isNotEmpty() }
        var tooLong = 0
        val valid = ArrayList<String>()
        for (name in trimmed) {
            if (name.length > ReplyLimits.MAX_NAME_LENGTH) {
                tooLong++
            } else if (name !in valid) {
                valid += name
            }
        }
        val overLimit = maxOf(0, valid.size - ReplyLimits.MAX_NAMES)
        return NamesInspection(
            usable = valid.take(ReplyLimits.MAX_NAMES),
            tooLongCount = tooLong,
            overLimitCount = overLimit,
        )
    }

    /**
     * Cleans each message (trimmed, blank ones dropped), splits any longer than
     * [ReplyLimits.MAX_MESSAGE_LENGTH] into consecutive parts, and keeps the most recent messages
     * that fit [ReplyLimits.MAX_MESSAGES] and [ReplyLimits.MAX_CONVERSATION_BYTES]: the latest
     * messages matter most for a reply. [names] are trimmed, and blank or overlong ones dropped.
     * Returns null when no message has any text unless [allowOpenerWithoutChat] is true.
     */
    fun build(
        messages: List<ConversationMessage>,
        goal: ReplyGoal,
        tone: ReplyTone,
        count: Int = ReplyLimits.MAX_SUGGESTIONS,
        names: List<String> = emptyList(),
        profileFacts: List<ProfileFact> = emptyList(),
        allowOpenerWithoutChat: Boolean = false,
        askForLearnedFacts: Boolean = false,
        writingStyle: String? = null,
        topic: String? = null,
        customTone: String? = null,
        draft: String? = null,
        seenIdeas: List<String> = emptyList(),
        fromProfile: Boolean = false,
        freeTimes: List<String> = emptyList(),
        spice: ReplySpice = ReplySpice.OFF,
        about: List<AboutNote> = emptyList(),
        turn: RewriteTurn? = null,
    ): PreparedReplyRequest? {
        require(count in 1..ReplyLimits.MAX_SUGGESTIONS) {
            "Ask for 1 to ${ReplyLimits.MAX_SUGGESTIONS} suggestions."
        }
        val parts = ArrayList<Part>()
        messages.forEachIndexed { index, message ->
            for (piece in splitLongText(message.text.trimForGateway(), ReplyLimits.MAX_MESSAGE_LENGTH)) {
                parts += Part(index, message.speaker, piece)
            }
        }
        val cleanedProfile = cleanProfileFacts(profileFacts)
        val ownDraft = draft?.trimForGateway()?.takeIf { it.isNotEmpty() }
        // Never cut: half a message would be rewritten as if it were all of it.
        if (ownDraft != null && ownDraft.length > ReplyLimits.MAX_MESSAGE_LENGTH) return null
        if (parts.isEmpty() && !allowOpenerWithoutChat && ownDraft == null) return null

        val keptMessages: List<ConversationMessage>
        val leftOut: Int
        if (parts.isEmpty()) {
            keptMessages = emptyList()
            leftOut = 0
        } else {
            var first = maxOf(0, parts.size - ReplyLimits.MAX_MESSAGES)
            // Bytes as quoted: the list's brackets, each message, and a comma between each pair. Exact,
            // because that's how the list is written (see encodeConversation).
            val sizes = parts.map { utf8Size(GeminiJson.encodeToString(MessageDto.serializer(), it.dto)) }
            var total = 2 + sizes.subList(first, sizes.size).sum() + (parts.size - first - 1)
            while (total > ReplyLimits.MAX_CONVERSATION_BYTES && first < parts.lastIndex) {
                total -= sizes[first] + 1
                first++
            }
            keptMessages = parts.subList(first, parts.size).map { ConversationMessage(it.speaker, it.text) }
            leftOut = parts.subList(0, first).map { it.messageIndex }.distinct().size
        }

        val isOpener = keptMessages.isEmpty() && ownDraft == null
        return PreparedReplyRequest(
            messages = keptMessages,
            goal = goal,
            tone = tone,
            count = count,
            leftOutMessages = leftOut,
            names = cleanNames(names),
            profileFacts = cleanedProfile,
            isOpener = isOpener,
            askForLearnedFacts = askForLearnedFacts && !isOpener && ownDraft == null,
            writingStyle = writingStyle?.let(::oneLine),
            topic = topic?.let(::oneLine),
            customTone = customTone?.let(::oneLine)?.take(ReplyLimits.MAX_CUSTOM_TONE_LENGTH)?.takeIf { tone == ReplyTone.CUSTOM },
            draft = ownDraft,
            seenIdeas = seenIdeas.map { it.trimForGateway().take(ReplyLimits.MAX_SUGGESTION_LENGTH) }
                .filter { it.isNotEmpty() }.takeLast(ReplyLimits.MAX_SEEN_IDEAS),
            fromProfile = fromProfile && cleanedProfile.isNotEmpty(),
            freeTimes = freeTimes.take(ReplyLimits.MAX_FREE_TIMES).mapNotNull(::oneLine),
            spice = spiceThatFits(spice, goal, theyWrote = ownDraft != null || keptMessages.any { it.speaker == Speaker.THEM }),
            about = cleanAboutNotes(about),
            turn = turn.takeIf { ownDraft != null },
        )
    }

    /** Each note on one line and never too long, blank and repeated ones dropped, as many as fit [ReplyLimits]. */
    fun cleanAboutNotes(notes: List<AboutNote>): List<AboutNote> {
        val kept = ArrayList<AboutNote>()
        val seen = HashSet<String>()
        var bytes = 2 // JSON list brackets
        for (note in notes) {
            if (kept.size == ReplyLimits.MAX_ABOUT_NOTES) break
            val text = splitLongText(note.text.onOneLine(), ReplyLimits.MAX_ABOUT_NOTE_LENGTH).firstOrNull() ?: continue
            if (!seen.add(text.lowercase())) continue
            val topic = note.topic?.let { splitLongText(it.onOneLine(), ReplyLimits.MAX_ABOUT_TOPIC_LENGTH).firstOrNull() }
            val size = utf8Size(GeminiJson.encodeToString(AboutNoteDto.serializer(), AboutNoteDto(text, topic))) + if (kept.isEmpty()) 0 else 1
            if (bytes + size > ReplyLimits.MAX_ABOUT_BYTES) break
            bytes += size
            kept += AboutNote(text, topic)
        }
        return kept
    }

    /**
     * [chosen], or less where that much doesn't fit: none for goals that calm or end things, and at most
     * [ReplySpice.WARM_UP] until the other person has written, because nobody asked for a hot first message.
     */
    fun spiceThatFits(chosen: ReplySpice, goal: ReplyGoal, theyWrote: Boolean): ReplySpice = when {
        !goal.takesSpice -> ReplySpice.OFF
        theyWrote -> chosen
        else -> minOf(chosen, ReplySpice.WARM_UP)
    }

    internal fun cleanProfileFacts(facts: List<ProfileFact>): List<ProfileFact> {
        val kept = ArrayList<ProfileFact>()
        var bytes = 2 // JSON list brackets
        for (fact in facts) {
            if (kept.size >= ReplyLimits.MAX_PROFILE_FACTS) break
            val category = fact.category.trimForGateway().lowercase()
            if (category !in ReplyLimits.ALLOWED_FACT_CATEGORIES) continue
            val text = splitLongText(fact.text.trimForGateway(), ReplyLimits.MAX_PROFILE_FACT_LENGTH).firstOrNull() ?: continue
            val candidate = ProfileFact(category, text)
            val entryBytes = utf8Size(GeminiJson.encodeToString(ProfileFactDto.serializer(), ProfileFactDto(category, text)))
            val separator = if (kept.isEmpty()) 0 else 1
            if (bytes + separator + entryBytes > ReplyLimits.MAX_PROFILE_BYTES) break
            bytes += separator + entryBytes
            kept += candidate
        }
        return kept
    }

    /** One line, so it can't pass for another rule. Null when it's blank. */
    private fun oneLine(text: String): String? =
        splitLongText(text.onOneLine(), ReplyLimits.MAX_WRITING_STYLE_LENGTH).firstOrNull()

    private class Part(val messageIndex: Int, val speaker: Speaker, val text: String) {
        val dto = MessageDto(speaker.wireName, text)
    }
}

/** Names to hide, trimmed, with blank or overlong ones dropped, up to [ReplyLimits.MAX_NAMES]. */
internal fun cleanNames(names: List<String>): List<String> = ReplyRequestBuilder.inspectNames(names).usable

private val SPACES = Regex("\\s+")

private fun String.onOneLine(): String = replace(SPACES, " ").trimForGateway()

/** The longest a rewrite of [draft] should be: as short as any idea, or with a little room around a long message. */
internal fun rewriteLength(draft: String): Int = (draft.length + 150).coerceIn(300, 900)

internal fun utf8Size(text: String): Int = text.encodeToByteArray().size

/** The messages as the JSON list that's quoted to Gemini: [{"from":"them","text":"…"},…]. */
internal fun encodeConversation(messages: List<MessageDto>): String =
    messages.joinToString(separator = ",", prefix = "[", postfix = "]") {
        GeminiJson.encodeToString(MessageDto.serializer(), it)
    }

/**
 * Trims what JavaScript's String.trim() removes, as the gateway did (including U+FEFF), as well as
 * everything Kotlin counts as whitespace.
 */
internal fun String.trimForGateway(): String = trim { it.isWhitespace() || it == '\uFEFF' }

/**
 * Splits [text] into parts of at most [maxLength] UTF-16 units, breaking after whitespace where it
 * can and never inside a surrogate pair. Parts are trimmed, and empty ones are dropped.
 */
internal fun splitLongText(text: String, maxLength: Int): List<String> {
    require(maxLength >= 2) { "maxLength must leave room for a surrogate pair." }
    val parts = ArrayList<String>()
    var start = 0
    while (text.length - start > maxLength) {
        val hardEnd = start + maxLength
        val lowestBreak = start + maxLength / 2
        var end = hardEnd
        while (end > lowestBreak && !text[end - 1].isWhitespace()) end--
        if (end <= lowestBreak) {
            // No space in the second half of the window: cut there, but not between a surrogate pair.
            end = if (text[hardEnd - 1].isHighSurrogate()) hardEnd - 1 else hardEnd
        }
        parts.addTrimmed(text.substring(start, end))
        start = end
    }
    parts.addTrimmed(text.substring(start))
    return parts
}

private fun MutableList<String>.addTrimmed(piece: String) {
    val trimmed = piece.trimForGateway()
    if (trimmed.isNotEmpty()) add(trimmed)
}
