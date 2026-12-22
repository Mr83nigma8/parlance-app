package app.parlance.feature.reply

import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ChannelLinkId
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.FactId
import app.parlance.core.model.Provenance
import app.parlance.core.model.SessionId
import app.parlance.core.vault.ConnectionNotFoundException
import app.parlance.core.vault.ConnectionScope
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.LinkProposal
import app.parlance.core.vault.MergeProposal
import app.parlance.core.vault.Proposal
import app.parlance.core.vault.SplitProposal
import app.parlance.core.vault.UnencryptedTestVault
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment

/**
 * TEST ONLY: an empty in-memory [ConnectionVault] for existing reply tests that don't exercise
 * X Vault profiles. Issue #62 tests use [ReplyTestVault] over the real vault logic instead.
 */
internal class EmptyTestVault : ConnectionVault {
    override suspend fun createConnection(displayName: String): Connection =
        throw UnsupportedOperationException("Use ReplyTestVault for vault writes.")

    override suspend fun connections(): List<Connection> = emptyList()

    override suspend fun findByChannel(channel: Channel, handle: String): ConnectionId? = null

    override suspend fun <T> withConnection(id: ConnectionId, block: suspend (ConnectionScope) -> T): T =
        throw ConnectionNotFoundException(id)

    override suspend fun deleteConnection(id: ConnectionId): Boolean = false

    override suspend fun proposeLink(id: ConnectionId, channel: Channel, handle: String): LinkProposal =
        throw ConnectionNotFoundException(id)

    override suspend fun confirmLink(proposal: LinkProposal): ChannelLink =
        throw UnsupportedOperationException()

    override suspend fun proposeMerge(sourceId: ConnectionId, targetId: ConnectionId): MergeProposal =
        throw ConnectionNotFoundException(sourceId)

    override suspend fun confirmMerge(proposal: MergeProposal): Connection =
        throw UnsupportedOperationException()

    override suspend fun proposeSplit(
        sourceId: ConnectionId,
        newDisplayName: String,
        facts: Set<FactId>,
        links: Set<ChannelLinkId>,
        sessions: Set<SessionId>,
    ): SplitProposal = throw ConnectionNotFoundException(sourceId)

    override suspend fun confirmSplit(proposal: SplitProposal): Connection =
        throw UnsupportedOperationException()

    override fun cancel(proposal: Proposal) = Unit
}

/**
 * TEST DATA: invented people, handles and details for issue #62 tests. None belong to real people.
 */
internal object ReplyTestPeople {
    const val CICI_REAL = "Cici Halvorsen"
    const val CICI_HANDLE = "voluptuous_vixen"
    const val CICI_NICKNAME = "Cece"
    const val CICI_HOBBY = "Restoring brass telescopes"
    const val CICI_FOOD = "Spicy miso ramen"
    const val CICI_UNCONFIRMED_SECRET = "UNCONFIRMED_SECRET_ALLERGY_42"
    const val CICI_IMPORTED_UNCONFIRMED = "IMPORTED_UNCONFIRMED_NOTE_99"

    const val CELINE_REAL = "Celine Halvorsen"
    const val CELINE_HANDLE = "velvet_orbit"
    const val CELINE_NOTE = "OTHER_PERSON_PRIVATE_DETAIL_777"
    const val CELINE_DATE_IDEA = "Harbor lantern walk at dusk"

    val HINGE = Channel("co.hinge.app")
    val SITE_CHANNEL = Channel("nightowl-social-example")
}

/**
 * TEST ONLY: wraps the real X Vault logic (wrong-person protection, confirmed-only assistance,
 * proposals) on an unencrypted Robolectric database for issue #62 tests.
 */
@OptIn(UnencryptedVaultForTests::class)
internal class ReplyTestVault : AutoCloseable {
    private val clock = object : Clock() {
        private var now: Instant = Instant.parse("2026-12-21T12:00:00Z")
        @Synchronized
        override fun instant(): Instant = now.also { now = now.plusSeconds(1) }
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
    }
    private val context = RuntimeEnvironment.getApplication()
    private val backing: UnencryptedTestVault = unencryptedVaultForTests(
        context = context,
        file = context.getDatabasePath("reply-vault-test-${UUID.randomUUID()}.db"),
        driver = AndroidSQLiteDriver(),
        clock = clock,
    )
    val vault: ConnectionVault get() = backing

    fun createPerson(name: String, setup: suspend ConnectionScope.() -> Unit = {}): ConnectionId = runBlocking {
        val id = vault.createConnection(name).id
        vault.withConnection(id) { scope -> scope.setup() }
        id
    }

    fun link(id: ConnectionId, channel: Channel, handle: String): ChannelLink = runBlocking {
        vault.confirmLink(vault.proposeLink(id, channel, handle))
    }

    fun facts(id: ConnectionId): List<Fact> = runBlocking {
        vault.withConnection(id) { it.facts.all() }
    }

    fun links(id: ConnectionId): List<ChannelLink> = runBlocking {
        vault.withConnection(id) { it.links.all() }
    }

    /** Cici with confirmed nickname/hobby/food, unconfirmed inferred & imported facts, and a confirmed handle. */
    fun seedCici(channel: Channel = ReplyTestPeople.SITE_CHANNEL): ConnectionId =
        createPerson(ReplyTestPeople.CICI_REAL) {
            facts.add(FactCategory.NICKNAME, ReplyTestPeople.CICI_NICKNAME, Provenance.USER_ENTERED)
            facts.add(FactCategory.HOBBY, ReplyTestPeople.CICI_HOBBY, Provenance.USER_ENTERED)
            facts.add(FactCategory.FAVORITE_FOOD, ReplyTestPeople.CICI_FOOD, Provenance.USER_ENTERED)
            facts.add(FactCategory.NOTE, ReplyTestPeople.CICI_UNCONFIRMED_SECRET, Provenance.INFERRED)
            facts.add(FactCategory.INTEREST, ReplyTestPeople.CICI_IMPORTED_UNCONFIRMED, Provenance.IMPORTED)
        }.also { link(it, channel, ReplyTestPeople.CICI_HANDLE) }

    /** Celine, near-identical surname, with her own private confirmed details. */
    fun seedCeline(channel: Channel = ReplyTestPeople.HINGE): ConnectionId =
        createPerson(ReplyTestPeople.CELINE_REAL) {
            facts.add(FactCategory.NOTE, ReplyTestPeople.CELINE_NOTE, Provenance.USER_ENTERED)
            facts.add(FactCategory.DATE_IDEA, ReplyTestPeople.CELINE_DATE_IDEA, Provenance.USER_ENTERED)
        }.also { link(it, channel, ReplyTestPeople.CELINE_HANDLE) }

    override fun close() = backing.close()
}
