package app.parlance.core.vault.key

import app.parlance.core.vault.VaultKeyUnavailableException
import java.io.File
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * TEST ONLY: an ordinary in-memory AES-256 key, standing in for the Android Keystore key, which
 * can't run on the JVM. The wrapping code is the same as on the phone.
 */
private fun fakeKeystoreKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

private fun wrapperFor(key: SecretKey): AesGcmKeyWrapper =
    AesGcmKeyWrapper(keyForWrapping = { key }, keyForUnwrapping = { key })

private fun ByteArray.contains(part: ByteArray): Boolean =
    (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }

private fun failureOf(block: () -> Unit): Throwable? = runCatching(block).exceptionOrNull()

class AesGcmKeyWrapperTest {
    private val key = fakeKeystoreKey()
    private val wrapper = wrapperFor(key)
    private val databaseKey = ByteArray(SqlCipherKeys.KEY_BYTES) { (it * 7 + 3).toByte() }

    @Test
    fun unwrapsWhatItWrapped() {
        assertArrayEquals(databaseKey, wrapper.unwrap(wrapper.wrap(databaseKey)))
    }

    @Test
    fun theWrappedFormHidesTheKeyAndIsNeverTheSameTwice() {
        val first = wrapper.wrap(databaseKey)
        val second = wrapper.wrap(databaseKey)
        assertFalse(first.contentEquals(second))
        assertFalse(first.contains(databaseKey))
        // Length of the IV, a 12-byte IV, the 32-byte key and a 16-byte tag.
        assertEquals(1 + 12 + 32 + 16, first.size)
    }

    @Test
    fun anyChangedByteIsDetected() {
        val wrapped = wrapper.wrap(databaseKey)
        for (index in wrapped.indices) {
            val damaged = wrapped.copyOf()
            damaged[index] = (damaged[index].toInt() xor 0x01).toByte()
            assertTrue("byte $index", failureOf { wrapper.unwrap(damaged) } is GeneralSecurityException)
        }
    }

    @Test
    fun anotherKeyCantUnwrap() {
        val other = wrapperFor(fakeKeystoreKey())
        assertTrue(failureOf { other.unwrap(wrapper.wrap(databaseKey)) } is GeneralSecurityException)
    }

    @Test
    fun aKeyWrappedForAnotherPurposeIsRefused() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD("another purpose".toByteArray(Charsets.US_ASCII))
        val iv = cipher.iv
        val foreign = byteArrayOf(iv.size.toByte()) + iv + cipher.doFinal(databaseKey)
        assertTrue(failureOf { wrapper.unwrap(foreign) } is GeneralSecurityException)
    }

    @Test
    fun aMissingKeystoreKeyLocksTheVault() {
        val wrapped = wrapper.wrap(databaseKey)
        val keyGone = AesGcmKeyWrapper(keyForWrapping = { key }, keyForUnwrapping = { null })
        assertTrue(failureOf { keyGone.unwrap(wrapped) } is VaultKeyUnavailableException)
    }

    @Test
    fun malformedInputIsRefused() {
        listOf(ByteArray(0), byteArrayOf(12), byteArrayOf(12) + ByteArray(20), byteArrayOf(40) + ByteArray(60))
            .forEach { input -> assertTrue(failureOf { wrapper.unwrap(input) } is GeneralSecurityException) }
    }
}

class WrappedKeyFileTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val keystoreKey = fakeKeystoreKey()
    private val keyFile get() = File(folder.root, "vault-key.bin")

    private fun provider(wrapper: KeyWrapper = wrapperFor(keystoreKey)) = WrappedKeyFile(keyFile, wrapper)

    @Test
    fun theFirstUseMakesA256BitKeyAndStoresItOnlyWrapped() {
        val key = provider().databaseKey(databaseExists = false)
        assertEquals(32, key.size)
        val stored = keyFile.readBytes()
        assertEquals(1, stored[0].toInt())
        assertFalse(stored.contains(key))
        assertArrayEquals(key, provider().databaseKey(databaseExists = true))
        assertFalse(File(folder.root, "vault-key.bin.new").exists())
    }

    @Test
    fun eachNewVaultGetsADifferentKey() {
        val first = provider().databaseKey(databaseExists = false)
        val second = WrappedKeyFile(File(folder.newFolder(), "vault-key.bin"), wrapperFor(keystoreKey))
            .databaseKey(databaseExists = false)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun anExistingDatabaseNeverGetsANewKey() {
        assertTrue(failureOf { provider().databaseKey(databaseExists = true) } is VaultKeyUnavailableException)
        assertFalse(keyFile.exists())
    }

    @Test
    fun aLostKeystoreKeyLeavesTheVaultLockedAndTheFileUntouched() {
        provider().databaseKey(databaseExists = false)
        val before = keyFile.readBytes()
        val replacementKey = wrapperFor(fakeKeystoreKey())
        assertTrue(failureOf { provider(replacementKey).databaseKey(databaseExists = true) } is VaultKeyUnavailableException)
        assertArrayEquals(before, keyFile.readBytes())
    }

    @Test
    fun aDamagedKeyFileLeavesTheVaultLocked() {
        provider().databaseKey(databaseExists = false)
        val damaged = keyFile.readBytes()
        damaged[damaged.size - 1] = (damaged[damaged.size - 1].toInt() xor 0x01).toByte()
        keyFile.writeBytes(damaged)
        assertTrue(failureOf { provider().databaseKey(databaseExists = true) } is VaultKeyUnavailableException)
        assertArrayEquals(damaged, keyFile.readBytes())
    }

    @Test
    fun anUnknownFileFormatLeavesTheVaultLocked() {
        provider().databaseKey(databaseExists = false)
        val stored = keyFile.readBytes()
        stored[0] = 9
        keyFile.writeBytes(stored)
        assertTrue(failureOf { provider().databaseKey(databaseExists = true) } is VaultKeyUnavailableException)
    }

    @Test
    fun aFailedWrapStoresNothing() {
        val broken = object : KeyWrapper {
            override fun wrap(plain: ByteArray): ByteArray = throw GeneralSecurityException("test failure")

            override fun unwrap(wrapped: ByteArray): ByteArray = throw GeneralSecurityException("test failure")
        }
        assertTrue(failureOf { provider(broken).databaseKey(databaseExists = false) } is VaultKeyUnavailableException)
        assertFalse(keyFile.exists())
    }
}

class SqlCipherKeysTest {
    @Test
    fun theRawKeyFormIsXQuoteThenHexThenQuote() {
        val key = ByteArray(SqlCipherKeys.KEY_BYTES) { (it * 11 + 5).toByte() }
        val text = String(SqlCipherKeys.rawKeyPassphrase(key), Charsets.US_ASCII)
        assertEquals(67, text.length)
        assertTrue(text.startsWith("x'"))
        assertTrue(text.endsWith("'"))
        val hex = text.substring(2, 66)
        assertTrue(hex.all { it in '0'..'9' || it in 'A'..'F' })
        val decoded = ByteArray(SqlCipherKeys.KEY_BYTES) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        assertArrayEquals(key, decoded)
    }

    @Test
    fun onlyA256BitKeyIsAccepted() {
        listOf(0, 16, 31, 33, 64).forEach { size ->
            assertTrue(failureOf { SqlCipherKeys.rawKeyPassphrase(ByteArray(size)) } is IllegalArgumentException)
        }
    }
}
