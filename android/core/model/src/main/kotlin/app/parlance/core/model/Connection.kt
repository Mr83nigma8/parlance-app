package app.parlance.core.model

import java.time.Instant

/**
 * A person the user talks to: a Connection. [toString] shows only the ID, so nothing about the
 * person can reach a log.
 */
data class Connection(
    val id: ConnectionId,
    /** Personal text: the name the user knows this person by. */
    val displayName: String,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    override fun toString(): String = "Connection(id=${id.value})"

    companion object {
        const val MAX_NAME_LENGTH = 100
    }
}
