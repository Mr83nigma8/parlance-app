package app.parlance.feature.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.parlance.core.gateway.GeminiApiKey
import app.parlance.core.gateway.StoredKey
import app.parlance.core.security.AesGcmKeyWrapper
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The key store with Robolectric, on Android 17 (SDK 37). TEST ONLY: an ordinary in-memory AES key
 * stands in for the Android Keystore key, which can't run on the JVM. The wrapping and file code is
 * the same as on the phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class EncryptedGeminiKeyStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var keystoreKey: SecretKey? = null
    private val keyFile get() = File(context.noBackupFilesDir, KEY_FILE_NAME)
    private val testKey = GeminiApiKey.fromPasted(TEST_KEY_TEXT)!!

    private fun newAesKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun store() = EncryptedGeminiKeyStore(
        folder = { context.noBackupFilesDir },
        wrapper = AesGcmKeyWrapper(
            purpose = KEY_PURPOSE,
            keyForWrapping = { keystoreKey ?: newAesKey().also { keystoreKey = it } },
            keyForUnwrapping = { keystoreKey },
        ),
        deleteWrappingKey = { keystoreKey = null },
        io = Dispatchers.Unconfined,
    )

    private fun read(): StoredKey = runBlocking { store().storedKey() }

    private fun save(key: GeminiApiKey = testKey): Boolean = runBlocking { store().save(key) }

    @Test
    fun nothingSavedMeansNoKeyAndNoKeystoreUse() {
        assertEquals(StoredKey.Missing, read())
        assertEquals(null, keystoreKey)
    }

    @Test
    fun aSavedKeyReadsBackAndIsStoredOnlyEncrypted() {
        assertTrue(save())

        val stored = read() as StoredKey.Present
        assertArrayEquals(testKey.toBytes(), stored.key.toBytes())
        val bytes = keyFile.readBytes()
        assertEquals("format version", 1, bytes[0].toInt())
        assertFalse(bytes.containsSequence(TEST_KEY_TEXT.toByteArray(Charsets.UTF_8)))
        assertFalse(bytes.containsSequence(TEST_KEY_TEXT.toByteArray(Charsets.UTF_16LE)))
        assertFalse(File(context.noBackupFilesDir, "$KEY_FILE_NAME.new").exists())
    }

    @Test
    fun theKeyLivesInTheFolderAndroidBackupNeverCopies() {
        save()

        assertTrue(keyFile.exists())
        assertEquals(context.noBackupFilesDir.canonicalPath, keyFile.parentFile!!.canonicalPath)
    }

    @Test
    fun replacingAKeyKeepsOnlyTheNewOne() {
        save()
        val replacement = GeminiApiKey.fromPasted("TEST-ONLY-another-fake-key-5678")!!

        assertTrue(save(replacement))

        assertEquals("5678", (read() as StoredKey.Present).key.lastFour)
    }

    @Test
    fun removingDeletesTheFileAndTheKeystoreKey() {
        save()

        runBlocking { store().remove() }

        assertEquals(StoredKey.Missing, read())
        assertFalse(keyFile.exists())
        assertEquals("The wrapping key is deleted too", null, keystoreKey)
    }

    @Test
    fun aLostKeystoreKeyMakesTheKeyUnreadableAndLeavesTheFile() {
        save()
        val before = keyFile.readBytes()
        keystoreKey = null

        assertEquals(StoredKey.Unreadable, read())
        assertArrayEquals(before, keyFile.readBytes())
    }

    @Test
    fun aDamagedOrUnknownFileIsUnreadable() {
        save()
        val damaged = keyFile.readBytes()
        damaged[damaged.size - 1] = (damaged[damaged.size - 1].toInt() xor 0x01).toByte()
        keyFile.writeBytes(damaged)
        assertEquals(StoredKey.Unreadable, read())

        keyFile.writeBytes(byteArrayOf(9, 1, 2, 3))
        assertEquals(StoredKey.Unreadable, read())
    }

    @Test
    fun aKeyWrappedForAnotherPurposeIsRefused() {
        val aesKey = newAesKey()
        keystoreKey = aesKey
        val foreign = AesGcmKeyWrapper("parlance.vault.database-key.v1", { aesKey }, { aesKey }).wrap(testKey.toBytes())
        keyFile.parentFile!!.mkdirs()
        keyFile.writeBytes(byteArrayOf(1) + foreign)

        assertEquals(StoredKey.Unreadable, read())
    }

    @Test
    fun theStoredKeyNeverShowsInToString() {
        save()
        assertFalse(TEST_KEY_TEXT in read().toString())
    }
}
