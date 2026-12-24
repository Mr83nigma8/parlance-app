package app.parlance.feature.insights

import android.content.Context
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.security.AndroidKeystoreKey
import app.parlance.core.security.KeyWrapper
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Encrypted persistence for [StoredInsightsState]. */
internal interface InsightsStore {
    /** Returns saved state, empty state if no file exists, or null if the existing file is unreadable. */
    suspend fun load(): StoredInsightsState?

    /** Atomically encrypts and saves [state]. Returns false without touching the last good file on error. */
    suspend fun save(state: StoredInsightsState): Boolean

    /** Permanently deletes the encrypted file and its Keystore wrapping key. Returns false if file deletion fails. */
    suspend fun deleteAll(): Boolean
}

/** Stored inside `noBackupFilesDir`, excluded from Android Backup and device transfer. */
internal const val INSIGHTS_FILE_NAME = "parlance-insights.bin"

/** Bound to the wrapped data key and encrypted payload. Must not change across updates. */
internal const val INSIGHTS_KEY_PURPOSE = "parlance.insights.data-key.v1"
private const val INSIGHTS_STATE_PURPOSE = "parlance.insights.state.v1"
private const val INSIGHTS_KEY_ALIAS = "parlance.insights.key-wrapper"

/**
 * Production encrypted store backed by Android Keystore (AES-256-GCM wrapped per-save data key)
 * inside `noBackupFilesDir`. Nothing is written until the owner saves a version or result.
 *
 * Awaiting physical-device verification: Android Keystore runs on the phone, so JVM tests substitute
 * an in-memory AES key while exercising the exact same wrapping and file format.
 */
internal fun encryptedInsightsStore(context: Context): InsightsStore {
    val appContext = context.applicationContext
    val keystoreKey = AndroidKeystoreKey(appContext, INSIGHTS_KEY_ALIAS)
    return EncryptedInsightsStore(
        folder = { appContext.noBackupFilesDir },
        wrapper = AesGcmKeyWrapper(
            purpose = INSIGHTS_KEY_PURPOSE,
            keyForWrapping = keystoreKey::existingOrNew,
            keyForUnwrapping = keystoreKey::existing,
        ),
        deleteKey = keystoreKey::delete,
    )
}

/**
 * File layout: 1 format-version byte, 1 unsigned byte wrapped-key length, wrapped AES-256 data key,
 * then AES-256-GCM encrypted JSON of [StoredInsightsState]. Plaintext and data key bytes are zeroed
 * after use. Catches [LinkageError] as well as [Exception] so the screen stays usable if native or
 * Keystore libraries cannot load. Nothing is logged.
 */
internal class EncryptedInsightsStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
    private val deleteKey: () -> Unit = {},
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : InsightsStore {

    private val mutex = Mutex()
    private val file: File by lazy { File(folder(), INSIGHTS_FILE_NAME) }

    override suspend fun load(): StoredInsightsState? = mutex.withLock {
        withContext(io) {
            if (!file.exists()) return@withContext StoredInsightsState()
            guarded {
                val stored = file.readBytes()
                if (stored.size < 2 || stored[0] != FORMAT_VERSION) return@guarded null
                val bodyStart = 2 + (stored[1].toInt() and 0xFF)
                if (stored.size <= bodyStart) return@guarded null
                val key = wrapper.unwrap(stored.copyOfRange(2, bodyStart))
                val plain = try {
                    bodyCipher(SecretKeySpec(key, "AES")).unwrap(stored.copyOfRange(bodyStart, stored.size))
                } finally {
                    key.fill(0)
                }
                try {
                    json.decodeFromString(StoredInsightsState.serializer(), plain.decodeToString())
                } finally {
                    plain.fill(0)
                }
            }
        }
    }

    override suspend fun save(state: StoredInsightsState): Boolean = mutex.withLock {
        withContext(io) {
            guarded {
                val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
                val rawKey = key.encoded
                val wrappedKey = try {
                    wrapper.wrap(rawKey)
                } finally {
                    rawKey.fill(0)
                }
                check(wrappedKey.size <= 0xFF)
                val plain = json.encodeToString(StoredInsightsState.serializer(), state).encodeToByteArray()
                val body = try {
                    bodyCipher(key).wrap(plain)
                } finally {
                    plain.fill(0)
                }
                writeAtomically(byteArrayOf(FORMAT_VERSION, wrappedKey.size.toByte()) + wrappedKey + body)
                true
            } ?: false
        }
    }

    override suspend fun deleteAll(): Boolean = mutex.withLock {
        withContext(io) {
            val fileRemoved = try {
                !file.exists() || file.delete()
            } catch (_: SecurityException) {
                false
            }
            file.absoluteFile.parentFile?.let { parent ->
                val tempFile = File(parent, file.name + ".new")
                if (tempFile.exists()) tempFile.delete()
            }
            try {
                deleteKey()
            } catch (_: GeneralSecurityException) {
                // Keystore entry already absent or unavailable.
            } catch (_: ProviderException) {
                // Keystore unavailable on this device/test runtime.
            } catch (_: LinkageError) {
                // Native or Keystore library could not load.
            }
            fileRemoved
        }
    }

    private fun bodyCipher(key: SecretKey) =
        AesGcmKeyWrapper(INSIGHTS_STATE_PURPOSE, keyForWrapping = { key }, keyForUnwrapping = { key })

    private inline fun <T : Any> guarded(work: () -> T?): T? = try {
        work()
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: ProviderException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: LinkageError) {
        null
    }

    private fun writeAtomically(bytes: ByteArray) {
        val target = file
        val parent = checkNotNull(target.absoluteFile.parentFile)
        parent.mkdirs()
        val temp = File(parent, target.name + ".new")
        FileOutputStream(temp).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException("Insights file could not be stored.")
        }
    }

    override fun toString(): String = "EncryptedInsightsStore"

    internal companion object {
        const val FORMAT_VERSION: Byte = 1
        val json = Json { ignoreUnknownKeys = true }
    }
}
