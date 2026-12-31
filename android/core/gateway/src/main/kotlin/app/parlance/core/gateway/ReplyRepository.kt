package app.parlance.core.gateway

/** How the owner writes, for reply ideas that sound like him (issue #142). */
fun interface WritingStyle {
    /** A short plain-English summary of his chosen style, never his messages. Null when there's none or it's paused. */
    suspend fun guidance(): String?
}

/** Who the owner is, in his own notes (About you), so ideas can say true things about him. */
fun interface AboutUser {
    /** The notes he lets Parlance use. Empty when there are none or he turned them off. */
    suspend fun notes(): List<AboutNote>

    /** He hasn't noted anything yet, which isn't the same as turning his notes off. */
    suspend fun isUnknown(): Boolean = notes().isEmpty()
}

/** Gets reply suggestions for a conversation. */
interface ReplyRepository {
    /**
     * Asks for suggestions. Problems come back as [ReplyOutcome] values rather than exceptions
     * (cancellation aside), and nothing about the conversation is ever logged or stored.
     */
    suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome
}
