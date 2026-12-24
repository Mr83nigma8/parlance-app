package app.parlance.feature.keepintouch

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
class KeepInTouchStoreTest {
    private val folder = Files.createTempDirectory("x-keepintouch-test").toFile()
    private var key: SecretKey? = null

    private fun open() = KeepInTouchStore(
        { folder },
        AesGcmKeyWrapper(
            "parlance.keepintouch.state.v1",
            { key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it } },
            { key },
        ),
    )

    @Test
    fun turnsAndShownFollowOnlyRestoredIds() = runBlocking {
        val store = open()
        val part = KeepInTouchBackupModule.part(store)
        val first = Turn(123L, 1)
        val second = Turn(456L, 2)
        val original = Tracker(mapOf("old" to first, "lost" to second), shown = setOf("old", "lost"))
        store.update { original }
        val bytes = checkNotNull(part.export())
        val ids = mapOf("old" to "new")
        assertFalse(part.restore(bytes, ids))
        assertFalse(part.restore(bytes, emptyMap(), replace = true))
        assertEquals(original, store.load())
        assertTrue(part.restore(bytes, ids, replace = true))
        assertEquals(Tracker(mapOf("new" to first), shown = setOf("new")), store.load())
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun encryptedRoundTripAndUnreadableStateIsNeverReplaced() = runBlocking {
        val value = Tracker(mapOf("test-person" to Turn(123L, 1)))
        open().update { value }
        assertEquals(value, open().load())
        val file = folder.listFiles()!!.single()
        val bytes = file.readBytes()
        assertFalse(bytes.decodeToString().contains("test-person"))
        val old = key
        key = null
        assertTrue(runCatching { open().update { Tracker() } }.isFailure)
        assertArrayEquals(bytes, file.readBytes())
        key = old
        file.writeBytes(bytes.copyOf(5))
        assertTrue(runCatching { open().update { Tracker() } }.isFailure)
        assertArrayEquals(bytes.copyOf(5), file.readBytes())
    }
}
