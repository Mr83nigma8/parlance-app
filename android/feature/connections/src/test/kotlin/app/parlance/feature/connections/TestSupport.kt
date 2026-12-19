package app.parlance.feature.connections

import android.os.Bundle
import android.os.Parcel
import android.util.SparseArray
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.vault.ConnectionScope
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.UnencryptedTestVault
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment

/**
 * TEST DATA: invented people, handles and details. None of them belong to a real person. The two
 * Quillaras are deliberately close, like the specification's "Britney and Britisha".
 */
internal object TestPeople {
    const val QUILLARA = "Quillara Zentrevo"
    const val QUILLARIA = "Quillaria Zentrevo"
    const val ODRAN = "Odran Velisk"
    const val QUILLARA_NICKNAME = "Lumi"
    const val QUILLARA_HANDLE = "@quillara.zentrevo"
    const val QUILLARIA_HANDLE = "@quillaria.zentrevo"
    const val QUILLARA_HOBBY = "Restoring brass telescopes"
    const val QUILLARA_SUGGESTED_FOOD = "Smoked plum dumplings"
    const val QUILLARA_IMPORTED_INTEREST = "Vintage synthesizers"
    const val QUILLARIA_NOTE = "Allergic to hazelnuts"
    const val QUILLARIA_DATE_IDEA = "Lantern festival at the harbor"

    /** Numbers from 555-0100 to 555-0199 are reserved for fiction. */
    const val FICTIONAL_PHONE = "+1 (555) 010-0142"

    /** A real app, named by its package: an app, not a person. */
    val HINGE = Channel("co.hinge.app")

    /** What the tests type: invented too. */
    const val TYPED_NOTE = "Typed note about a lighthouse"
    const val TYPED_SEARCH = "zentrevo"
    const val TYPED_SPLIT_NAME = "Ysolde Marrowick"
    const val TYPED_HANDLE = "@ysolde.marrowick"

    /** Someone added by username only, in an app or site typed in as Other, who later gets a real name. */
    const val TYPED_USERNAME = "starlit.quokka"
    const val TYPED_REAL_NAME = "Ottoline Brack"
    const val OTHER_PLATFORM = "Lanternly"
    val OTHER_CHANNEL = Channel("lanternly")
}

/**
 * TEST ONLY: X Vault's real logic (requests bound to one person, proposals, deletion) on an
 * unencrypted Robolectric database, with a clock that steps one second per reading so people sort
 * by when they changed. Tests seed and check the vault directly, around the screens.
 */
@OptIn(UnencryptedVaultForTests::class)
internal class PeopleTestVault {
    val clock = StepClock()
    private val context = RuntimeEnvironment.getApplication()
    private val testVault: UnencryptedTestVault = unencryptedVaultForTests(
        context = context,
        file = context.getDatabasePath("people-test-${UUID.randomUUID()}.db"),
        driver = AndroidSQLiteDriver(),
        clock = clock,
    )
    val vault: ConnectionVault get() = testVault

    /** Closes the database when the test ends. */
    fun close() = testVault.close()

    fun person(name: String, details: suspend ConnectionScope.() -> Unit = {}): ConnectionId = runBlocking {
        val id = vault.createConnection(name).id
        vault.withConnection(id) { scope -> scope.details() }
        id
    }

    fun link(id: ConnectionId, channel: Channel, handle: String): ChannelLink =
        runBlocking { vault.confirmLink(vault.proposeLink(id, channel, handle)) }

    fun facts(id: ConnectionId): List<Fact> = runBlocking { vault.withConnection(id) { it.facts.all() } }

    fun fact(id: ConnectionId, text: String): Fact = facts(id).single { it.text == text }

    fun links(id: ConnectionId): List<ChannelLink> = runBlocking { vault.withConnection(id) { it.links.all() } }

    fun everyone(): List<Connection> = runBlocking { vault.connections() }

    fun nameOf(id: ConnectionId): String = runBlocking { vault.withConnection(id) { it.connection().displayName } }

    fun owner(channel: Channel, handle: String): ConnectionId? = runBlocking { vault.findByChannel(channel, handle) }

    /** Quillara with a confirmed nickname and hobby, a suggestion, an import and a Hinge handle. */
    fun quillara(): ConnectionId = person(TestPeople.QUILLARA) {
        facts.add(FactCategory.NICKNAME, TestPeople.QUILLARA_NICKNAME, Provenance.USER_ENTERED)
        facts.add(FactCategory.HOBBY, TestPeople.QUILLARA_HOBBY, Provenance.USER_ENTERED)
        facts.add(FactCategory.FAVORITE_FOOD, TestPeople.QUILLARA_SUGGESTED_FOOD, Provenance.INFERRED)
        facts.add(FactCategory.INTEREST, TestPeople.QUILLARA_IMPORTED_INTEREST, Provenance.IMPORTED)
    }.also { link(it, TestPeople.HINGE, TestPeople.QUILLARA_HANDLE) }

    /** Quillaria, with a near-identical name, her own details and her own Hinge handle. */
    fun quillaria(): ConnectionId = person(TestPeople.QUILLARIA) {
        facts.add(FactCategory.NOTE, TestPeople.QUILLARIA_NOTE, Provenance.USER_ENTERED)
        facts.add(FactCategory.DATE_IDEA, TestPeople.QUILLARIA_DATE_IDEA, Provenance.USER_ENTERED)
    }.also { link(it, TestPeople.HINGE, TestPeople.QUILLARIA_HANDLE) }
}

/** TEST ONLY: a clock that moves one second each time it's read, and jumps when a test says so. */
internal class StepClock(private var now: Instant = Instant.parse("2026-12-17T12:00:00Z")) : Clock() {
    @Synchronized
    override fun instant(): Instant = now.also { now = now.plusSeconds(1) }

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId?): Clock = this

    @Synchronized
    fun advance(duration: Duration) {
        now = now.plus(duration)
    }
}

/**
 * TEST ONLY: the vault, except that reading a held person's data waits until the test releases
 * them, so a test can make an answer arrive late.
 */
internal class GatedVault(private val real: ConnectionVault) : ConnectionVault by real {
    private val held = MutableStateFlow<Set<ConnectionId>>(emptySet())

    fun hold(id: ConnectionId) {
        held.value = held.value + id
    }

    fun release(id: ConnectionId) {
        held.value = held.value - id
    }

    override suspend fun <T> withConnection(id: ConnectionId, block: suspend (ConnectionScope) -> T): T {
        held.first { id !in it }
        return real.withConnection(id, block)
    }
}

/**
 * True when [text] appears anywhere in this saved state: in a key, in a value, or in anything
 * nested in one, including parcelables as Android would write them to disk. (The app's tests have
 * the same search.)
 */
internal fun Bundle.mentions(text: String): Boolean = valueMentions(this, text) || writtenFormMentions(text)

@Suppress("DEPRECATION") // Bundle.get reads every kind of value, which is what this search needs.
private fun valueMentions(value: Any?, text: String): Boolean = when (value) {
    null -> false
    is CharSequence -> value.contains(text)
    is Bundle -> value.keySet().any { key -> key.contains(text) || valueMentions(value.get(key), text) }
    is Map<*, *> -> value.entries.any { (key, item) -> valueMentions(key, text) || valueMentions(item, text) }
    is Iterable<*> -> value.any { valueMentions(it, text) }
    is Array<*> -> value.any { valueMentions(it, text) }
    is CharArray -> String(value).contains(text)
    is SparseArray<*> -> (0 until value.size()).any { valueMentions(value.valueAt(it), text) }
    else -> value.toString().contains(text)
}

private fun Bundle.writtenFormMentions(text: String): Boolean {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(this)
        val bytes = parcel.marshall()
        bytes.containsSequence(text.toByteArray(Charsets.UTF_16LE)) || bytes.containsSequence(text.toByteArray(Charsets.UTF_8))
    } finally {
        parcel.recycle()
    }
}

private fun ByteArray.containsSequence(part: ByteArray): Boolean =
    (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }
