package app.parlance.core.vault

import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ChannelLinkId
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.ConversationSession
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.FactId
import app.parlance.core.model.Provenance
import app.parlance.core.model.SessionId

/**
 * X Vault: Connections, stored encrypted on the phone, with wrong-person protection.
 *
 * Everything about one person is reached through [withConnection], which binds a request to one
 * Connection ID. Inside it, the vault refuses anything that would touch another Connection.
 * People are found only through links the user confirmed, never by name. Linking a handle,
 * merging two Connections and splitting one happen only through a proposal that the user sees
 * and then confirms.
 */
interface ConnectionVault {
    /** Saves a new Connection. [displayName] is trimmed and must be 1 to 100 characters. */
    suspend fun createConnection(displayName: String): Connection

    /** Every Connection, oldest first, so the user can choose one. */
    suspend fun connections(): List<Connection>

    /**
     * The Connection the user confirmed as the owner of [handle] in [channel], or null. Only an
     * exact, confirmed link counts: a similar handle or a matching name never does.
     */
    suspend fun findByChannel(channel: Channel, handle: String): ConnectionId?

    /**
     * Runs [block] with one Connection's data and nothing else. Inside [block], opening another
     * Connection or calling any other function here throws [CrossConnectionAccessException], and
     * the scope stops working once [block] returns.
     */
    suspend fun <T> withConnection(id: ConnectionId, block: suspend (ConnectionScope) -> T): T

    /** Deletes a Connection and everything stored with it. Returns false if it didn't exist. */
    suspend fun deleteConnection(id: ConnectionId): Boolean

    /** Proposes that [handle] in [channel] belongs to Connection [id]. Nothing changes until it's confirmed. */
    suspend fun proposeLink(id: ConnectionId, channel: Channel, handle: String): LinkProposal

    /** Saves the link the user confirmed. */
    suspend fun confirmLink(proposal: LinkProposal): ChannelLink

    /**
     * Proposes moving everything from [sourceId] into [targetId] and then deleting [sourceId].
     * Nothing changes until it's confirmed.
     */
    suspend fun proposeMerge(sourceId: ConnectionId, targetId: ConnectionId): MergeProposal

    /** Carries out the merge the user confirmed and returns the Connection that remains. */
    suspend fun confirmMerge(proposal: MergeProposal): Connection

    /**
     * Proposes moving the chosen facts, links and sessions from [sourceId] to a new Connection
     * called [newDisplayName]. Every chosen item must belong to [sourceId]. Nothing changes until
     * it's confirmed.
     */
    suspend fun proposeSplit(
        sourceId: ConnectionId,
        newDisplayName: String,
        facts: Set<FactId> = emptySet(),
        links: Set<ChannelLinkId> = emptySet(),
        sessions: Set<SessionId> = emptySet(),
    ): SplitProposal

    /** Carries out the split the user confirmed and returns the new Connection. */
    suspend fun confirmSplit(proposal: SplitProposal): Connection

    /** Forgets a proposal the user turned down. */
    fun cancel(proposal: Proposal)
}

/** One Connection's data, inside [ConnectionVault.withConnection]. Every read and write here uses [connectionId] only. */
interface ConnectionScope {
    val connectionId: ConnectionId

    suspend fun connection(): Connection

    suspend fun rename(displayName: String): Connection

    val facts: FactRepository

    val links: ChannelLinkRepository

    val sessions: SessionRepository
}

/** One Connection's facts and notes. IDs from another Connection match nothing here. */
interface FactRepository {
    suspend fun all(): List<Fact>

    /**
     * The facts assistance may use: confirmed ones only. Uncertain details (imported or
     * inferred, and not yet confirmed) are withheld until the user confirms them.
     */
    suspend fun forAssistance(): List<Fact>

    suspend fun get(id: FactId): Fact?

    /** Adds a fact. Facts the user entered are confirmed; imported and inferred ones are not. */
    suspend fun add(category: FactCategory, text: String, provenance: Provenance): Fact

    /** Replaces a fact's text with the user's correction, which makes it user-entered and confirmed. */
    suspend fun correct(id: FactId, text: String): Fact

    suspend fun confirm(id: FactId): Fact

    suspend fun delete(id: FactId)
}

/** One Connection's confirmed links. New links come from [ConnectionVault.proposeLink]. */
interface ChannelLinkRepository {
    suspend fun all(): List<ChannelLink>

    suspend fun unlink(id: ChannelLinkId)
}

/** One Connection's conversation sessions. */
interface SessionRepository {
    suspend fun all(): List<ConversationSession>

    suspend fun get(id: SessionId): ConversationSession?

    /** Starts a session in [channel], or in person when it's null. [note] is the user's own. */
    suspend fun start(channel: Channel?, note: String? = null): ConversationSession

    /** Ends a session; a null [note] keeps the note it had. */
    suspend fun end(id: SessionId, note: String? = null): ConversationSession

    suspend fun delete(id: SessionId)
}
