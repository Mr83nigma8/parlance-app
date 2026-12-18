package app.parlance.core.gateway

/**
 * Limits on what Parlance sends to Gemini and accepts back. They come from the AI gateway's tested
 * rules (backend/src/routes/schemas.ts and backend/src/app.ts), which moved into the app when it
 * started calling Gemini directly. They keep each request's cost bounded.
 */
object ReplyLimits {
    /** Messages per request. */
    const val MAX_MESSAGES = 40

    /** Characters per message, counted in UTF-16 units after trimming, as the gateway counted them. */
    const val MAX_MESSAGE_LENGTH = 1000

    /** Suggestions per request. */
    const val MAX_SUGGESTIONS = 5

    /** The conversation as quoted to Gemini (a JSON list of messages, before masking), in bytes. */
    const val MAX_CONVERSATION_BYTES = 64 * 1024

    /** Names to hide per request, and characters per name. */
    const val MAX_NAMES = 10
    const val MAX_NAME_LENGTH = 60

    /** Characters in a usable suggestion, and in its explanation, after names are put back. */
    const val MAX_SUGGESTION_LENGTH = 500
    const val MAX_WHY_LENGTH = 280
}
