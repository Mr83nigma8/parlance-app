package app.parlance.core.vault

import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** How long a proposal waits for the user's confirmation. */
internal val PROPOSAL_LIFETIME: Duration = Duration.ofMinutes(10)

/** What a confirmed proposal will do. Held in memory only, and never printed. */
internal sealed interface PendingChange {
    class Link(
        val connectionId: ConnectionId,
        val channel: Channel,
        val handle: String,
        val handleKey: String,
    ) : PendingChange

    class Merge(val sourceId: ConnectionId, val targetId: ConnectionId) : PendingChange

    class Split(
        val sourceId: ConnectionId,
        val newDisplayName: String,
        val factIds: List<String>,
        val linkIds: List<String>,
        val sessionIds: List<String>,
    ) : PendingChange
}

/**
 * A proposal waiting for confirmation, with the version of every Connection it involves at the
 * time it was made.
 */
internal class PendingProposal(
    val change: PendingChange,
    val versions: Map<ConnectionId, Long>,
    val expiresAt: Instant,
)

/** The proposals waiting for the user, by random single-use token. */
internal class ProposalRegistry(private val clock: Clock, private val lifetime: Duration) {
    private val random = SecureRandom()
    private val pending = HashMap<String, PendingProposal>()

    @Synchronized
    fun register(change: PendingChange, versions: Map<ConnectionId, Long>): String {
        val token = ByteArray(TOKEN_BYTES).also(random::nextBytes).toHex()
        pending[token] = PendingProposal(change, versions, clock.instant().plus(lifetime))
        return token
    }

    /** Removes and returns a proposal, so each one can be confirmed at most once. */
    @Synchronized
    fun take(token: String): PendingProposal {
        val proposal = pending.remove(token) ?: throw ProposalNotFoundException()
        if (clock.instant().isAfter(proposal.expiresAt)) throw ProposalExpiredException()
        return proposal
    }

    @Synchronized
    fun cancel(token: String) {
        pending.remove(token)
    }

    /** Drops every proposal that involves [id], for example once it's deleted. */
    @Synchronized
    fun forget(id: ConnectionId) {
        pending.values.removeAll { id in it.versions }
    }

    private fun ByteArray.toHex(): String = buildString(size * 2) {
        for (byte in this@toHex) {
            val value = byte.toInt() and 0xFF
            append(HEX_DIGITS[value ushr 4])
            append(HEX_DIGITS[value and 0x0F])
        }
    }

    private companion object {
        const val TOKEN_BYTES = 16
        const val HEX_DIGITS = "0123456789abcdef"
    }
}
