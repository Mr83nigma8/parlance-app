package app.parlance.core.gateway

/** What a model is asked for this request: the same rules, whoever writes. Every text is masked first. */
internal fun PreparedReplyRequest.toPrompt(masker: Masker, nonce: String): ModelPrompt = ReplyPrompt.build(
    messages = messages.map { it.copy(text = masker.mask(it.text)) },
    goal = goal,
    tone = tone,
    count = count,
    nonce = nonce,
    profileFacts = profileFacts.map { it.copy(text = masker.mask(it.text)) },
    askForLearnedFacts = askForLearnedFacts,
    writingStyle = writingStyle?.let(masker::mask),
    topic = topic?.let(masker::mask),
    customTone = customTone?.let(masker::mask),
    draft = draft?.let(masker::mask),
    seenIdeas = seenIdeas.map(masker::mask),
    fromProfile = fromProfile,
    freeTimes = freeTimes,
    spice = spice,
    about = about.map { AboutNote(masker.mask(it.text), it.topic?.let(masker::mask)) },
    turn = turn,
)

/**
 * What a model wrote, checked the same way whoever wrote it: its JSON is parsed strictly, the real names are
 * put back, and only usable suggestions stay. [safetyStop]: a safety filter cut it short.
 */
internal fun suggestionsFrom(text: String, safetyStop: Boolean, masker: Masker, request: PreparedReplyRequest): ReplyOutcome {
    val written = try {
        SuggestionsJson.decodeFromString(ModelSuggestionsDto.serializer(), text)
    } catch (malformed: IllegalArgumentException) {
        return if (safetyStop) ReplyOutcome.Blocked else ReplyOutcome.Unavailable
    }
    // The rules tell the model to write nothing when it shouldn't.
    if (written.suggestions.isEmpty()) return ReplyOutcome.Blocked
    val usable = usableSuggestions(written.suggestions, masker, request.count, request.maxSuggestionLength)
    if (usable.isEmpty()) return ReplyOutcome.Unavailable
    val learned = if (request.askForLearnedFacts) usableLearnedFacts(written.learnedFacts, masker, request.profileFacts) else emptyList()
    return ReplyOutcome.Suggestions(usable, learned)
}
