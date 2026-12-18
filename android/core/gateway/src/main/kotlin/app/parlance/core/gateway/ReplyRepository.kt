package app.parlance.core.gateway

/** Gets reply suggestions for a conversation. */
interface ReplyRepository {
    /**
     * Asks for suggestions. Problems come back as [ReplyOutcome] values rather than exceptions
     * (cancellation aside), and nothing about the conversation is ever logged or stored.
     */
    suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome
}
