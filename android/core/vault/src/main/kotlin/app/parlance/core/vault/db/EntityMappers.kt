package app.parlance.core.vault.db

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
import app.parlance.core.vault.db.entity.ChannelLinkEntity
import app.parlance.core.vault.db.entity.ConnectionEntity
import app.parlance.core.vault.db.entity.FactEntity
import app.parlance.core.vault.db.entity.SessionEntity
import java.time.Instant

internal fun ConnectionEntity.toModel(): Connection = Connection(
    id = ConnectionId(id),
    displayName = displayName,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

internal fun ChannelLinkEntity.toModel(): ChannelLink = ChannelLink(
    id = ChannelLinkId(id),
    connectionId = ConnectionId(connectionId),
    channel = Channel(channel),
    handle = handle,
    confirmedAt = Instant.ofEpochMilli(confirmedAt),
)

/** An unknown provenance reads as inferred, the least trusted kind. */
internal fun FactEntity.toModel(): Fact = Fact(
    id = FactId(id),
    connectionId = ConnectionId(connectionId),
    category = FactCategory.fromKey(category) ?: FactCategory.OTHER,
    text = content,
    provenance = Provenance.fromKey(provenance) ?: Provenance.INFERRED,
    confirmed = confirmed,
    createdAt = Instant.ofEpochMilli(createdAt),
    updatedAt = Instant.ofEpochMilli(updatedAt),
)

internal fun SessionEntity.toModel(): ConversationSession = ConversationSession(
    id = SessionId(id),
    connectionId = ConnectionId(connectionId),
    channel = channel?.let { Channel(it) },
    startedAt = Instant.ofEpochMilli(startedAt),
    endedAt = endedAt?.let { Instant.ofEpochMilli(it) },
    note = note,
)
