package app.parlance.core.gateway

/** How the owner writes, for reply ideas that sound like him (issue #142). */
fun interface WritingStyle {
    /** A short plain-English summary of his chosen style, never his messages. Null when there's none or it's paused. */
    suspend fun guidance(): String?
}

/** Gets reply suggestions for a conversation. */
interface ReplyRepository {
    /**
     * Asks for suggestions. Problems come back as [ReplyOutcome] values rather than exceptions
     * (cancellation aside), and nothing about the conversation is ever logged or stored.
     */
    suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome
}
