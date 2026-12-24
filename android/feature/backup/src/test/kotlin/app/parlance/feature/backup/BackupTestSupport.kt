package app.parlance.feature.backup

import android.net.Uri
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.UnencryptedTestVault
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment

/** TEST ONLY: real X Vault logic on an unencrypted Robolectric database, with invented people. */
@OptIn(UnencryptedVaultForTests::class)
internal class TestPhone : AutoCloseable {
    private val context = RuntimeEnvironment.getApplication()
    private val backing: UnencryptedTestVault = unencryptedVaultForTests(
        context = context,
        file = context.getDatabasePath("backup-test-${UUID.randomUUID()}.db"),
        driver = AndroidSQLiteDriver(),
    )
    val vault: ConnectionVault get() = backing

    fun add(name: String, handle: String? = null, vararg notes: String): ConnectionId = runBlocking {
        val id = vault.createConnection(name).id
        vault.withConnection(id) { scope -> notes.forEach { scope.facts.add(FactCategory.NOTE, it, Provenance.USER_ENTERED) } }
        if (handle != null) vault.confirmLink(vault.proposeLink(id, Channel("test.example.dating"), handle))
        id
    }

    fun removeEveryone() = runBlocking {
        vault.connections().forEach { vault.deleteConnection(it.id) }
    }

    /** Everyone, as name, notes and usernames, in order. */
    fun everyone(): List<Triple<String, List<String>, List<String>>> = runBlocking {
        vault.connections().map { person ->
            vault.withConnection(person.id) { scope ->
                Triple(person.displayName, scope.facts.all().map { it.text }.sorted(), scope.links.all().map { it.handle })
            }
        }.sortedBy { it.toString() }
    }

    override fun close() = backing.close()
}

/** TEST FAKE of the files the owner picks. */
internal class FakeDocuments : BackupDocuments {
    val files = HashMap<Uri, ByteArray>()
    var storageFull = false

    override fun write(document: Uri, bytes: ByteArray) {
        if (storageFull) throw IOException("test: full")
        files[document] = bytes
    }

    override fun read(document: Uri, limit: Int): ByteArray {
        val file = files[document] ?: throw IOException("test: missing")
        return file.copyOf(minOf(file.size, limit + 1))
    }
}

internal val TEST_FILE: Uri get() = Uri.parse("content://test/backup")
