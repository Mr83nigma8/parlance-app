package app.parlance.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.parlance.core.common.OwnUsername
import app.parlance.core.security.AesGcmKeyWrapper
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * My usernames' store (issue #61) with Robolectric, on Android 17 (SDK 37). TEST ONLY: an ordinary
 * in-memory AES key stands in for the Android Keystore key, which can't run on the JVM; the wrapping
 * and file code is the same as on the phone. Every username here is invented.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class EncryptedMyUsernamesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var keystoreKey: SecretKey? = null
    private var keyAsked = 0
    private val file get() = File(context.noBackupFilesDir, USERNAMES_FILE_NAME)
    private val mine = listOf(OwnUsername("nightowl-social.example", "NightOwl_88"), OwnUsername("Example Chat", "Moon_Fan_7"))

    private fun newAesKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun store() = EncryptedMyUsernames(
        folder = { context.noBackupFilesDir },
        wrapper = AesGcmKeyWrapper(
            purpose = USERNAMES_PURPOSE,
            keyForWrapping = {
                keyAsked++
                keystoreKey ?: newAesKey().also { keystoreKey = it }
            },
            keyForUnwrapping = {
                keyAsked++
                keystoreKey
            },
        ),
        io = Dispatchers.Unconfined,
    )

    private fun load() = runBlocking { store().load() }

    private fun save(usernames: List<OwnUsername>) = runBlocking { store().save(usernames) }

    @After
    fun deleteTheFile() {
        file.delete()
    }

    @Test
    fun nothingSavedMeansNoUsernamesAndNoKeystoreUse() {
        assertEquals(emptyList<OwnUsername>(), load())
        assertEquals(0, keyAsked)
    }

    @Test
    fun savedUsernamesReadBackAndAreStoredOnlyEncrypted() {
        assertTrue(save(mine))

        assertEquals(mine, load())
        val bytes = file.readBytes()
        assertEquals("format version", 1, bytes[0].toInt())
        for (text in listOf("NightOwl_88", "Moon_Fan_7", "nightowl-social.example")) {
            assertFalse(text, bytes.containsSequence(text.toByteArray(Charsets.UTF_8)))
            assertFalse(text, bytes.containsSequence(text.toByteArray(Charsets.UTF_16LE)))
        }
        assertEquals(context.noBackupFilesDir.canonicalPath, file.parentFile!!.canonicalPath)
        assertFalse(File(context.noBackupFilesDir, "$USERNAMES_FILE_NAME.new").exists())
    }

    @Test
    fun usernamesAreCleanedBeforeTheyAreSaved() {
        assertTrue(save(mine + OwnUsername(" NIGHTOWL-SOCIAL.EXAMPLE ", "@nightowl_88") + OwnUsername("", "Nobody_1")))

        assertEquals(mine, load())
    }

    @Test
    fun savingNoneDeletesTheFile() {
        save(mine)

        assertTrue(save(emptyList()))

        assertFalse(file.exists())
        assertEquals(emptyList<OwnUsername>(), load())
    }

    @Test
    fun usernamesWhoseKeyIsGoneAreUnreadableAndKept() {
        save(mine)
        val saved = file.readBytes()
        keystoreKey = null

        assertNull(load())
        assertTrue("The file stays as it was", saved.contentEquals(file.readBytes()))
    }

    @Test
    fun aDamagedFileIsUnreadable() {
        file.parentFile!!.mkdirs()
        file.writeBytes(byteArrayOf(9, 1, 2, 3))

        assertNull(load())
    }
}
