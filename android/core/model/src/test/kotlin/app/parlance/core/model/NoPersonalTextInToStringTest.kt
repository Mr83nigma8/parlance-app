package app.parlance.core.model

import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nothing about a Connection may reach a log, so no model's toString() shows personal text. */
class NoPersonalTextInToStringTest {

    private val created = Instant.parse("2026-12-17T09:30:00Z")
    private val updated = Instant.parse("2026-12-17T10:45:00Z")

    // TEST DATA: invented values. None of them describe a real person.
    private val fixtures: Map<Class<*>, Any> = listOf(
        Connection(ConnectionId.random(), "Quillara Zentrevo (invented)", created, updated),
        ChannelLink(
            ChannelLinkId.random(),
            ConnectionId.random(),
            Channel.forApp("com.example.chatapp"),
            "@invented.handle",
            created,
        ),
        Fact(
            FactId.random(),
            ConnectionId.random(),
            FactCategory.FAVORITE,
            "Invented fact: likes lemon tart",
            Provenance.INFERRED,
            false,
            created,
            updated,
        ),
        ConversationSession(
            SessionId.random(),
            ConnectionId.random(),
            Channel.SMS,
            created,
            updated,
            "Invented note about a call",
        ),
    ).associateBy { it.javaClass }

    /** Classes that hold no personal text: random IDs, app IDs and apps' names. */
    private val holdNoPersonalText: Set<Class<*>> = setOf(
        ConnectionId::class.java,
        ChannelLinkId::class.java,
        FactId::class.java,
        SessionId::class.java,
        Channel::class.java,
        ListedApps::class.java,
    )

    @Test
    fun everyModelClassIsChecked() {
        val found = TopLevelClasses.inPackageOf(Connection::class.java)
        assertTrue("The class search found nothing", found.containsAll(fixtures.keys))
        val unchecked = found - fixtures.keys - holdNoPersonalText
        assertTrue(
            "Add a toString() fixture here for: ${unchecked.map { it.simpleName }}",
            unchecked.isEmpty(),
        )
    }

    @Test
    fun modelsShowOnlyIds() {
        fixtures.values.forEach(ToStringCheck::assertShowsOnlyIds)
    }

    @Test
    fun theCheckCatchesAToStringThatShowsPersonalText() {
        // A data class with the generated toString(), as a model would have without the override.
        data class Leaky(val id: String, val name: String)
        val failure = runCatching {
            ToStringCheck.assertShowsOnlyIds(Leaky(ConnectionId.random().value, "Invented Name"))
        }.exceptionOrNull()
        assertTrue(failure is AssertionError)
    }
}
