package app.parlance.core.common

/**
 * Learning from what he uses in Reply ideas, once he turns it on in Your style. Off, nothing is kept. On,
 * only counts and habits are kept, never a message.
 */
interface UseLearning {
    /** The tone of the ideas he uses most, or null until there's a clear favorite. */
    suspend fun favoriteTone(): String?

    /** He used an idea in this tone. The idea itself was written by Gemini, so nothing is learned from its words. */
    suspend fun ideaUsed(tone: String)

    /** He copied a message he wrote himself. */
    suspend fun ownMessageUsed(text: String)
}

/** Learns nothing. */
object NoUseLearning : UseLearning {
    override suspend fun favoriteTone(): String? = null
    override suspend fun ideaUsed(tone: String) = Unit
    override suspend fun ownMessageUsed(text: String) = Unit
}
