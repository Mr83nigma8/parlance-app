package app.parlance.core.vault

import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLinkId
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactId
import app.parlance.core.model.SessionId

/**
 * A change the vault makes only after the user confirms it. Show it to the user, and call the
 * matching confirm function only from their tap. A proposal works once, expires after 10 minutes,
 * and is refused if a Connection it involves changed in the meantime. Only the vault can make
 * one, and [toString] shows only IDs.
 */
sealed class Proposal(internal val token: String)

/** Link [handle] in [channel] to [connectionId]. */
class LinkProposal internal constructor(
    token: String,
    val connectionId: ConnectionId,
    val channel: Channel,
    /** Personal text: the handle, as it will be stored. */
    val handle: String,
) : Proposal(token) {
    override fun toString(): String = "LinkProposal(connectionId=${connectionId.value})"
}

/** Move everything from [sourceId] into [targetId], then delete [sourceId]. */
class MergeProposal internal constructor(
    token: String,
    val sourceId: ConnectionId,
    val targetId: ConnectionId,
    /** Personal text, for the confirmation screen. */
    val sourceName: String,
    /** Personal text, for the confirmation screen. */
    val targetName: String,
    val factCount: Int,
    val linkCount: Int,
    val sessionCount: Int,
) : Proposal(token) {
    override fun toString(): String = "MergeProposal(sourceId=${sourceId.value}, targetId=${targetId.value})"
}

/** Move the chosen items from [sourceId] to a new Connection called [newDisplayName]. */
class SplitProposal internal constructor(
    token: String,
    val sourceId: ConnectionId,
    /** Personal text: the new Connection's name. */
    val newDisplayName: String,
    val factIds: Set<FactId>,
    val linkIds: Set<ChannelLinkId>,
    val sessionIds: Set<SessionId>,
) : Proposal(token) {
    override fun toString(): String = "SplitProposal(sourceId=${sourceId.value})"
}
