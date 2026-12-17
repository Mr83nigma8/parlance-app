package app.parlance.core.vault.key

import app.parlance.core.vault.VaultKeyUnavailableException
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps the database key with AES-256-GCM. On the phone the AES key lives in the Android Keystore
 * ([AndroidKeystoreKey]); JVM tests pass an ordinary in-memory key instead. The wrapped form is
 * one byte with the IV's length, the IV, then the encrypted key and its tag. The associated data
 * ties a wrapped key to this one purpose.
 */
internal class AesGcmKeyWrapper(
    /** The key for wrapping, made if it doesn't exist yet. */
    private val keyForWrapping: () -> SecretKey,
    /** The key for unwrapping, or null if it's gone. */
    private val keyForUnwrapping: () -> SecretKey?,
) : KeyWrapper {

    override fun wrap(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // No IV is passed in: the provider makes a fresh random one (the Keystore insists on it).
        cipher.init(Cipher.ENCRYPT_MODE, keyForWrapping())
        cipher.updateAAD(ASSOCIATED_DATA)
        val iv = cipher.iv
        val sealed = cipher.doFinal(plain)
        return byteArrayOf(iv.size.toByte()) + iv + sealed
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        val key = keyForUnwrapping() ?: throw VaultKeyUnavailableException()
        val ivLength = wrapped.firstOrNull()?.toInt() ?: throw GeneralSecurityException("The wrapped key is empty.")
        if (ivLength !in MIN_IV_BYTES..MAX_IV_BYTES || wrapped.size < 1 + ivLength + TAG_BYTES) {
            throw GeneralSecurityException("The wrapped key is malformed.")
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, wrapped, 1, ivLength))
        cipher.updateAAD(ASSOCIATED_DATA)
        return cipher.doFinal(wrapped, 1 + ivLength, wrapped.size - 1 - ivLength)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BYTES = 16
        const val MIN_IV_BYTES = 12
        const val MAX_IV_BYTES = 16
        val ASSOCIATED_DATA = "parlance.vault.database-key.v1".toByteArray(Charsets.US_ASCII)
    }
}
