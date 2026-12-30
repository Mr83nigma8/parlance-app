package app.parlance.core.gateway

import java.util.Base64
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient

/** Most output tokens for a key test: enough for a one-word answer after a little thinking. */
internal const val KEY_TEST_MAX_OUTPUT_TOKENS = 256

/** Finish reasons that mean Gemini's safety filters stopped the answer. */
private val SAFETY_STOPS = setOf("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII")

/**
 * Gets reply suggestions from Gemini, straight from the phone with the owner's key, reads chats
 * (screenshots, and who sent each pasted message), and tests the key. Make one per app: it keeps a
 * connection pool.
 *
 * @param keys where Settings keeps the key.
 * @param cap the phone's daily request limit.
 */
fun geminiService(keys: GeminiKeySource, cap: DailyRequestCap, config: GeminiConfig = GeminiConfig.DEFAULT): GeminiService =
    GeminiService(config, keys, cap, ::defaultGeminiClient)

/**
 * Each request: read the key, count it against the daily cap, mask names and contact details,
 * quote the chat as data, ask for JSON in a fixed schema, then parse the answer strictly, put the
 * real values back and keep only usable suggestions. A conversation leaves the phone only here,
 * only to Gemini over HTTPS, and only when the person asks; nothing is logged or stored, and each
 * request tells Google not to keep it in the project's AI Studio logs. Screenshots go the same
 * way, as pictures inline in one request; names in a picture can't be masked.
 */
class GeminiService internal constructor(
    private val config: GeminiConfig,
    private val keys: GeminiKeySource,
    private val cap: DailyRequestCap,
    clientFactory: () -> OkHttpClient,
    private val nonce: () -> String = ReplyPrompt::newNonce,
    pause: suspend (Long) -> Unit = { delay(it) },
) : ReplyRepository, GeminiKeyTester, ChatReader, ProfileReader, PhotoRater, ProfileWriter, DateIdeaMaker, BackgroundCleaner {

    private val http = GeminiHttp(config, clientFactory, pause)

    override suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome {
        if (request.goal != ReplyGoal.END_KINDLY && request.showsUnder18) return ReplyOutcome.Under18
        return try {
            val key = when (val stored = keys.storedKey()) {
                is StoredKey.Present -> stored.key
                StoredKey.Missing -> return ReplyOutcome.NoKey
                StoredKey.Unreadable -> return ReplyOutcome.KeyUnreadable
            }
            if (!cap.tryUse()) return ReplyOutcome.DailyLimitReached(cap.status().limit)
            val masker = Masker(request.names)
            val prompt = ReplyPrompt.build(
                messages = request.messages.map { it.copy(text = masker.mask(it.text)) },
                goal = request.goal,
                tone = request.tone,
                count = request.count,
                nonce = nonce(),
                profileFacts = request.profileFacts.map { it.copy(text = masker.mask(it.text)) },
                askForLearnedFacts = request.askForLearnedFacts,
                writingStyle = request.writingStyle?.let(masker::mask),
                topic = request.topic?.let(masker::mask),
                customTone = request.customTone?.let(masker::mask),
                draft = request.draft?.let(masker::mask),
                seenIdeas = request.seenIdeas.map(masker::mask),
                fromProfile = request.fromProfile,
                freeTimes = request.freeTimes,
                spice = request.spice,
                about = request.about.map { AboutNote(masker.mask(it.text), it.topic?.let(masker::mask)) },
                turn = request.turn,
            )
            when (val result = http.generateContent(key, suggestionsRequestBody(prompt))) {
                is CallResult.Answered -> readSuggestions(result.body, masker, request)
                is CallResult.Failed -> result.failure.toReplyOutcome()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            // Deliberately not logged: messages from lower layers could quote the request.
            ReplyOutcome.Unavailable
        }
    }

    override suspend fun readScreenshots(reading: ScreenshotReading): ChatReadOutcome {
        return try {
            val key = when (val stored = keys.storedKey()) {
                is StoredKey.Present -> stored.key
                StoredKey.Missing -> return ChatReadOutcome.Failed(GeminiProblem.NoKey)
                StoredKey.Unreadable -> return ChatReadOutcome.Failed(GeminiProblem.KeyUnreadable)
            }
            if (!cap.tryUse()) return ChatReadOutcome.Failed(GeminiProblem.DailyLimitReached(cap.status().limit))
            val body = screenshotsRequestBody(reading, ScreenshotPrompt.systemInstruction, ScreenshotPrompt.REQUEST, ScreenshotPrompt.schema)
            when (val result = http.generateContent(key, body, SCREENSHOT_CALL_TIMEOUT_SECONDS)) {
                is CallResult.Answered -> readMessages(result.body)
                is CallResult.Failed -> ChatReadOutcome.Failed(result.failure.toProblem())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            ChatReadOutcome.Failed(GeminiProblem.Unavailable)
        }
    }

    override suspend fun readProfile(reading: ScreenshotReading): ProfileReadOutcome {
        return try {
            val key = when (val stored = keys.storedKey()) {
                is StoredKey.Present -> stored.key
                StoredKey.Missing -> return ProfileReadOutcome.Failed(GeminiProblem.NoKey)
                StoredKey.Unreadable -> return ProfileReadOutcome.Failed(GeminiProblem.KeyUnreadable)
            }
            if (!cap.tryUse()) return ProfileReadOutcome.Failed(GeminiProblem.DailyLimitReached(cap.status().limit))
            val body = screenshotsRequestBody(reading, ProfilePrompt.systemInstruction, ProfilePrompt.REQUEST, ProfilePrompt.schema)
            when (val result = http.generateContent(key, body, SCREENSHOT_CALL_TIMEOUT_SECONDS)) {
                is CallResult.Answered -> readDetails(result.body, reading.screenshots.size)
                is CallResult.Failed -> ProfileReadOutcome.Failed(result.failure.toProblem())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            ProfileReadOutcome.Failed(GeminiProblem.Unavailable)
        }
    }

    override suspend fun ratePhotos(request: PhotoRatingRequest): PhotoRatingOutcome {
        return try {
            val key = when (val stored = keys.storedKey()) {
                is StoredKey.Present -> stored.key
                StoredKey.Missing -> return PhotoRatingOutcome.Failed(GeminiProblem.NoKey)
                StoredKey.Unreadable -> return PhotoRatingOutcome.Failed(GeminiProblem.KeyUnreadable)
            }
            if (!cap.tryUse()) return PhotoRatingOutcome.Failed(GeminiProblem.DailyLimitReached(cap.status().limit))
            val encoder = Base64.getEncoder()
            val parts = request.photos.flatMapIndexed { index, photo ->
                listOf(
                    textPart(PhotoRatingPrompt.label(index, request.photos.size, photo.category)),
                    PartDto(inlineData = InlineDataDto(photo.picture.mimeType, encoder.encodeToString(photo.picture.bytes))),
                )
            } + textPart(PhotoRatingPrompt.REQUEST)
            val body = picturesRequestBody(parts, PhotoRatingPrompt.systemInstruction, PhotoRatingPrompt.schema)
            when (val result = http.generateContent(key, body, SCREENSHOT_CALL_TIMEOUT_SECONDS)) {
                is CallResult.Answered -> readRatings(result.body, request.photos)
                is CallResult.Failed -> PhotoRatingOutcome.Failed(result.failure.toProblem())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            PhotoRatingOutcome.Failed(GeminiProblem.Unavailable)
        }
    }

    override suspend fun sortSenders(request: PreparedSortRequest): SenderSortOutcome {
        return try {
            val key = when (val stored = keys.storedKey()) {
                is StoredKey.Present -> stored.key
                StoredKey.Missing -> return SenderSortOutcome.Failed(GeminiProblem.NoKey)
                StoredKey.Unreadable -> return SenderSortOutcome.Failed(GeminiProblem.KeyUnreadable)
            }
            if (!cap.tryUse()) return SenderSortOutcome.Failed(GeminiProblem.DailyLimitReached(cap.status().limit))
            val masker = Masker(request.names, request.ownNames)
            val masked = request.lines.map { it.copy(text = masker.mask(it.text), author = it.author?.let(masker::mask)) }
            val prompt = SortPrompt.build(masked, nonce(), hasOwnNames = request.ownNames.isNotEmpty())
            when (val result = http.generateContent(key, sortRequestBody(prompt))) {
                is CallResult.Answered -> readSenders(result.body, request)
                is CallResult.Failed -> SenderSortOutcome.Failed(result.failure.toProblem())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            SenderSortOutcome.Failed(GeminiProblem.Unavailable)
        }
    }

    override suspend fun suggestProfileWording(request: ProfileWritingRequest): ProfileWritingOutcome {
        return try {
            val key = when (val stored = keys.storedKey()) {
                is StoredKey.Present -> stored.key
                StoredKey.Missing -> return ProfileWritingOutcome.Failed(GeminiProblem.NoKey)
                StoredKey.Unreadable -> return ProfileWritingOutcome.Failed(GeminiProblem.KeyUnreadable)
            }
            if (!cap.tryUse()) return ProfileWritingOutcome.Failed(GeminiProblem.DailyLimitReached(cap.status().limit))
            val masker = Masker(request.namesToHide)
            val prompt = ProfileWritingPrompt.build(
                kind = request.kind,
                maskedDraft = masker.mask(request.draft),
                maskedPromptQuestion = request.promptQuestion?.let(masker::mask),
                appName = request.appName,
                characterLimit = request.characterLimit,
                nonce = nonce(),
            )
            when (val result = http.generateContent(key, profileWritingRequestBody(prompt))) {
                is CallResult.Answered -> readProfileWriting(result.body, masker)
                is CallResult.Failed -> ProfileWritingOutcome.Failed(result.failure.toProblem())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            ProfileWritingOutcome.Failed(GeminiProblem.Unavailable)
        }
    }

    override suspend fun makeDateIdeas(request: DateIdeaRequest): DateIdeaOutcome {
        return try {
            val key = when (val stored = keys.storedKey()) {
                is StoredKey.Present -> stored.key
                StoredKey.Missing -> return DateIdeaOutcome.Failed(GeminiProblem.NoKey)
                StoredKey.Unreadable -> return DateIdeaOutcome.Failed(GeminiProblem.KeyUnreadable)
            }
            if (!cap.tryUse()) return DateIdeaOutcome.Failed(GeminiProblem.DailyLimitReached(cap.status().limit))
            val masker = Masker(request.names)
            val prompt = DateIdeaPrompt.build(
                details = request.details.map { it.copy(text = masker.mask(it.text)) },
                wishes = request.wishes,
                seen = request.seen.map(masker::mask),
                nonce = nonce(),
                aboutHim = request.aboutHim.map { AboutNote(masker.mask(it.text), it.topic?.let(masker::mask)) },
            )
            when (val result = http.generateContent(key, profileWritingRequestBody(prompt, DateIdeaPrompt.schema))) {
                is CallResult.Answered -> readDateIdeas(result.body, masker)
                is CallResult.Failed -> DateIdeaOutcome.Failed(result.failure.toProblem())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            DateIdeaOutcome.Failed(GeminiProblem.Unavailable)
        }
    }

    override suspend fun cleanBackground(photo: ChatImage): BackgroundOutcome {
        return try {
            val key = when (val stored = keys.storedKey()) {
                is StoredKey.Present -> stored.key
                StoredKey.Missing -> return BackgroundOutcome.Failed(GeminiProblem.NoKey)
                StoredKey.Unreadable -> return BackgroundOutcome.Failed(GeminiProblem.KeyUnreadable)
            }
            if (!cap.tryUse()) return BackgroundOutcome.Failed(GeminiProblem.DailyLimitReached(cap.status().limit))
            when (val result = http.editPicture(key, BackgroundPrompt.request(config.imageModel, photo))) {
                is CallResult.Answered -> BackgroundPrompt.read(result.body)?.let { BackgroundOutcome.Cleaned(it) }
                    ?: BackgroundOutcome.Failed(GeminiProblem.Unavailable)
                is CallResult.Failed -> BackgroundOutcome.Failed(result.failure.toProblem())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            BackgroundOutcome.Failed(GeminiProblem.Unavailable)
        }
    }

    override suspend fun testKey(): KeyTestResult {
        return try {
            val key = when (val stored = keys.storedKey()) {
                is StoredKey.Present -> stored.key
                StoredKey.Missing -> return KeyTestResult.NoKey
                StoredKey.Unreadable -> return KeyTestResult.KeyUnreadable
            }
            if (!cap.tryUse()) return KeyTestResult.DailyLimitReached(cap.status().limit)
            when (val result = http.generateContent(key, keyTestRequestBody())) {
                // Any answer means Gemini accepted the key and the request's shape.
                is CallResult.Answered -> KeyTestResult.Works
                is CallResult.Failed -> result.failure.toKeyTestResult()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            KeyTestResult.Unavailable
        }
    }

    private fun suggestionsRequestBody(prompt: ModelPrompt): String = GeminiJson.encodeToString(
        GenerateContentRequestDto.serializer(),
        GenerateContentRequestDto(
            systemInstruction = ContentDto(listOf(textPart(prompt.systemInstruction))),
            contents = listOf(ContentDto(listOf(textPart(prompt.conversation)), role = "user")),
            generationConfig = GenerationConfigDto(
                // Thinking counts too, so a rewrite gets more room.
                maxOutputTokens = if (prompt.isRewrite) config.readMaxOutputTokens else config.maxOutputTokens,
                thinkingConfig = ThinkingConfigDto(if (prompt.isRewrite) config.rewriteThinkingLevel else config.thinkingLevel),
                responseFormat = ResponseFormatDto(
                    TextFormatDto(JSON_MIME_TYPE, ReplyPrompt.suggestionsSchema(prompt.count, prompt.includeLearnedFacts, prompt.isRewrite)),
                ),
            ),
            store = false,
        ),
    )

    /**
     * Every picture inline (base64, with its type), each after a label saying which screenshot it
     * is, then the request in words. Pictures are JPEGs made on the phone, so they carry no metadata.
     */
    private fun screenshotsRequestBody(reading: ScreenshotReading, rules: String, request: String, schema: JsonObject): String {
        val parts = ArrayList<PartDto>()
        val encoder = Base64.getEncoder()
        reading.screenshots.forEachIndexed { index, pictures ->
            pictures.forEachIndexed { part, picture ->
                parts += textPart(ScreenshotPrompt.label(index, reading.screenshots.size, part, pictures.size))
                parts += PartDto(inlineData = InlineDataDto(picture.mimeType, encoder.encodeToString(picture.bytes)))
            }
        }
        parts += textPart(request)
        return picturesRequestBody(parts, rules, schema)
    }

    /** One request holding pictures: [parts] are the pictures with their labels, then the request in words. */
    private fun picturesRequestBody(parts: List<PartDto>, rules: String, schema: JsonObject): String =
        GeminiJson.encodeToString(
            GenerateContentRequestDto.serializer(),
            GenerateContentRequestDto(
                systemInstruction = ContentDto(listOf(textPart(rules))),
                contents = listOf(ContentDto(parts, role = "user")),
                generationConfig = GenerationConfigDto(
                    maxOutputTokens = config.readMaxOutputTokens,
                    thinkingConfig = ThinkingConfigDto(config.thinkingLevel),
                    responseFormat = ResponseFormatDto(TextFormatDto(JSON_MIME_TYPE, schema)),
                    mediaResolution = config.screenshotResolution,
                ),
                store = false,
            ),
        )

    /** Text only: the masked chat quoted as data. The rules ask for exactly one sender per message. */
    private fun sortRequestBody(prompt: ModelPrompt): String = GeminiJson.encodeToString(
        GenerateContentRequestDto.serializer(),
        GenerateContentRequestDto(
            systemInstruction = ContentDto(listOf(textPart(prompt.systemInstruction))),
            contents = listOf(ContentDto(listOf(textPart(prompt.conversation)), role = "user")),
            generationConfig = GenerationConfigDto(
                maxOutputTokens = config.maxOutputTokens,
                thinkingConfig = ThinkingConfigDto(config.thinkingLevel),
                responseFormat = ResponseFormatDto(
                    TextFormatDto(JSON_MIME_TYPE, SortPrompt.schema(prompt.allowsNonMessages)),
                ),
            ),
            store = false,
        ),
    )

    /** Text only: masked text quoted as JSON data. */
    private fun profileWritingRequestBody(
        prompt: ProfileWritingBuiltPrompt,
        schema: JsonObject = ProfileWritingPrompt.schema,
    ): String = GeminiJson.encodeToString(
        GenerateContentRequestDto.serializer(),
        GenerateContentRequestDto(
            systemInstruction = ContentDto(listOf(textPart(prompt.systemInstruction))),
            contents = listOf(ContentDto(listOf(textPart(prompt.userPayload)), role = "user")),
            generationConfig = GenerationConfigDto(
                maxOutputTokens = config.maxOutputTokens,
                thinkingConfig = ThinkingConfigDto(config.thinkingLevel),
                responseFormat = ResponseFormatDto(
                    TextFormatDto(JSON_MIME_TYPE, schema),
                ),
            ),
            store = false,
        ),
    )

    /** One tiny request in the same shape as a real one, so a pass means suggestions will work too. */
    private fun keyTestRequestBody(): String = GeminiJson.encodeToString(
        GenerateContentRequestDto.serializer(),
        GenerateContentRequestDto(
            contents = listOf(ContentDto(listOf(textPart("Answer with {\"ok\": true}.")), role = "user")),
            generationConfig = GenerationConfigDto(
                maxOutputTokens = KEY_TEST_MAX_OUTPUT_TOKENS,
                thinkingConfig = ThinkingConfigDto(config.thinkingLevel),
                responseFormat = ResponseFormatDto(TextFormatDto(JSON_MIME_TYPE, KEY_TEST_SCHEMA)),
            ),
            store = false,
        ),
    )

    private companion object {
        const val JSON_MIME_TYPE = "APPLICATION_JSON"

        val KEY_TEST_SCHEMA = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("ok") { put("type", "boolean") }
            }
            putJsonArray("required") { add("ok") }
        }
    }
}

/** What Gemini wrote in a successful answer, or why there's nothing to read. */
private sealed interface ModelAnswer {
    /** The text of every part that isn't the model's reasoning. [safetyStop]: a safety filter cut it short. */
    class Written(val text: String, val safetyStop: Boolean) : ModelAnswer {
        override fun toString(): String = "Written(${text.length} characters, safetyStop=$safetyStop)"
    }

    data object Blocked : ModelAnswer

    data object Unreadable : ModelAnswer
}

private fun modelAnswer(body: String): ModelAnswer {
    val answer = try {
        GeminiJson.decodeFromString(GenerateContentResponseDto.serializer(), body)
    } catch (malformed: IllegalArgumentException) {
        // kotlinx.serialization's SerializationException is an IllegalArgumentException.
        return ModelAnswer.Unreadable
    }
    if (answer.promptFeedback?.blockReason != null) return ModelAnswer.Blocked
    val candidate = answer.candidates.firstOrNull() ?: return ModelAnswer.Unreadable
    val text = candidate.content?.parts.orEmpty().filterNot { it.thought }.mapNotNull { it.text }.joinToString("")
    return ModelAnswer.Written(text, safetyStop = candidate.finishReason in SAFETY_STOPS)
}

/** Usable suggestions (and optional unconfirmed learned facts) from a successful answer, or what went wrong. */
private fun readSuggestions(body: String, masker: Masker, request: PreparedReplyRequest): ReplyOutcome {
    val answer = when (val read = modelAnswer(body)) {
        is ModelAnswer.Written -> read
        ModelAnswer.Blocked -> return ReplyOutcome.Blocked
        ModelAnswer.Unreadable -> return ReplyOutcome.Unavailable
    }
    val written = try {
        SuggestionsJson.decodeFromString(ModelSuggestionsDto.serializer(), answer.text)
    } catch (malformed: IllegalArgumentException) {
        return if (answer.safetyStop) ReplyOutcome.Blocked else ReplyOutcome.Unavailable
    }
    // The rules tell Gemini to write nothing when it shouldn't.
    if (written.suggestions.isEmpty()) return ReplyOutcome.Blocked
    val usable = usableSuggestions(written.suggestions, masker, request.count, request.maxSuggestionLength)
    if (usable.isEmpty()) return ReplyOutcome.Unavailable
    val learned = if (request.askForLearnedFacts) {
        usableLearnedFacts(written.learnedFacts, masker, request.profileFacts)
    } else {
        emptyList()
    }
    return ReplyOutcome.Suggestions(usable, learned)
}

/**
 * Learned facts from Gemini: unmasked, trimmed, checked against allowed categories and length
 * limits, with unresolved placeholders and duplicates of existing profile facts dropped.
 */
internal fun usableLearnedFacts(
    written: List<ModelLearnedFactDto>,
    masker: Masker,
    existingProfile: List<ProfileFact>,
): List<SuggestedFact> {
    val seen = existingProfile.map { it.text.trimForGateway().lowercase() }.toHashSet()
    val usable = ArrayList<SuggestedFact>()
    for (item in written) {
        val category = item.category.trimForGateway().lowercase()
        if (category !in ReplyLimits.ALLOWED_FACT_CATEGORIES) continue
        val text = masker.unmask(item.text).trimForGateway()
        if (text.isEmpty() || text.length > ReplyLimits.MAX_LEARNED_FACT_LENGTH || masker.hasUnresolvedPlaceholder(text)) {
            continue
        }
        val key = text.lowercase()
        if (!seen.add(key)) continue
        usable += SuggestedFact(category, text)
        if (usable.size == ReplyLimits.MAX_LEARNED_FACTS) break
    }
    return usable
}

/**
 * The messages read from screenshots, parsed strictly: anything outside the schema, or a sender
 * other than "me" or "them", makes the whole answer unusable. Messages are trimmed, empty ones
 * dropped, repeated runs left by overlapping screenshots removed, and the latest
 * [ChatReadLimits.MAX_READ_MESSAGES] kept.
 */
private fun readMessages(body: String): ChatReadOutcome {
    val answer = when (val read = modelAnswer(body)) {
        is ModelAnswer.Written -> read
        ModelAnswer.Blocked -> return ChatReadOutcome.Failed(GeminiProblem.Blocked)
        ModelAnswer.Unreadable -> return ChatReadOutcome.Failed(GeminiProblem.Unavailable)
    }
    val written = try {
        SuggestionsJson.decodeFromString(ModelMessagesDto.serializer(), answer.text)
    } catch (malformed: IllegalArgumentException) {
        return ChatReadOutcome.Failed(if (answer.safetyStop) GeminiProblem.Blocked else GeminiProblem.Unavailable)
    }
    val messages = ArrayList<ConversationMessage>(written.messages.size)
    for (item in written.messages) {
        val speaker = speakerFromWire(item.sender) ?: return ChatReadOutcome.Failed(GeminiProblem.Unavailable)
        val text = item.text.trimForGateway()
        if (text.isNotEmpty()) messages += ConversationMessage(speaker, text)
    }
    val merged = dropRepeatedRuns(messages).takeLast(ChatReadLimits.MAX_READ_MESSAGES)
    return if (merged.isEmpty()) ChatReadOutcome.NothingFound else ChatReadOutcome.Read(merged, personFrom(written.person))
}

/**
 * The details read from [screenshots] pictures of a profile, parsed strictly: an unknown kind makes
 * the whole answer unusable. Blank or overlong details, and ones that name a picture that wasn't
 * sent, are dropped, because the owner couldn't check them against their picture.
 */
private fun readDetails(body: String, screenshots: Int): ProfileReadOutcome {
    val answer = when (val read = modelAnswer(body)) {
        is ModelAnswer.Written -> read
        ModelAnswer.Blocked -> return ProfileReadOutcome.Failed(GeminiProblem.Blocked)
        ModelAnswer.Unreadable -> return ProfileReadOutcome.Failed(GeminiProblem.Unavailable)
    }
    val written = try {
        SuggestionsJson.decodeFromString(ModelProfileDto.serializer(), answer.text)
    } catch (malformed: IllegalArgumentException) {
        return ProfileReadOutcome.Failed(if (answer.safetyStop) GeminiProblem.Blocked else GeminiProblem.Unavailable)
    }
    val details = ArrayList<ProfileDetail>()
    for (item in written.details) {
        val kind = ProfileDetailKind.entries.firstOrNull { it.wireName == item.kind }
            ?: return ProfileReadOutcome.Failed(GeminiProblem.Unavailable)
        val text = item.text.trimForGateway()
        if (text.isEmpty() || text.length > MAX_PROFILE_DETAIL_LENGTH || item.screenshot !in 1..screenshots) continue
        details += ProfileDetail(kind, text, item.screenshot - 1, item.platform?.trimForGateway()?.takeIf { it.isNotEmpty() })
    }
    return if (details.isEmpty()) ProfileReadOutcome.NothingFound else ProfileReadOutcome.Read(details)
}

/** The ratings of [photos], or what went wrong. */
private fun readRatings(body: String, photos: List<PhotoToRate>): PhotoRatingOutcome {
    val answer = when (val read = modelAnswer(body)) {
        is ModelAnswer.Written -> read
        ModelAnswer.Blocked -> return PhotoRatingOutcome.Failed(GeminiProblem.Blocked)
        ModelAnswer.Unreadable -> return PhotoRatingOutcome.Failed(GeminiProblem.Unavailable)
    }
    val ratings = PhotoRatingPrompt.read(answer.text, photos)
        ?: return PhotoRatingOutcome.Failed(if (answer.safetyStop) GeminiProblem.Blocked else GeminiProblem.Unavailable)
    return PhotoRatingOutcome.Rated(ratings)
}

private fun readDateIdeas(body: String, masker: Masker): DateIdeaOutcome {
    val answer = when (val read = modelAnswer(body)) {
        is ModelAnswer.Written -> read
        ModelAnswer.Blocked -> return DateIdeaOutcome.Failed(GeminiProblem.Blocked)
        ModelAnswer.Unreadable -> return DateIdeaOutcome.Failed(GeminiProblem.Unavailable)
    }
    return DateIdeaPrompt.read(answer.text, masker)?.let { DateIdeaOutcome.Suggested(it) }
        ?: DateIdeaOutcome.Failed(if (answer.safetyStop) GeminiProblem.Blocked else GeminiProblem.Unavailable)
}

/** Profile wording options and/or clarifying questions, parsed strictly and unmasked. */
private fun readProfileWriting(body: String, masker: Masker): ProfileWritingOutcome {
    val answer = when (val read = modelAnswer(body)) {
        is ModelAnswer.Written -> read
        ModelAnswer.Blocked -> return ProfileWritingOutcome.Failed(GeminiProblem.Blocked)
        ModelAnswer.Unreadable -> return ProfileWritingOutcome.Failed(GeminiProblem.Unavailable)
    }
    return ProfileWritingPrompt.read(answer.text, masker)
        ?: ProfileWritingOutcome.Failed(if (answer.safetyStop) GeminiProblem.Blocked else GeminiProblem.Unavailable)
}

/**
 * Who sent each message, parsed strictly: exactly one "me" or "them" per message, or, when lines read
 * from the screen have no sender yet, "name" or "other" (issue #61). Anything else makes the whole
 * answer unusable. Senders that were already known stay as they were, whatever Gemini wrote for them.
 */
private fun readSenders(body: String, request: PreparedSortRequest): SenderSortOutcome {
    val answer = when (val read = modelAnswer(body)) {
        is ModelAnswer.Written -> read
        ModelAnswer.Blocked -> return SenderSortOutcome.Failed(GeminiProblem.Blocked)
        ModelAnswer.Unreadable -> return SenderSortOutcome.Failed(GeminiProblem.Unavailable)
    }
    val written = try {
        SuggestionsJson.decodeFromString(ModelSendersDto.serializer(), answer.text)
    } catch (malformed: IllegalArgumentException) {
        return SenderSortOutcome.Failed(if (answer.safetyStop) GeminiProblem.Blocked else GeminiProblem.Unavailable)
    }
    if (written.senders.size != request.lines.size) return SenderSortOutcome.Failed(GeminiProblem.Unavailable)
    val allowed = request.mayHoldNonMessages
    val speakers = ArrayList<Speaker?>(request.lines.size)
    val names = HashSet<Int>()
    request.lines.forEachIndexed { index, line ->
        val wire = written.senders[index]
        val speaker = speakerFromWire(wire)
        if (speaker == null && !(allowed && (wire == NAME_LINE || wire == NOT_A_MESSAGE))) {
            return SenderSortOutcome.Failed(GeminiProblem.Unavailable)
        }
        speakers += line.speaker ?: speaker
        // Only a line read from the screen can be a username or the page's own text; typed text stays.
        if (line.speaker == null && line.fromScreen && wire == NAME_LINE) names += index
    }
    return SenderSortOutcome.Sorted(speakers, names)
}

/**
 * The gateway's response validation (backend/src/routes/replies.ts): put the real values back,
 * trim, and drop any suggestion that's empty, too long, or still holds a placeholder (the model
 * invented or broke one). An explanation that's empty or too long is dropped on its own.
 */
internal fun usableSuggestions(
    written: List<ModelSuggestionDto>,
    masker: Masker,
    count: Int,
    maxLength: Int = ReplyLimits.MAX_SUGGESTION_LENGTH,
): List<ReplySuggestion> {
    val usable = ArrayList<ReplySuggestion>()
    for (item in written) {
        val text = masker.unmask(item.text).trimForGateway()
        val why = item.why?.let { masker.unmask(it).trimForGateway() }.orEmpty()
        if (text.isEmpty() ||
            text.length > maxLength ||
            masker.hasUnresolvedPlaceholder(text) ||
            masker.hasUnresolvedPlaceholder(why)
        ) {
            continue
        }
        val kind = RewriteKind.entries.firstOrNull { it.wireName == item.kind }
        usable += ReplySuggestion(text, why.takeIf { it.isNotEmpty() && it.length <= ReplyLimits.MAX_WHY_LENGTH }, kind)
        if (usable.size == count) break
    }
    return usable
}

private fun GeminiFailure.toReplyOutcome(): ReplyOutcome = when (this) {
    GeminiFailure.KEY_REJECTED -> ReplyOutcome.KeyRejected
    GeminiFailure.QUOTA_EXHAUSTED -> ReplyOutcome.QuotaExhausted
    GeminiFailure.NEEDS_UPDATE -> ReplyOutcome.NeedsUpdate
    GeminiFailure.NO_CONNECTION -> ReplyOutcome.NoConnection
    GeminiFailure.UNAVAILABLE -> ReplyOutcome.Unavailable
}

private fun GeminiFailure.toProblem(): GeminiProblem = when (this) {
    GeminiFailure.KEY_REJECTED -> GeminiProblem.KeyRejected
    GeminiFailure.QUOTA_EXHAUSTED -> GeminiProblem.QuotaExhausted
    GeminiFailure.NEEDS_UPDATE -> GeminiProblem.NeedsUpdate
    GeminiFailure.NO_CONNECTION -> GeminiProblem.NoConnection
    GeminiFailure.UNAVAILABLE -> GeminiProblem.Unavailable
}

private fun GeminiFailure.toKeyTestResult(): KeyTestResult = when (this) {
    GeminiFailure.KEY_REJECTED -> KeyTestResult.KeyRejected
    GeminiFailure.QUOTA_EXHAUSTED -> KeyTestResult.QuotaExhausted
    GeminiFailure.NEEDS_UPDATE -> KeyTestResult.NeedsUpdate
    GeminiFailure.NO_CONNECTION -> KeyTestResult.NoConnection
    GeminiFailure.UNAVAILABLE -> KeyTestResult.Unavailable
}
