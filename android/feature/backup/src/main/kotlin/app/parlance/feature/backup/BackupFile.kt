package app.parlance.feature.backup

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Not one of Parlance's backup files. */
internal class NotABackupException : Exception("Not a Parlance backup.")

/** The password is wrong, or the file was damaged or changed: encryption can't tell which. */
internal class WrongPasswordException : Exception("Wrong password or damaged file.")

/**
 * A backup file: the text of a backup, encrypted with AES-256-GCM under a key made from the owner's
 * password with PBKDF2-HMAC-SHA256. The Keystore can't be used here, because its keys never leave
 * the phone and a backup has to open on the next one.
 *
 * Layout: magic (8 bytes), iterations (4), salt (16), nonce (12), then the encrypted text. Everything
 * before the text is authenticated too, so none of it can be changed unnoticed.
 */
internal object BackupFile {
    const val MIN_PASSWORD_LENGTH = 10

    /** Larger than any backup [app.parlance.core.vaultexport.VaultExportCodec] writes. */
    const val MAX_FILE_BYTES = 16 * 1024 * 1024
    const val MAX_BODY_BYTES = MAX_FILE_BYTES - 56

    // Preserve the original format for legacy interoperability tests.
    fun seal(text: String, password: String, iterations: Int = ITERATIONS): ByteArray =
        encrypt(text.encodeToByteArray(), password, iterations, MAGIC)

    fun sealParts(plain: ByteArray, password: String): ByteArray =
        encrypt(plain, password, ITERATIONS, PARTS_MAGIC)

    private fun encrypt(plain: ByteArray, password: String, iterations: Int, magic: ByteArray): ByteArray {
        require(plain.size <= MAX_BODY_BYTES)
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES).put(magic).putInt(iterations).put(salt).put(nonce).array()
        try {
            return header + cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, iterations, header).doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    /** @throws NotABackupException @throws WrongPasswordException */
    fun open(file: ByteArray, password: String): String {
        val plain = decrypt(file, password)
        return try {
            plain.decodeToString(throwOnInvalidSequence = true)
        } finally {
            plain.fill(0)
        }
    }

    fun decrypt(file: ByteArray, password: String): ByteArray {
        if (!looksRight(file)) throw NotABackupException()
        val header = file.copyOf(HEADER_BYTES)
        val fields = ByteBuffer.wrap(header, MAGIC.size, HEADER_BYTES - MAGIC.size)
        val iterations = fields.getInt()
        // Not authenticated yet: a made-up number must not weaken the key or keep the phone busy.
        if (iterations !in FEWEST_ITERATIONS..MOST_ITERATIONS) throw NotABackupException()
        val salt = ByteArray(SALT_BYTES).also(fields::get)
        val nonce = ByteArray(NONCE_BYTES).also(fields::get)
        return try {
            cipher(Cipher.DECRYPT_MODE, password, salt, nonce, iterations, header)
                .doFinal(file, HEADER_BYTES, file.size - HEADER_BYTES)
        } catch (wrong: GeneralSecurityException) {
            throw WrongPasswordException()
        }
    }

    fun looksRight(file: ByteArray): Boolean =
        file.size in (HEADER_BYTES + TAG_BITS / 8)..MAX_FILE_BYTES &&
            (file.copyOf(MAGIC.size).contentEquals(MAGIC) || hasParts(file))

    fun hasParts(file: ByteArray) = file.copyOf(PARTS_MAGIC.size).contentEquals(PARTS_MAGIC)

    private fun cipher(mode: Int, password: String, salt: ByteArray, nonce: ByteArray, iterations: Int, header: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        try {
            return Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
                updateAAD(header)
            }
        } finally {
            key.fill(0)
        }
    }

    private val PARTS_MAGIC = "PARLBK02".encodeToByteArray()
    private val MAGIC = "PARLBK01".encodeToByteArray()
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val HEADER_BYTES = 8 + 4 + SALT_BYTES + NONCE_BYTES
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128

    /** OWASP's recommendation for PBKDF2-HMAC-SHA256. */
    private const val ITERATIONS = 600_000
    const val FEWEST_ITERATIONS = 100_000
    private const val MOST_ITERATIONS = 5_000_000
}
