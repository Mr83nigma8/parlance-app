package app.parlance.feature.dates

import android.os.Looper
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.gateway.AboutNote
import app.parlance.core.gateway.AboutUser
import app.parlance.core.gateway.DateIdeaMaker
import app.parlance.core.gateway.DateIdeaOutcome
import app.parlance.core.gateway.DateIdeaRequest
import app.parlance.core.gateway.PersonalDateIdea
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.nio.file.Files
import java.util.UUID
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** TEST DATA only. Room on plain SQLite and an in-memory key standing in for Android Keystore. */
@OptIn(UnencryptedVaultForTests::class)
internal class DatesTestWorld : AutoCloseable {
    private val context = RuntimeEnvironment.getApplication()
    private val database = unencryptedVaultForTests(
        context, context.getDatabasePath("dates-test-${UUID.randomUUID()}.db"), AndroidSQLiteDriver(),
    )
    val vault: ConnectionVault = database
    private val folder = Files.createTempDirectory("dates-test").toFile()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    val store = IdeaStore({ folder }, AesGcmKeyWrapper("test.dates", { key }, { key }))

    fun person(name: String, hobby: String): ConnectionId = runBlocking {
        val id = vault.createConnection(name).id
        vault.withConnection(id) { scope ->
            scope.facts.add(FactCategory.HOBBY, hobby, Provenance.USER_ENTERED)
            scope.facts.add(FactCategory.INTEREST, "Sports", Provenance.INFERRED)
        }
        id
    }

    fun facts(id: ConnectionId) = runBlocking { vault.withConnection(id) { it.facts.all() } }

    /** TEST FAKE of Gemini. */
    val asked = mutableListOf<DateIdeaRequest>()
    var answer: DateIdeaOutcome = DateIdeaOutcome.Suggested(listOf(PersonalDateIdea("TEST Climb a wall", "TEST They climb.", "climbing gym")))

    fun start(source: ConnectionVault = vault): DatesViewModel {
        val model = DatesViewModel(source, store, DateIdeaMaker { asked += it; answer }, AboutUser { listOf(AboutNote("TEST likes jazz")) })
        settle { !model.loading && (model.people != null || model.peopleFailed) }
        return model
    }

    override fun close() {
        database.close()
        folder.deleteRecursively()
    }
}

/** Let Room's threads answer and drain Android's main looper without logging anyone's data. */
internal fun settle(until: () -> Boolean) {
    val end = System.nanoTime() + 10_000_000_000L
    while (!until()) {
        check(System.nanoTime() < end) { "Timed out waiting for X Dates" }
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }
}
