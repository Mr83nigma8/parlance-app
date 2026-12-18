package app.parlance.feature.settings

import android.content.Context
import app.parlance.core.gateway.GeminiApiKey
import app.parlance.core.gateway.GeminiKeySource
import app.parlance.core.gateway.StoredKey
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.security.AndroidKeystoreKey
import app.parlance.core.security.KeyWrapper
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The owner's Gemini API key, saved encrypted on the phone. */
interface GeminiKeyStore : GeminiKeySource {
    /** Saves [key], replacing any saved one. False if it couldn't be stored. */
    suspend fun save(key: GeminiApiKey): Boolean

    /** Deletes the saved key, and the Keystore key that wrapped it, so no copy can ever be unwrapped. */
    suspend fun remove()
}

/** The key's file, in the app's no-backup folder: Android backup and device transfer never copy it. */
internal const val KEY_FILE_NAME = "parlance-gemini-key.bin"

/** The purpose bound to the wrapped key. It must never change: a saved key would no longer open. */
internal const val KEY_PURPOSE = "parlance.settings.gemini-api-key.v1"

/** The Android Keystore key that wraps the API key; X Vault's database key has its own. */
internal const val WRAPPING_KEY_ALIAS = "parlance.settings.gemini-key-wrapper"

/**
 * The store the app uses: AES-256-GCM under a non-exportable Android Keystore key (shared code with
 * X Vault, in :core:security). Making it does no work; files and the Keystore are touched on first use.
 *
 * Awaiting physical-device verification: the Keystore only runs on the phone, so tests use an
 * in-memory stand-in for its key.
 */
internal fun encryptedGeminiKeyStore(context: Context): GeminiKeyStore {
    val appContext = context.applicationContext
    val keystoreKey = AndroidKeystoreKey(appContext, WRAPPING_KEY_ALIAS)
    return EncryptedGeminiKeyStore(
        folder = { appContext.noBackupFilesDir },
        wrapper = AesGcmKeyWrapper(
            purpose = KEY_PURPOSE,
            keyForWrapping = keystoreKey::existingOrNew,
            keyForUnwrapping = keystoreKey::existing,
        ),
        deleteWrappingKey = keystoreKey::delete,
    )
}

/**
 * Keeps the API key in one file: a format version byte, then the key wrapped by [wrapper]. The key
 * is never written in readable form. Saving writes a new file and renames it over the old one, so a
 * crash never leaves half a key. Nothing here logs, and errors never carry the key.
 */
internal class EncryptedGeminiKeyStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
    private val deleteWrappingKey: () -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : GeminiKeyStore {

    private val file: File by lazy { File(folder(), KEY_FILE_NAME) }
    private val lock = Mutex()

    override suspend fun storedKey(): StoredKey = withContext(io) {
        lock.withLock { read() }
    }

    override suspend fun save(key: GeminiApiKey): Boolean = withContext(io) {
        lock.withLock {
            val plain = key.toBytes()
            try {
                writeAtomically(byteArrayOf(FORMAT_VERSION) + wrapper.wrap(plain))
                true
            } catch (e: GeneralSecurityException) {
                false
            } catch (e: ProviderException) {
                false
            } catch (e: IOException) {
                false
            } finally {
                plain.fill(0)
            }
        }
    }

    override suspend fun remove() {
        withContext(io) {
            lock.withLock {
                file.delete()
                try {
                    deleteWrappingKey()
                } catch (e: GeneralSecurityException) {
                    // The file is gone, which is what matters; a leftover Keystore key unlocks nothing.
                } catch (e: ProviderException) {
                    // As above.
                }
            }
        }
    }

    private fun read(): StoredKey {
        if (!file.exists()) return StoredKey.Missing
        return try {
            val stored = file.readBytes()
            if (stored.size < 2 || stored[0] != FORMAT_VERSION) return StoredKey.Unreadable
            val plain = wrapper.unwrap(stored.copyOfRange(1, stored.size))
            try {
                GeminiApiKey.fromStored(plain)?.let { StoredKey.Present(it) } ?: StoredKey.Unreadable
            } finally {
                plain.fill(0)
            }
        } catch (e: GeneralSecurityException) {
            // Includes a Keystore key that's gone: the file stays, and the person can paste the key again.
            StoredKey.Unreadable
        } catch (e: ProviderException) {
            StoredKey.Unreadable
        } catch (e: IOException) {
            StoredKey.Unreadable
        }
    }

    private fun writeAtomically(bytes: ByteArray) {
        val target = file
        val folder = checkNotNull(target.absoluteFile.parentFile)
        folder.mkdirs()
        val temporary = File(folder, target.name + ".new")
        FileOutputStream(temporary).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (!temporary.renameTo(target)) {
            temporary.delete()
            throw IOException("The key couldn't be stored.")
        }
    }

    private companion object {
        const val FORMAT_VERSION: Byte = 1
    }
}
