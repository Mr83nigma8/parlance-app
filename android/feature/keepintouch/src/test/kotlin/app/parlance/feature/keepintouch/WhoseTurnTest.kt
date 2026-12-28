package app.parlance.feature.keepintouch

import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.nio.file.Files
import java.time.ZonedDateTime
import java.util.UUID
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Whose turn it is comes from the chats he has read (2026-12-28). TEST DATA only. */
@OptIn(UnencryptedVaultForTests::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class WhoseTurnTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val folder = Files.createTempDirectory("turns-test").toFile()
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun theHomeScreenNamesOnlyPeopleWhoWroteLast() = runBlocking {
        val vault = unencryptedVaultForTests(context, context.getDatabasePath("test-${UUID.randomUUID()}.db"), AndroidSQLiteDriver())
        val store = KeepInTouchStore({ folder }, AesGcmKeyWrapper("test", { key }, { key }))
        val turns = WhoseTurn(vault, store)
        val nia = vault.createConnection("TEST Nia").id.value
        val omar = vault.createConnection("TEST Omar").id.value

        turns.chatRead(nia, unanswered = 0)
        turns.chatRead(omar, unanswered = 2)
        turns.chatRead(UUID.randomUUID().toString(), unanswered = 0)

        assertEquals("Someone who's gone from People isn't named", listOf("TEST Nia"), turns.waitingForYou().map { it.name })
        assertTrue("A week later it's no longer news", turns.waitingForYou(ZonedDateTime.now().plusDays(8)).isEmpty())
        turns.answered(nia)
        assertTrue(turns.waitingForYou().isEmpty())
        assertEquals(1, store.load().turns.getValue(nia).unanswered)
        vault.close()
    }

    @Test
    fun onlyPeopleOfTheSameNameGetANumber() = runBlocking {
        val vault = unencryptedVaultForTests(context, context.getDatabasePath("test-${UUID.randomUUID()}.db"), AndroidSQLiteDriver())
        listOf("TEST Nia", "TEST Omar", "test nia").forEach { vault.createConnection(it) }

        val people = vault.people()

        assertNull(people.single { it.name == "TEST Omar" }.number)
        assertEquals(2, people.filter { it.name.equals("TEST Nia", ignoreCase = true) }.mapNotNull { it.number }.distinct().size)
        vault.close()
    }

    @Test
    fun nothingHereCanGetInTheWay() = runBlocking {
        val vault = unencryptedVaultForTests(context, context.getDatabasePath("test-${UUID.randomUUID()}.db"), AndroidSQLiteDriver())
        val broken = KeepInTouchStore({ error("TEST no storage") }, AesGcmKeyWrapper("test", { key }, { key }))
        val turns = WhoseTurn(vault, broken)

        turns.chatRead("someone", 0)
        turns.answered("someone")
        assertTrue(turns.waitingForYou().isEmpty())
        vault.close()
    }
}
