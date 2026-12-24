package app.parlance.feature.dates

import app.parlance.core.model.ConnectionId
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
class IdeaStoreTest {
    private val folder = Files.createTempDirectory("x-dates-test").toFile()
    private val id = ConnectionId.random()
    private var key: SecretKey? = null

    private fun open() = IdeaStore(
        { folder },
        AesGcmKeyWrapper(
            "parlance.dates.lists.v1",
            { key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it } },
            { key },
        ),
    )

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun backupDropsUnrestoredPeopleAndKeepsGeneralMarksSeparate() = runBlocking {
        val store = open()
        val fresh = ConnectionId.random()
        val part = DateIdeasBackupModule.part(store)
        store.set(null, "TEST DATA general", Mark.SAVED)
        store.set(id, "TEST DATA first", Mark.DONE)
        store.set(ConnectionId.random(), "TEST DATA other", Mark.DISMISSED)
        val bytes = checkNotNull(part.export())
        assertTrue(part.restore(bytes, mapOf(id.value to fresh.value), replace = true))
        assertEquals(setOf("", fresh.value), store.forBackup().lists.keys)
        assertEquals(mapOf("TEST DATA general" to Mark.SAVED), store.load(null).byTitle)
        assertEquals(mapOf("TEST DATA first" to Mark.DONE), store.load(fresh).byTitle)
    }

    @Test
    fun listsAreEncryptedAndScopedAcrossRestartsAndChanges() = runBlocking {
        val other = ConnectionId.random()
        assertEquals(Marks(), open().load(null))
        assertTrue(folder.listFiles()!!.isEmpty())
        open().set(id, "Bookstore browsing", Mark.SAVED)
        open().set(other, "Bookstore browsing", Mark.DISMISSED)
        open().set(null, "Museum visit", Mark.DONE)
        assertEquals(Mark.SAVED, open().load(id).byTitle["Bookstore browsing"])
        assertEquals(Mark.DISMISSED, open().load(other).byTitle["Bookstore browsing"])
        assertEquals(mapOf("Museum visit" to Mark.DONE), open().load(null).byTitle)
        val contents = folder.listFiles()!!.single().readBytes().decodeToString()
        for (text in listOf(id.value, other.value, "Bookstore browsing", "Museum visit", "DISMISSED")) {
            assertFalse(contents.contains(text))
        }
        open().set(id, "Bookstore browsing", null)
        assertEquals(Marks(), open().load(id))
        assertEquals(Mark.DISMISSED, open().load(other).byTitle["Bookstore browsing"])
    }

    @Test
    fun lostKeyOrDamagedFileDoesNotCauseReplacement() = runBlocking {
        open().set(id, "Bookstore browsing", Mark.SAVED)
        val file = folder.listFiles()!!.single()
        val original = file.readBytes()
        val oldKey = key
        key = null
        assertTrue(runCatching { open().load(id) }.isFailure)
        assertTrue(runCatching { open().set(null, "Museum visit", Mark.DONE) }.isFailure)
        assertArrayEquals(original, file.readBytes())

        key = oldKey
        val broken = original.copyOf(5)
        file.writeBytes(broken)
        assertTrue(runCatching { open().set(id, "Museum visit", Mark.SAVED) }.isFailure)
        assertArrayEquals(broken, file.readBytes())
    }
}
