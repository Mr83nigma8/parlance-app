package app.parlance.feature.aboutyou

import app.parlance.core.gateway.AboutNote
import app.parlance.core.security.AesGcmKeyWrapper
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA with an in-memory key in place of Android Keystore. The rest is the production store. */
class AboutYouStoreTest {
    private val folder = Files.createTempDirectory("about-you-test").toFile()
    private var key: SecretKey? = null

    private fun open() = AboutYouStore(
        { folder },
        AesGcmKeyWrapper(
            ABOUT_YOU_PURPOSE,
            { key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it } },
            { key },
        ),
        deleteKey = { key = null },
    )

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun notesAreEncryptedAndReachIdeasOnlyWhileHeLetsThem() = runBlocking {
        val store = open()
        assertTrue(store.isUnknown())
        assertTrue(store.notes().isEmpty())
        store.update { it.withAnswer(notesFrom("Basics\n- TEST plays bass\n- Swims")) }

        assertFalse("bass" in folder.listFiles()!!.single().readBytes().decodeToString())
        assertEquals(listOf(AboutNote("TEST plays bass", "Basics"), AboutNote("Swims", "Basics")), open().notes())
        assertFalse(open().isUnknown())

        store.update { it.copy(inUse = false) }
        assertTrue("Turned off, so nothing goes along", open().notes().isEmpty())
        assertFalse("But he did tell", open().isUnknown())
    }

    @Test
    fun notesThatCantBeOpenedAreNeverReplacedUntilHeDeletesThem() = runBlocking {
        open().update { it.withTyped("TEST Mine") }
        val before = folder.listFiles()!!.single().readBytes()
        key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        assertTrue(runCatching { open().load() }.isFailure)
        assertTrue(runCatching { open().update { it.withTyped("TEST New") } }.isFailure)
        assertArrayEquals(before, folder.listFiles()!!.single().readBytes())

        open().deleteAll()
        assertTrue(folder.listFiles()!!.isEmpty())
        assertNull("The key goes too", key)
        assertEquals("TEST New", open().update { it.withTyped("TEST New") }.notes.single().text)
    }

    @Test
    fun aBackupBringsThemBackAndNeverOverwritesByItself() = runBlocking {
        val part = AboutYouModule.backupPart(open())
        assertEquals("aboutyou", part.id)
        assertNull("Nothing to back up", part.export())
        val original = open().update { it.withAnswer(notesFrom("- TEST plays bass\n- Swims")) }
        val bytes = part.export()!!

        val changed = open().update { it.withTyped("TEST Since then") }
        assertFalse(part.restore(bytes))
        assertEquals(changed, open().load())
        assertTrue(part.restore(bytes, replace = true))
        assertEquals(original, open().load())
    }
}
