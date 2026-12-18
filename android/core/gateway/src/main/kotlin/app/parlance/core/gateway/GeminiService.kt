package app.parlance.core.gateway

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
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
 * Gets reply suggestions from Gemini, straight from the phone with the owner's key, and tests that
 * key. Make one per app: it keeps a connection pool.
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
 * request tells Google not to keep it in the project's AI Studio logs.
 */
class GeminiService internal constructor(
    private val config: GeminiConfig,
    private val keys: GeminiKeySource,
    private val cap: DailyRequestCap,
    clientFactory: () -> OkHttpClient,
    private val nonce: () -> String = ReplyPrompt::newNonce,
    pause: suspend (Long) -> Unit = { delay(it) },
) : ReplyRepository, GeminiKeyTester {

    private val http = GeminiHttp(config, clientFactory, pause)

    override suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome {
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
            )
            when (val result = http.generateContent(key, suggestionsRequestBody(prompt))) {
                is CallResult.Answered -> readSuggestions(result.body, masker, request.count)
                is CallResult.Failed -> result.failure.toReplyOutcome()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unexpected: Exception) {
            // Deliberately not logged: messages from lower layers could quote the request.
            ReplyOutcome.Unavailable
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
            systemInstruction = ContentDto(listOf(TextPartDto(prompt.systemInstruction))),
            contents = listOf(ContentDto(listOf(TextPartDto(prompt.conversation)), role = "user")),
            generationConfig = GenerationConfigDto(
                maxOutputTokens = config.maxOutputTokens,
                thinkingConfig = ThinkingConfigDto(config.thinkingLevel),
                responseFormat = ResponseFormatDto(TextFormatDto(JSON_MIME_TYPE, ReplyPrompt.suggestionsSchema(prompt.count))),
            ),
            store = false,
        ),
    )

    /** One tiny request in the same shape as a real one, so a pass means suggestions will work too. */
    private fun keyTestRequestBody(): String = GeminiJson.encodeToString(
        GenerateContentRequestDto.serializer(),
        GenerateContentRequestDto(
            contents = listOf(ContentDto(listOf(TextPartDto("Answer with {\"ok\": true}.")), role = "user")),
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

/** Usable suggestions from a successful answer, or what went wrong. */
private fun readSuggestions(body: String, masker: Masker, count: Int): ReplyOutcome {
    val answer = try {
        GeminiJson.decodeFromString(GenerateContentResponseDto.serializer(), body)
    } catch (malformed: IllegalArgumentException) {
        // kotlinx.serialization's SerializationException is an IllegalArgumentException.
        return ReplyOutcome.Unavailable
    }
    if (answer.promptFeedback?.blockReason != null) return ReplyOutcome.Blocked
    val candidate = answer.candidates.firstOrNull() ?: return ReplyOutcome.Unavailable
    val blocked = candidate.finishReason in SAFETY_STOPS
    // The answer is the text of every part that isn't the model's reasoning.
    val text = candidate.content?.parts.orEmpty().filterNot { it.thought }.mapNotNull { it.text }.joinToString("")
    val written = try {
        SuggestionsJson.decodeFromString(ModelSuggestionsDto.serializer(), text)
    } catch (malformed: IllegalArgumentException) {
        return if (blocked) ReplyOutcome.Blocked else ReplyOutcome.Unavailable
    }
    val usable = usableSuggestions(written.suggestions, masker, count)
    return if (usable.isEmpty()) ReplyOutcome.Unavailable else ReplyOutcome.Suggestions(usable)
}

/**
 * The gateway's response validation (backend/src/routes/replies.ts): put the real values back,
 * trim, and drop any suggestion that's empty, too long, or still holds a placeholder (the model
 * invented or broke one). An explanation that's empty or too long is dropped on its own.
 */
internal fun usableSuggestions(written: List<ModelSuggestionDto>, masker: Masker, count: Int): List<ReplySuggestion> {
    val usable = ArrayList<ReplySuggestion>()
    for (item in written) {
        val text = masker.unmask(item.text).trimForGateway()
        val why = item.why?.let { masker.unmask(it).trimForGateway() }.orEmpty()
        if (text.isEmpty() ||
            text.length > ReplyLimits.MAX_SUGGESTION_LENGTH ||
            masker.hasUnresolvedPlaceholder(text) ||
            masker.hasUnresolvedPlaceholder(why)
        ) {
            continue
        }
        usable += ReplySuggestion(text, why.takeIf { it.isNotEmpty() && it.length <= ReplyLimits.MAX_WHY_LENGTH })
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

private fun GeminiFailure.toKeyTestResult(): KeyTestResult = when (this) {
    GeminiFailure.KEY_REJECTED -> KeyTestResult.KeyRejected
    GeminiFailure.QUOTA_EXHAUSTED -> KeyTestResult.QuotaExhausted
    GeminiFailure.NEEDS_UPDATE -> KeyTestResult.NeedsUpdate
    GeminiFailure.NO_CONNECTION -> KeyTestResult.NoConnection
    GeminiFailure.UNAVAILABLE -> KeyTestResult.Unavailable
}
