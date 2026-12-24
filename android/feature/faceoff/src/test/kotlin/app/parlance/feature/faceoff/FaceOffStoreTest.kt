package app.parlance.feature.faceoff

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
class FaceOffStoreTest {
    private val folder = Files.createTempDirectory("x-faceoff-test").toFile()
    private var key: SecretKey? = null

    private fun open() = FaceOffStore(
        { folder },
        AesGcmKeyWrapper(
            "parlance.faceoff.state.v1",
            { key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it } },
            { key },
        ),
    )

    @Test
    fun backupContainsOnlyRankingsAndLeavesActiveRoundAlone() = runBlocking {
        val store = open()
        val part = RankingsBackupModule.part(store)
        val round = Round(3, Purpose.ACTIVITY, true)
        val result = Ranking(123L, Purpose.MAIN, 3, listOf(2, 1, 3), 3)
        store.update { Archive(round) }
        assertTrue(part.export() == null)
        store.update { it.copy(rankings = listOf(result)) }
        val bytes = checkNotNull(part.export())
        assertFalse(bytes.decodeToString().contains(round.id))
        store.update { Archive(round) }
        assertTrue(part.restore(bytes))
        assertEquals(Archive(round, listOf(result)), store.load())
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun encryptedRoundTripAndUnreadableStateIsNeverReplaced() = runBlocking {
        val value = Archive(Round(3, Purpose.ACTIVITY, true))
        open().update { value }
        assertEquals(value, open().load())
        val file = folder.listFiles()!!.single()
        val bytes = file.readBytes()
        assertFalse(bytes.decodeToString().contains("ACTIVITY"))
        val old = key
        key = null
        assertTrue(runCatching { open().update { Archive() } }.isFailure)
        assertArrayEquals(bytes, file.readBytes())
        key = old
        file.writeBytes(bytes.copyOf(5))
        assertTrue(runCatching { open().update { Archive() } }.isFailure)
        assertArrayEquals(bytes.copyOf(5), file.readBytes())
    }
}
