package app.parlance.core.security

import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps a small secret with AES-256-GCM. On the phone the AES key lives in the Android Keystore
 * ([AndroidKeystoreKey]); JVM tests pass an ordinary in-memory key instead. The wrapped form is
 * one byte with the IV's length, the IV, then the encrypted secret and its tag.
 *
 * @param purpose names what the secret is for, such as "parlance.vault.database-key.v1". It's
 *   bound to the wrapped form as associated data, so a secret wrapped for one purpose is refused
 *   when it's offered as another.
 */
class AesGcmKeyWrapper(
    purpose: String,
    /** The key for wrapping, made if it doesn't exist yet. */
    private val keyForWrapping: () -> SecretKey,
    /** The key for unwrapping, or null if it's gone. */
    private val keyForUnwrapping: () -> SecretKey?,
) : KeyWrapper {

    private val associatedData: ByteArray = purpose.toByteArray(Charsets.US_ASCII)

    init {
        require(purpose.isNotEmpty() && purpose.all { it.code in 0x21..0x7E }) {
            "The purpose is a short name in printable ASCII."
        }
    }

    override fun wrap(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // No IV is passed in: the provider makes a fresh random one (the Keystore insists on it).
        cipher.init(Cipher.ENCRYPT_MODE, keyForWrapping())
        cipher.updateAAD(associatedData)
        val iv = cipher.iv
        val sealed = cipher.doFinal(plain)
        return byteArrayOf(iv.size.toByte()) + iv + sealed
    }

    /** @throws WrappingKeyUnavailableException if the unwrapping key is gone. */
    override fun unwrap(wrapped: ByteArray): ByteArray {
        val key = keyForUnwrapping() ?: throw WrappingKeyUnavailableException()
        val ivLength = wrapped.firstOrNull()?.toInt() ?: throw GeneralSecurityException("The wrapped secret is empty.")
        if (ivLength !in MIN_IV_BYTES..MAX_IV_BYTES || wrapped.size < 1 + ivLength + TAG_BYTES) {
            throw GeneralSecurityException("The wrapped secret is malformed.")
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, wrapped, 1, ivLength))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(wrapped, 1 + ivLength, wrapped.size - 1 - ivLength)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BYTES = 16
        const val MIN_IV_BYTES = 12
        const val MAX_IV_BYTES = 16
    }
}
