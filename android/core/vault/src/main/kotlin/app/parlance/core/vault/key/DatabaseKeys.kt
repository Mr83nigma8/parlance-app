package app.parlance.core.vault.key

import app.parlance.core.security.KeyWrapper
import app.parlance.core.vault.VaultKeyUnavailableException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.SecureRandom

/** Supplies the vault database's key. */
internal fun interface DatabaseKeyProvider {
    /**
     * The database key: [SqlCipherKeys.KEY_BYTES] random bytes. The first call makes the key and
     * stores it wrapped. If [databaseExists] but no key is stored, this throws
     * [VaultKeyUnavailableException] rather than make a new key that couldn't open the old data.
     * The caller wipes the returned array when it's done with it.
     */
    fun databaseKey(databaseExists: Boolean): ByteArray
}

/**
 * The database key's purpose, bound to its wrapped form. It must never change: keys wrapped
 * before would no longer open.
 */
internal const val DATABASE_KEY_PURPOSE = "parlance.vault.database-key.v1"

/** The alias of the Android Keystore key that wraps the database key. It must never change either. */
internal const val DATABASE_KEY_WRAPPER_ALIAS = "parlance.vault.database-key-wrapper"

/**
 * Keeps the database key in [file], wrapped by [wrapper], and never in readable form. The file
 * holds a format version byte followed by the wrapped key. It's written once, atomically, and
 * never replaced: if it can't be read back, the vault stays locked.
 */
internal class WrappedKeyFile(
    private val file: File,
    private val wrapper: KeyWrapper,
    private val random: SecureRandom = SecureRandom(),
) : DatabaseKeyProvider {

    @Synchronized
    override fun databaseKey(databaseExists: Boolean): ByteArray {
        if (file.exists()) return readKey()
        if (databaseExists) throw VaultKeyUnavailableException()
        val key = ByteArray(SqlCipherKeys.KEY_BYTES)
        random.nextBytes(key)
        val wrapped = try {
            wrapper.wrap(key)
        } catch (e: GeneralSecurityException) {
            key.fill(0)
            throw VaultKeyUnavailableException(e)
        } catch (e: ProviderException) {
            key.fill(0)
            throw VaultKeyUnavailableException(e)
        }
        writeAtomically(byteArrayOf(FORMAT_VERSION) + wrapped)
        return key
    }

    private fun readKey(): ByteArray {
        val stored = file.readBytes()
        if (stored.size < 2 || stored[0] != FORMAT_VERSION) throw VaultKeyUnavailableException()
        val key = try {
            wrapper.unwrap(stored.copyOfRange(1, stored.size))
        } catch (e: GeneralSecurityException) {
            throw VaultKeyUnavailableException(e)
        } catch (e: ProviderException) {
            throw VaultKeyUnavailableException(e)
        }
        if (key.size != SqlCipherKeys.KEY_BYTES) {
            key.fill(0)
            throw VaultKeyUnavailableException()
        }
        return key
    }

    /** Writes a new file next to the old place and renames it, so a crash never leaves half a key. */
    private fun writeAtomically(bytes: ByteArray) {
        val folder = checkNotNull(file.absoluteFile.parentFile)
        folder.mkdirs()
        val temporary = File(folder, file.name + ".new")
        FileOutputStream(temporary).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (!temporary.renameTo(file)) {
            temporary.delete()
            throw IOException("The vault key couldn't be stored.")
        }
    }

    private companion object {
        const val FORMAT_VERSION: Byte = 1
    }
}

/** The form SQLCipher takes the key in. */
internal object SqlCipherKeys {
    const val KEY_BYTES = 32

    private val HEX_DIGITS = "0123456789ABCDEF".toByteArray(Charsets.US_ASCII)

    /**
     * SQLCipher's raw-key form of [key]: the ASCII text x'…' with the key as 64 hex digits.
     * SQLCipher then uses the key as it is, instead of running a password through key derivation,
     * which a random 256-bit key doesn't need.
     */
    fun rawKeyPassphrase(key: ByteArray): ByteArray {
        require(key.size == KEY_BYTES) { "The database key is $KEY_BYTES bytes." }
        val passphrase = ByteArray(KEY_BYTES * 2 + 3)
        passphrase[0] = 'x'.code.toByte()
        passphrase[1] = '\''.code.toByte()
        key.forEachIndexed { index, byte ->
            val value = byte.toInt() and 0xFF
            passphrase[2 + index * 2] = HEX_DIGITS[value ushr 4]
            passphrase[3 + index * 2] = HEX_DIGITS[value and 0x0F]
        }
        passphrase[passphrase.size - 1] = '\''.code.toByte()
        return passphrase
    }
}
