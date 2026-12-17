package app.parlance.core.model

import java.time.Instant

/**
 * One conversation with a Connection: where and when it happened, plus the user's own note.
 * The other person's messages are never stored word for word (docs/DECISIONS.md, 2026-11-28).
 * [toString] shows only IDs.
 */
data class ConversationSession(
    val id: SessionId,
    val connectionId: ConnectionId,
    /** The app it happened in, or null for one in person. */
    val channel: Channel?,
    val startedAt: Instant,
    val endedAt: Instant?,
    /** Personal text: the user's own note about the conversation. */
    val note: String?,
) {
    override fun toString(): String =
        "ConversationSession(id=${id.value}, connectionId=${connectionId.value})"

    companion object {
        const val MAX_NOTE_LENGTH = 2_000
    }
}
