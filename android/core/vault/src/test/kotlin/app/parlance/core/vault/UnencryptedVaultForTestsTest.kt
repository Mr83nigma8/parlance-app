package app.parlance.core.vault

import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import java.io.File
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The TEST ONLY vault that other modules' tests use (issue #56): the real vault logic on an
 * unencrypted database, which the app itself never uses.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class UnencryptedVaultForTestsTest {

    @OptIn(UnencryptedVaultForTests::class)
    @Test
    fun itRunsTheRealVaultLogic() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("vault-for-tests-${UUID.randomUUID()}.db")
        unencryptedVaultForTests(context, file, AndroidSQLiteDriver(), MutableClock()).use { vault -> checkTheRealLogic(vault) }
    }

    private suspend fun checkTheRealLogic(vault: ConnectionVault) {
        val person = vault.createConnection(TestPeople.QUILLARA)
        vault.withConnection(person.id) { it.facts.add(FactCategory.HOBBY, "Invented hobby", Provenance.INFERRED) }
        val proposal = vault.proposeLink(person.id, TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE)
        vault.confirmLink(proposal)

        assertEquals(person.id, vault.findByChannel(TestPeople.CHAT_APP, TestPeople.QUILLARA_HANDLE))
        val facts = vault.withConnection(person.id) { it.facts.all() }
        assertEquals(listOf(FactCategory.HOBBY), facts.map { it.category })
        assertFalse("A suggestion starts unconfirmed", facts.single().confirmed)
        assertTrue(vault.deleteConnection(person.id))
        assertEquals(emptyList<Any>(), vault.connections())
    }

    @Test
    fun onlyTheFactoryFileMentionsIt() {
        // The app's vault comes from VaultModule, which must never build the unencrypted one.
        val sources = File("src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }
        val mentioning = sources.filter { "unencryptedVaultForTests" in it.readText() }.map { it.name }.toList()
        assertEquals(listOf("UnencryptedVaultForTests.kt"), mentioning)
    }
}
