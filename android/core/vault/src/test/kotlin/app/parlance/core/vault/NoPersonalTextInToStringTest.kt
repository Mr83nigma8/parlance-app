package app.parlance.core.vault

import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLinkId
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactId
import app.parlance.core.model.SessionId
import app.parlance.core.vault.db.entity.ChannelLinkEntity
import app.parlance.core.vault.db.entity.ConnectionEntity
import app.parlance.core.vault.db.entity.FactEntity
import app.parlance.core.vault.db.entity.SessionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** Nothing about a Connection may reach a log, so no row's or proposal's toString() shows personal text. */
class NoPersonalTextInToStringTest {

    private val connectionId = ConnectionId.random().value

    // TEST DATA: invented values. None of them describe a real person.
    private val entities: Map<Class<*>, Any> = listOf(
        ConnectionEntity(connectionId, "Quillara Zentrevo (invented)", 1_765_960_000_000, 1_765_960_000_001, 7),
        ChannelLinkEntity(
            ChannelLinkId.random().value,
            connectionId,
            "com.example.chatapp",
            "@invented.handle",
            "invented.handle",
            1_765_960_000_002,
        ),
        FactEntity(
            FactId.random().value,
            connectionId,
            "favorite",
            "Invented fact: likes lemon tart",
            "inferred",
            false,
            1_765_960_000_003,
            1_765_960_000_004,
        ),
        SessionEntity(
            SessionId.random().value,
            connectionId,
            "com.example.chatapp",
            1_765_960_000_005,
            1_765_960_000_006,
            "Invented note about a call",
        ),
    ).associateBy { it.javaClass }

    @Test
    fun everyEntityIsChecked() {
        // Fails when a new entity is added without a fixture here.
        assertEquals(entities.keys, TopLevelClasses.inPackageOf(ConnectionEntity::class.java))
    }

    @Test
    fun entitiesShowOnlyIds() {
        entities.values.forEach(ToStringCheck::assertShowsOnlyIds)
    }

    @Test
    fun proposalsShowOnlyIds() {
        val source = ConnectionId.random()
        val target = ConnectionId.random()
        listOf(
            LinkProposal("invented-proposal-token", source, Channel.forApp("com.example.chatapp"), "@invented.handle"),
            MergeProposal(
                "invented-proposal-token",
                source,
                target,
                "Quillara Zentrevo (invented)",
                "Quillaria Zentrevo (invented)",
                12,
                3,
                4,
            ),
            SplitProposal(
                "invented-proposal-token",
                source,
                "Quillaria Zentrevo (invented)",
                setOf(FactId.random()),
                setOf(ChannelLinkId.random()),
                setOf(SessionId.random()),
            ),
        ).forEach(ToStringCheck::assertShowsOnlyIds)
    }
}
