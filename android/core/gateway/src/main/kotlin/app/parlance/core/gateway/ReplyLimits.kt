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

    /** Characters of the owner's writing style summary (issue #142), and of a topic to bring up (issue #166). */
    const val MAX_WRITING_STYLE_LENGTH = 600

    /** What the owner has noted about himself, all of it with every request (About you). */
    const val MAX_ABOUT_NOTES = 80
    const val MAX_ABOUT_NOTE_LENGTH = 300
    const val MAX_ABOUT_TOPIC_LENGTH = 40
    const val MAX_ABOUT_BYTES = 12 * 1024

    /** Characters of a tone in the owner's own words. */
    const val MAX_CUSTOM_TONE_LENGTH = 100

    /** Times he's free, for making plans. */
    const val MAX_FREE_TIMES = 8

    /** Ideas he's already seen that go along, so new ones are different. */
    const val MAX_SEEN_IDEAS = 5

    /** Confirmed profile details sent to Gemini as context for one person (issue #62). */
    const val MAX_PROFILE_FACTS = 40
    const val MAX_PROFILE_FACT_LENGTH = 300
    const val MAX_PROFILE_BYTES = 16 * 1024

    /** New details Gemini may suggest saving after a chat (issue #62). Stored unconfirmed. */
    const val MAX_LEARNED_FACTS = 5
    const val MAX_LEARNED_FACT_LENGTH = 200

    /** Stored FactCategory keys accepted for profile context and learned suggestions. */
    val ALLOWED_FACT_CATEGORIES: Set<String> = setOf(
        "note",
        "nickname",
        "birthday",
        "favorite",
        "favorite_color",
        "favorite_food",
        "interest",
        "hobby",
        "activity",
        "date_idea",
        "event",
        "preference",
        "goal",
        "other",
    )
}
