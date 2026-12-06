package app.parlance.core.gateway

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** JSON as the gateway speaks it. Unknown fields in its answers are ignored, so it can add some. */
internal val GatewayJson: Json = Json { ignoreUnknownKeys = true }

// Bodies of POST /v1/replies, mirroring backend/src/routes/schemas.ts. The gateway's request schema
// is strict, so requests carry exactly these fields.

@Serializable
internal class RepliesRequestDto(
    val conversation: ConversationDto,
    val goal: String,
    val tone: String,
    val count: Int,
)

@Serializable
internal class ConversationDto(val messages: List<MessageDto>)

@Serializable
internal class MessageDto(val from: String, val text: String)

@Serializable
internal class RepliesResponseDto(val suggestions: List<SuggestionDto>)

@Serializable
internal class SuggestionDto(val text: String, val why: String? = null)
