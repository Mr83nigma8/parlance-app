package app.parlance.feature.safedate

import app.parlance.core.security.AesGcmKeyWrapper
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA with an in-memory key in place of Android Keystore. The rest is the production store. */
class SafeDateStoreTest {
    private val folder = Files.createTempDirectory("x-safedate-test").toFile()
    private var key: SecretKey? = null

    private fun open() = SafeDateStore(
        { folder },
        AesGcmKeyWrapper(
            "parlance.safedate.state.v1",
            { key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it } },
            { key },
        ),
    )

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun encryptedRoundTripAndUnreadableStateIsNeverReplaced() = runBlocking {
        val value = Schedule(Session(0, 7200000, 30, "PUBLIC", true, "TEST DATA", ""))
        open().update { value }
        assertEquals(value, open().load())
        val file = folder.listFiles()!!.single()
        val bytes = file.readBytes()
        assertFalse(bytes.decodeToString().contains("TEST DATA"))
        val old = key
        key = null
        assertTrue(runCatching { open().update { Schedule() } }.isFailure)
        assertArrayEquals(bytes, file.readBytes())
        key = old
        file.writeBytes(bytes.copyOf(5))
        assertTrue(runCatching { open().update { Schedule() } }.isFailure)
        assertArrayEquals(bytes.copyOf(5), file.readBytes())
    }
}
