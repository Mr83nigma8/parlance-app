package app.parlance.feature.settings

import app.parlance.core.gateway.ChatGptConnection
import app.parlance.core.gateway.ChatGptModel
import app.parlance.core.security.AesGcmKeyWrapper
import java.io.File
import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** His ChatGPT connection on the phone's storage. The key is a TEST stand-in: Android Keystore only runs on the phone. */
class EncryptedChatGptStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private var key: SecretKey? = newKey()
    private var deletedKeys = 0

    private fun store() = EncryptedChatGptStore(
        { folder.root },
        AesGcmKeyWrapper(CHATGPT_PURPOSE, { key ?: newKey().also { key = it } }, { key }),
        { deletedKeys++ },
    )

    private val connection = ChatGptConnection(
        hostId = "urn:uuid:TEST",
        clientId = "oaiapp_TEST",
        subject = "test-user",
        email = "test@example.com",
        accessToken = "TEST-access",
        refreshToken = "TEST-refresh",
        expiresAtMillis = 1_900_000_000_000,
        mayWrite = true,
        models = listOf(ChatGptModel("gpt-9.2-sol", "TEST Sol")),
        model = "gpt-9.2-sol",
    )

    @Test
    fun itComesBackAsItWasAndIsNeverReadableOnTheStorage() = runBlocking {
        assertNull(store().load())
        store().save(connection)
        val loaded = store().load()!!
        assertEquals("TEST-refresh", loaded.refreshToken)
        assertEquals("TEST-access", loaded.accessToken)
        assertEquals("test-user", loaded.subject)
        assertEquals("urn:uuid:TEST", loaded.hostId)
        assertEquals(1_900_000_000_000, loaded.expiresAtMillis)
        assertTrue(loaded.mayWrite)
        assertEquals(connection.models, loaded.models)

        val files = folder.root.listFiles()!!
        assertEquals("No half-written copy stays", 1, files.size)
        val raw = files.single().readBytes().decodeToString()
        for (secret in listOf("TEST-refresh", "TEST-access", "test@example.com", "oaiapp_TEST")) assertFalse(secret in raw)
        for (secret in listOf("TEST-refresh", "TEST-access", "test@example.com")) assertFalse(secret in loaded.toString())
    }

    @Test
    fun aKeyThatsGoneIsAProblemRatherThanNoConnection() {
        runBlocking { store().save(connection) }
        key = null
        assertThrows(GeneralSecurityException::class.java) { runBlocking { store().load() } }
        // Signing in again makes a new key and replaces the file.
        runBlocking {
            store().save(connection)
            assertEquals("TEST-refresh", store().load()!!.refreshToken)
        }
    }

    @Test
    fun deletingLeavesNothing() = runBlocking {
        store().save(connection)
        File(folder.root, "parlance-chatgpt.bin.new").writeText("TEST left over")
        store().delete()
        assertEquals(0, folder.root.listFiles()!!.size)
        assertEquals(1, deletedKeys)
        assertNull(store().load())
    }
}
