package app.parlance.feature.topics

import android.os.Looper
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.topics.TopicStage
import app.parlance.core.topics.TopicTone
import app.parlance.core.vault.ConnectionScope
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.io.File
import java.nio.file.Files
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * ViewModel tests exercising real X Vault logic on plain SQLite (TEST ONLY). TEST DATA throughout.
 */
@OptIn(UnencryptedVaultForTests::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class TopicsViewModelTest {

    private lateinit var folder: File
    private var key: SecretKey? = null
    private lateinit var store: EncryptedTopicsStore
    private lateinit var database: app.parlance.core.vault.UnencryptedTestVault

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        folder = Files.createTempDirectory("topics-vm-test").toFile()
        store = EncryptedTopicsStore(
            folder = { folder },
            wrapper = AesGcmKeyWrapper(
                purpose = TOPICS_KEY_PURPOSE,
                keyForWrapping = {
                    key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }
                },
                keyForUnwrapping = { key },
            ),
            deleteKey = { key = null },
            io = Dispatchers.Unconfined,
        )
        database = unencryptedVaultForTests(
            context,
            context.getDatabasePath("topics-test-${UUID.randomUUID()}.db"),
            AndroidSQLiteDriver(),
        )
    }

    @After
    fun tearDown() {
        database.close()
        folder.deleteRecursively()
    }

    private fun settle(until: () -> Boolean) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (!until()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for TopicsViewModel" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    @Test
    fun sameNamePeopleStayIsolatedAndUsedPromptsNeverReappearForThatPerson() {
        val firstId = runBlocking {
            val id = database.createConnection("Rowan Testwell").id
            database.withConnection(id) { scope ->
                scope.facts.add(FactCategory.HOBBY, "Hiking", Provenance.USER_ENTERED)
                scope.facts.add(FactCategory.INTEREST, "Chess", Provenance.INFERRED) // unconfirmed
            }
            id
        }
        val secondId = runBlocking {
            val id = database.createConnection("Rowan Testwell").id
            database.withConnection(id) { scope ->
                scope.facts.add(FactCategory.ACTIVITY, "Concerts", Provenance.USER_ENTERED)
            }
            id
        }

        val vm = TopicsViewModel(database, store)
        settle { vm.loaded }
        assertEquals(2, vm.people.size)

        val firstPerson = vm.people.first { it.id == firstId }
        val secondPerson = vm.people.first { it.id == secondId }

        // Opened from the home screen for a date with them, and shown again after a fold.
        vm.getReady(firstId)
        assertEquals(TopicStage.DATE_PREP, vm.selectedStage)
        vm.selectStage(null)
        vm.getReady(secondId)
        assertEquals("Only once", null, vm.selectedStage)
        assertEquals(firstPerson, vm.selectedPerson)
        settle { !vm.loadingPersonInterests && vm.matchedInterests.isNotEmpty() }
        // Only confirmed Hiking (outdoors) matched — never unconfirmed Chess or second person's Concerts!
        assertEquals(listOf("outdoors"), vm.matchedInterests.map { it.tag })

        val usedPromptId = vm.suggestions.first().id
        vm.markUsed(usedPromptId)
        settle { !vm.busy && usedPromptId in vm.marks.usedFor(firstId.value) }
        assertFalse(vm.suggestions.any { it.id == usedPromptId })

        // Even after Surprise me, used prompt never comes back for firstPerson
        vm.surpriseMe()
        assertFalse(vm.suggestions.any { it.id == usedPromptId })

        // Switching to secondPerson loads only Concerts (music) and keeps separate used bucket
        vm.selectPerson(secondPerson)
        settle { !vm.loadingPersonInterests && vm.matchedInterests.isNotEmpty() }
        assertEquals(listOf("music"), vm.matchedInterests.map { it.tag })
        assertTrue(vm.marks.usedFor(secondId.value).isEmpty())

        // toString never leaks person names
        assertFalse(vm.toString().contains("Rowan"))
        assertFalse(firstPerson.toString().contains("Rowan"))
    }

    @Test
    fun vaultLinkageErrorKeepsTopicsBrowsingUsable() {
        val brokenVault = object : ConnectionVault by database {
            override suspend fun connections(): List<Connection> = throw UnsatisfiedLinkError("no sqlcipher")
        }

        val vm = TopicsViewModel(brokenVault, store)
        settle { vm.loaded }
        assertTrue(vm.peopleUnavailable)
        assertTrue(vm.suggestions.isNotEmpty())

        vm.selectStage(TopicStage.FIRST_MESSAGE)
        vm.selectTone(TopicTone.PLAYFUL)
        assertTrue(vm.suggestions.all { it.stage == TopicStage.FIRST_MESSAGE && it.safeForFirstMessage })
    }
}
