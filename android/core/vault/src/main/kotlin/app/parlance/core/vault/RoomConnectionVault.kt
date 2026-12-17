package app.parlance.core.vault

import androidx.room3.useWriterConnection
import androidx.room3.withWriteTransaction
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
import app.parlance.core.vault.db.VaultDatabase
import app.parlance.core.vault.db.entity.ChannelLinkEntity
import app.parlance.core.vault.db.entity.ConnectionEntity
import app.parlance.core.vault.db.entity.FactEntity
import app.parlance.core.vault.db.entity.SessionEntity
import app.parlance.core.vault.db.toModel
import java.time.Clock
import java.time.Duration
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The vault on Room. [openDatabase] runs once, on first use: on the phone it reads the key and
 * opens SQLCipher; JVM tests pass an unencrypted test database instead.
 */
internal class RoomConnectionVault(
    private val openDatabase: suspend () -> VaultDatabase,
    private val clock: Clock,
    proposalLifetime: Duration = PROPOSAL_LIFETIME,
) : ConnectionVault {

    private val openLock = Mutex()

    @Volatile
    private var database: VaultDatabase? = null

    private val proposals = ProposalRegistry(clock, proposalLifetime)

    private suspend fun db(): VaultDatabase =
        database ?: openLock.withLock { database ?: openDatabase().also { database = it } }

    override suspend fun createConnection(displayName: String): Connection {
        ensureNoScope()
        val now = clock.millis()
        val entity = ConnectionEntity(
            id = ConnectionId.random().value,
            displayName = cleanText(displayName, Connection.MAX_NAME_LENGTH),
            createdAt = now,
            updatedAt = now,
            version = 1,
        )
        write { db -> db.connectionDao().insert(entity) }
        return entity.toModel()
    }

    override suspend fun connections(): List<Connection> {
        ensureNoScope()
        return db().connectionDao().all().map { it.toModel() }
    }

    override suspend fun findByChannel(channel: Channel, handle: String): ConnectionId? {
        ensureNoScope()
        val key = ChannelLink.keyOf(handle)
        return db().channelLinkDao().find(channel.key, key)?.let { ConnectionId(it.connectionId) }
    }

    override suspend fun <T> withConnection(id: ConnectionId, block: suspend (ConnectionScope) -> T): T {
        val active = currentCoroutineContext()[ActiveConnection]
        if (active != null && active.id != id) throw CrossConnectionAccessException()
        if (db().connectionDao().version(id.value) == null) throw ConnectionNotFoundException()
        val scope = Scope(id)
        try {
            return withContext(ActiveConnection(id)) { block(scope) }
        } finally {
            scope.end()
        }
    }

    override suspend fun deleteConnection(id: ConnectionId): Boolean {
        ensureNoScope()
        val deleted = write { db ->
            // Each table is cleared explicitly rather than through foreign-key cascades, which a
            // connection pool can leave switched off.
            db.factDao().deleteAll(id.value)
            db.channelLinkDao().deleteAll(id.value)
            db.sessionDao().deleteAll(id.value)
            db.connectionDao().delete(id.value) > 0
        }
        proposals.forget(id)
        checkpoint()
        return deleted
    }

    override suspend fun proposeLink(id: ConnectionId, channel: Channel, handle: String): LinkProposal {
        ensureNoScope()
        val clean = handle.trim()
        val key = ChannelLink.keyOf(clean)
        val db = db()
        val version = db.connectionDao().version(id.value) ?: throw ConnectionNotFoundException()
        db.channelLinkDao().find(channel.key, key)?.let { existing ->
            if (existing.connectionId == id.value) throw ChannelAlreadyLinkedException()
            throw ChannelLinkedElsewhereException()
        }
        val token = proposals.register(PendingChange.Link(id, channel, clean, key), mapOf(id to version))
        return LinkProposal(token, id, channel, clean)
    }

    override suspend fun confirmLink(proposal: LinkProposal): ChannelLink {
        ensureNoScope()
        val pending = proposals.take(proposal.token)
        val change = pending.change as? PendingChange.Link ?: throw ProposalNotFoundException()
        val link = write { db ->
            requireUnchanged(db, pending.versions)
            if (db.channelLinkDao().find(change.channel.key, change.handleKey) != null) {
                throw ChannelLinkedElsewhereException()
            }
            val now = clock.millis()
            val entity = ChannelLinkEntity(
                id = ChannelLinkId.random().value,
                connectionId = change.connectionId.value,
                channel = change.channel.key,
                handle = change.handle,
                handleKey = change.handleKey,
                confirmedAt = now,
            )
            db.channelLinkDao().insert(entity)
            db.connectionDao().touch(change.connectionId.value, now)
            entity
        }
        return link.toModel()
    }

    override suspend fun proposeMerge(sourceId: ConnectionId, targetId: ConnectionId): MergeProposal {
        ensureNoScope()
        require(sourceId != targetId) { "A Connection can't be merged into itself." }
        val db = db()
        val source = db.connectionDao().get(sourceId.value) ?: throw ConnectionNotFoundException()
        val target = db.connectionDao().get(targetId.value) ?: throw ConnectionNotFoundException()
        val token = proposals.register(
            PendingChange.Merge(sourceId, targetId),
            mapOf(sourceId to source.version, targetId to target.version),
        )
        return MergeProposal(
            token = token,
            sourceId = sourceId,
            targetId = targetId,
            sourceName = source.displayName,
            targetName = target.displayName,
            factCount = db.factDao().count(sourceId.value),
            linkCount = db.channelLinkDao().count(sourceId.value),
            sessionCount = db.sessionDao().count(sourceId.value),
        )
    }

    override suspend fun confirmMerge(proposal: MergeProposal): Connection {
        ensureNoScope()
        val pending = proposals.take(proposal.token)
        val change = pending.change as? PendingChange.Merge ?: throw ProposalNotFoundException()
        val source = change.sourceId.value
        val target = change.targetId.value
        val merged = write { db ->
            requireUnchanged(db, pending.versions)
            db.factDao().moveAll(source, target)
            db.channelLinkDao().moveAll(source, target)
            db.sessionDao().moveAll(source, target)
            db.connectionDao().delete(source)
            db.connectionDao().touch(target, clock.millis())
            checkNotNull(db.connectionDao().get(target))
        }
        proposals.forget(change.sourceId)
        checkpoint()
        return merged.toModel()
    }

    override suspend fun proposeSplit(
        sourceId: ConnectionId,
        newDisplayName: String,
        facts: Set<FactId>,
        links: Set<ChannelLinkId>,
        sessions: Set<SessionId>,
    ): SplitProposal {
        ensureNoScope()
        val name = cleanText(newDisplayName, Connection.MAX_NAME_LENGTH)
        require(facts.isNotEmpty() || links.isNotEmpty() || sessions.isNotEmpty()) {
            "A split moves at least one item."
        }
        val factIds = facts.map { it.value }
        val linkIds = links.map { it.value }
        val sessionIds = sessions.map { it.value }
        val db = db()
        val source = sourceId.value
        val version = db.connectionDao().version(source) ?: throw ConnectionNotFoundException()
        val allBelongToSource =
            (factIds.isEmpty() || db.factDao().countAmong(source, factIds) == factIds.size) &&
                (linkIds.isEmpty() || db.channelLinkDao().countAmong(source, linkIds) == linkIds.size) &&
                (sessionIds.isEmpty() || db.sessionDao().countAmong(source, sessionIds) == sessionIds.size)
        if (!allBelongToSource) throw NotInThisConnectionException()
        val token = proposals.register(
            PendingChange.Split(sourceId, name, factIds, linkIds, sessionIds),
            mapOf(sourceId to version),
        )
        return SplitProposal(token, sourceId, name, facts, links, sessions)
    }

    override suspend fun confirmSplit(proposal: SplitProposal): Connection {
        ensureNoScope()
        val pending = proposals.take(proposal.token)
        val change = pending.change as? PendingChange.Split ?: throw ProposalNotFoundException()
        val source = change.sourceId.value
        val created = write { db ->
            requireUnchanged(db, pending.versions)
            val now = clock.millis()
            val entity = ConnectionEntity(
                id = ConnectionId.random().value,
                displayName = change.newDisplayName,
                createdAt = now,
                updatedAt = now,
                version = 1,
            )
            db.connectionDao().insert(entity)
            var moved = 0
            if (change.factIds.isNotEmpty()) moved += db.factDao().move(source, entity.id, change.factIds)
            if (change.linkIds.isNotEmpty()) moved += db.channelLinkDao().move(source, entity.id, change.linkIds)
            if (change.sessionIds.isNotEmpty()) moved += db.sessionDao().move(source, entity.id, change.sessionIds)
            if (moved != change.factIds.size + change.linkIds.size + change.sessionIds.size) {
                throw ProposalOutdatedException()
            }
            db.connectionDao().touch(source, now)
            entity
        }
        return created.toModel()
    }

    override fun cancel(proposal: Proposal) {
        proposals.cancel(proposal.token)
    }

    /** Closes the database. Only tests call this; in the app the vault lives as long as the process. */
    internal fun close() {
        database?.close()
        database = null
    }

    /**
     * Runs [block] in one write transaction. secure_delete makes SQLite overwrite deleted and
     * replaced text with zeros instead of leaving it in free space. It's set on the connection
     * doing the writing, since SQLite keeps the setting per connection.
     */
    private suspend fun <T : Any> write(block: suspend (VaultDatabase) -> T): T {
        val db = db()
        return db.withWriteTransaction {
            usePrepared("PRAGMA secure_delete = ON") { it.step() }
            block(db)
        }
    }

    /**
     * Moves everything in the write-ahead log into the database file and empties the log, so
     * deleted rows don't linger in the log. Best effort: SQLite also does this on its own.
     */
    private suspend fun checkpoint() {
        try {
            db().useWriterConnection { connection ->
                connection.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { it.step() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ignored: Exception) {
            // Nothing to report: the deletion itself has already been committed.
        }
    }

    private suspend fun requireUnchanged(db: VaultDatabase, versions: Map<ConnectionId, Long>) {
        for ((id, version) in versions) {
            if (db.connectionDao().version(id.value) != version) throw ProposalOutdatedException()
        }
    }

    /** Vault-wide functions touch more than one Connection, so they're refused inside a scope. */
    private suspend fun ensureNoScope() {
        if (currentCoroutineContext()[ActiveConnection] != null) throw CrossConnectionAccessException()
    }

    /** Access to one Connection's data, valid only inside its own [withConnection] block. */
    private inner class Scope(override val connectionId: ConnectionId) : ConnectionScope {
        @Volatile
        private var ended = false

        /** The Connection every query in this scope filters by. */
        private val owner: String = connectionId.value

        fun end() {
            ended = true
        }

        private suspend fun ensureUsable() {
            check(!ended) { "This Connection's scope has ended." }
            if (currentCoroutineContext()[ActiveConnection]?.id != connectionId) {
                throw CrossConnectionAccessException()
            }
        }

        /** A write to this Connection: fails if it was deleted, and marks it changed. */
        private suspend fun <T : Any> scopedWrite(block: suspend (VaultDatabase) -> T): T = write { db ->
            if (db.connectionDao().touch(owner, clock.millis()) == 0) throw ConnectionNotFoundException()
            block(db)
        }

        override suspend fun connection(): Connection {
            ensureUsable()
            return db().connectionDao().get(owner)?.toModel() ?: throw ConnectionNotFoundException()
        }

        override suspend fun rename(displayName: String): Connection {
            ensureUsable()
            val name = cleanText(displayName, Connection.MAX_NAME_LENGTH)
            return scopedWrite { db ->
                db.connectionDao().rename(owner, name)
                checkNotNull(db.connectionDao().get(owner))
            }.toModel()
        }

        override val facts: FactRepository = object : FactRepository {
            override suspend fun all(): List<Fact> {
                ensureUsable()
                return db().factDao().all(owner).map { it.toModel() }
            }

            override suspend fun forAssistance(): List<Fact> {
                ensureUsable()
                return db().factDao().confirmed(owner).map { it.toModel() }
            }

            override suspend fun get(id: FactId): Fact? {
                ensureUsable()
                return db().factDao().get(owner, id.value)?.toModel()
            }

            override suspend fun add(category: FactCategory, text: String, provenance: Provenance): Fact {
                ensureUsable()
                val now = clock.millis()
                val entity = FactEntity(
                    id = FactId.random().value,
                    connectionId = owner,
                    category = category.key,
                    content = cleanText(text, Fact.MAX_TEXT_LENGTH),
                    provenance = provenance.key,
                    confirmed = provenance == Provenance.USER_ENTERED,
                    createdAt = now,
                    updatedAt = now,
                )
                scopedWrite { db -> db.factDao().insert(entity) }
                return entity.toModel()
            }

            override suspend fun correct(id: FactId, text: String): Fact {
                ensureUsable()
                val clean = cleanText(text, Fact.MAX_TEXT_LENGTH)
                return scopedWrite { db ->
                    val changed = db.factDao().correct(owner, id.value, clean, Provenance.USER_ENTERED.key, clock.millis())
                    if (changed == 0) throw NotInThisConnectionException()
                    checkNotNull(db.factDao().get(owner, id.value))
                }.toModel()
            }

            override suspend fun confirm(id: FactId): Fact {
                ensureUsable()
                return scopedWrite { db ->
                    if (db.factDao().confirm(owner, id.value, clock.millis()) == 0) throw NotInThisConnectionException()
                    checkNotNull(db.factDao().get(owner, id.value))
                }.toModel()
            }

            override suspend fun delete(id: FactId) {
                ensureUsable()
                scopedWrite { db ->
                    if (db.factDao().delete(owner, id.value) == 0) throw NotInThisConnectionException()
                }
            }
        }

        override val links: ChannelLinkRepository = object : ChannelLinkRepository {
            override suspend fun all(): List<ChannelLink> {
                ensureUsable()
                return db().channelLinkDao().all(owner).map { it.toModel() }
            }

            override suspend fun unlink(id: ChannelLinkId) {
                ensureUsable()
                scopedWrite { db ->
                    if (db.channelLinkDao().delete(owner, id.value) == 0) throw NotInThisConnectionException()
                }
            }
        }

        override val sessions: SessionRepository = object : SessionRepository {
            override suspend fun all(): List<ConversationSession> {
                ensureUsable()
                return db().sessionDao().all(owner).map { it.toModel() }
            }

            override suspend fun get(id: SessionId): ConversationSession? {
                ensureUsable()
                return db().sessionDao().get(owner, id.value)?.toModel()
            }

            override suspend fun start(channel: Channel?, note: String?): ConversationSession {
                ensureUsable()
                val entity = SessionEntity(
                    id = SessionId.random().value,
                    connectionId = owner,
                    channel = channel?.key,
                    startedAt = clock.millis(),
                    endedAt = null,
                    note = note?.let { cleanText(it, ConversationSession.MAX_NOTE_LENGTH) },
                )
                scopedWrite { db -> db.sessionDao().insert(entity) }
                return entity.toModel()
            }

            override suspend fun end(id: SessionId, note: String?): ConversationSession {
                ensureUsable()
                val clean = note?.let { cleanText(it, ConversationSession.MAX_NOTE_LENGTH) }
                return scopedWrite { db ->
                    if (db.sessionDao().end(owner, id.value, clock.millis(), clean) == 0) {
                        throw NotInThisConnectionException()
                    }
                    checkNotNull(db.sessionDao().get(owner, id.value))
                }.toModel()
            }

            override suspend fun delete(id: SessionId) {
                ensureUsable()
                scopedWrite { db ->
                    if (db.sessionDao().delete(owner, id.value) == 0) throw NotInThisConnectionException()
                }
            }
        }
    }
}

/** Marks a coroutine that's inside [ConnectionVault.withConnection] for one Connection. */
private class ActiveConnection(val id: ConnectionId) : AbstractCoroutineContextElement(ActiveConnection) {
    companion object Key : CoroutineContext.Key<ActiveConnection>
}

/** Trims [text] and checks its length. The message never repeats the text. */
private fun cleanText(text: String, maxLength: Int): String {
    val clean = text.trim()
    require(clean.isNotEmpty() && clean.length <= maxLength) { "Text must be 1 to $maxLength characters." }
    return clean
}
