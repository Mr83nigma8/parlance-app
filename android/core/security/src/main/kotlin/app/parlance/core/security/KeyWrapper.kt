package app.parlance.core.security

import java.security.GeneralSecurityException

/** Encrypts and decrypts a small secret, such as another key, with a key that never leaves secure hardware. */
interface KeyWrapper {
    fun wrap(plain: ByteArray): ByteArray

    fun unwrap(wrapped: ByteArray): ByteArray
}

/**
 * The key that unwraps a secret is gone, for example because the app's data was cleared. Whoever
 * relies on the secret stays locked rather than make a new key over old data.
 */
class WrappingKeyUnavailableException : GeneralSecurityException("The key that unwraps this secret is gone.")
