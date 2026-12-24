package app.parlance.feature.dashboard

import android.os.Looper
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.UnencryptedTestVault
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** TEST FAKE: keeps the state in memory. */
internal class MemoryStore : DashboardStore {
    @Volatile var state: DashboardState? = DashboardState()

    @Volatile var savesFail = false

    override suspend fun load(): DashboardState? = state

    override suspend fun save(state: DashboardState): Boolean {
        if (!savesFail) this.state = state
        return !savesFail
    }
}

/** TEST FAKE: remembers what would have been shown. */
internal class RecordingNotifier : ReminderNotifier {
    @Volatile var blocked = false
    val shown = mutableListOf<Pair<String, NoticeDetails?>>()
    val cleared = mutableListOf<String>()

    override fun canShow(): Boolean = !blocked

    override fun show(key: String, details: NoticeDetails?) {
        shown += key to details
    }

    override fun clear(key: String) {
        cleared += key
    }
}

/** TEST FAKE: remembers the next alarm. */
internal class RecordingAlarm : ReminderAlarm {
    @Volatile var at: Instant? = null

    override fun set(at: Instant) {
        this.at = at
    }

    override fun cancel() {
        at = null
    }
}

/**
 * TEST FAKES around the dashboard's real logic, with X Vault's real logic on a plain database.
 * Everyone and everything in it is invented. It starts at noon on December 23, 2026.
 */
@OptIn(UnencryptedVaultForTests::class)
internal class DashboardTestWorld : AutoCloseable {
    val store = MemoryStore()
    val notifier = RecordingNotifier()
    val alarm = RecordingAlarm()

    @Volatile var now: LocalDateTime = LocalDateTime.parse("2026-12-23T12:00")

    @Volatile var vaultLocked = false

    private val context = RuntimeEnvironment.getApplication()
    private val testVault: UnencryptedTestVault = unencryptedVaultForTests(
        context = context,
        file = context.getDatabasePath("dashboard-test-${UUID.randomUUID()}.db"),
        driver = AndroidSQLiteDriver(),
        clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneId.systemDefault()),
    )
    private val real: ConnectionVault = testVault
    val vault: ConnectionVault = object : ConnectionVault by real {
        override suspend fun connections() = if (vaultLocked) throw IllegalStateException("TEST: locked") else real.connections()
    }

    val center = ReminderCenter(store, DashboardPeople(vault), notifier, alarm, NoticeWords(context)) {
        Clock.fixed(instant(now), ZoneId.systemDefault())
    }

    fun instant(at: LocalDateTime): Instant = at.atZone(ZoneId.systemDefault()).toInstant()

    fun instant(at: String): Instant = instant(LocalDateTime.parse(at))

    fun person(name: String, birthday: String? = null, event: String? = null, suggestedBirthday: String? = null): ConnectionId = runBlocking {
        val id = real.createConnection(name).id
        real.withConnection(id) { person ->
            if (birthday != null) person.facts.add(FactCategory.BIRTHDAY, birthday, Provenance.USER_ENTERED)
            if (event != null) person.facts.add(FactCategory.EVENT, event, Provenance.USER_ENTERED)
            if (suggestedBirthday != null) person.facts.add(FactCategory.BIRTHDAY, suggestedBirthday, Provenance.INFERRED)
        }
        id
    }

    fun save(change: (DashboardState) -> DashboardState) {
        store.state = change(checkNotNull(store.state))
    }

    override fun close() = testVault.close()
}

internal fun testReminder(id: String, at: String, personId: String? = null) = StoredReminder(id, personId, "TEST bring the kite", at)

/** Waits for the vault's background threads, running the main looper's messages meanwhile. */
internal fun waitUntil(what: String, condition: () -> Boolean) {
    val end = System.nanoTime() + 10_000_000_000L
    while (!condition()) {
        check(System.nanoTime() < end) { "Waited 10 s for: $what" }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }
}

internal fun ByteArray.containsSequence(part: ByteArray): Boolean =
    (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }
