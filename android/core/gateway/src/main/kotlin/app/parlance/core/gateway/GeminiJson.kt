package app.parlance.core.gateway

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * JSON for talking to Gemini. Unknown fields in its answers are ignored, because Google adds
 * fields over time, and empty optional fields are left out of requests.
 */
internal val GeminiJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/**
 * JSON for the suggestions Gemini writes. Strict: anything outside the response schema, such as an
 * extra field or text around the JSON, makes the whole answer unusable.
 */
internal val SuggestionsJson: Json = Json { ignoreUnknownKeys = false }

/**
 * One message as it's quoted to Gemini, the way the gateway quoted it. [author], the username shown
 * with a message read from the screen (issue #61), is left out when there's none.
 */
@Serializable
internal class MessageDto(val from: String, val text: String, val author: String? = null)

// The body of models.generateContent (https://ai.google.dev/api/generate-content).

@Serializable
internal class GenerateContentRequestDto(
    val contents: List<ContentDto>,
    val generationConfig: GenerationConfigDto,
    /**
     * False on every request: Google must not keep it in the project's AI Studio logs, which new
     * paid-tier projects do by default since October 2026. No default value, so it's always sent.
     */
    val store: Boolean,
    val systemInstruction: ContentDto? = null,
)

@Serializable
internal class ContentDto(val parts: List<PartDto>, val role: String? = null)

/** A part of a request: text, or a picture sent inline as base64 (issue #51). Exactly one is set. */
@Serializable
internal class PartDto(val text: String? = null, val inlineData: InlineDataDto? = null) {
    override fun toString(): String = if (inlineData != null) "PartDto(picture)" else "PartDto(${text?.length} characters)"
}

/** A picture's bytes, base64-encoded, and its type, such as image/jpeg. */
@Serializable
internal class InlineDataDto(val mimeType: String, val data: String) {
    override fun toString(): String = "InlineDataDto($mimeType, ${data.length} characters)"
}

internal fun textPart(text: String): PartDto = PartDto(text = text)

@Serializable
internal class GenerationConfigDto(
    val maxOutputTokens: Int,
    val thinkingConfig: ThinkingConfigDto,
    val responseFormat: ResponseFormatDto,
    /** How much detail Gemini takes from pictures, which sets their token count. Left out without pictures. */
    val mediaResolution: String? = null,
)

@Serializable
internal class ThinkingConfigDto(val thinkingLevel: String)

/** Structured output: the answer is JSON that matches [TextFormatDto.schema] (a JSON Schema). */
@Serializable
internal class ResponseFormatDto(val text: TextFormatDto)

@Serializable
internal class TextFormatDto(val mimeType: String, val schema: JsonObject)

// Gemini's answer. Only what Parlance reads is declared.

@Serializable
internal class GenerateContentResponseDto(
    val candidates: List<CandidateDto> = emptyList(),
    val promptFeedback: PromptFeedbackDto? = null,
)

@Serializable
internal class CandidateDto(val content: CandidateContentDto? = null, val finishReason: String? = null)

@Serializable
internal class CandidateContentDto(val parts: List<ResponsePartDto> = emptyList())

/** A part of the answer. Parts marked [thought] are the model's reasoning, not its answer. */
@Serializable
internal class ResponsePartDto(val text: String? = null, val thought: Boolean = false)

@Serializable
internal class PromptFeedbackDto(val blockReason: String? = null)

/** An error answer (google.rpc.Status). Its message is never read: only codes decide what happens. */
@Serializable
internal class ErrorResponseDto(val error: ErrorStatusDto? = null)

@Serializable
internal class ErrorStatusDto(val status: String? = null, val details: List<JsonObject> = emptyList())

// What the model writes, as the response schema asks.

@Serializable
internal class ProfileFactDto(val category: String, val text: String)

@Serializable
internal class ModelSuggestionsDto(
    val suggestions: List<ModelSuggestionDto>,
    val learnedFacts: List<ModelLearnedFactDto> = emptyList(),
)

/** Something the owner noted about himself, as it's quoted to Gemini. */
@Serializable
internal class AboutNoteDto(val text: String, val about: String? = null)

@Serializable
internal class ModelSuggestionDto(val text: String, val why: String? = null, val kind: String? = null)

@Serializable
internal class ModelLearnedFactDto(val category: String, val text: String)

/** The messages Gemini read from screenshots, oldest first. */
@Serializable
internal class ModelMessagesDto(val messages: List<ModelMessageDto>, val person: String? = null)

@Serializable
internal class ModelMessageDto(val sender: String, val text: String)

/** The details Gemini read from screenshots of one person's profile (issue #118). */
@Serializable
internal class ModelProfileDto(val details: List<ModelProfileDetailDto>)

@Serializable
internal class ModelProfileDetailDto(val kind: String, val text: String, val screenshot: Int, val platform: String? = null)

/** Who sent each quoted message, in the same order. */
@Serializable
internal class ModelSendersDto(val senders: List<String>)
