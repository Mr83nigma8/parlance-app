package app.parlance.feature.topics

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

/** Encrypted persistence for [StoredTopicsMarks] (opaque person IDs and prompt IDs only). */
internal interface TopicsStore {
    suspend fun load(): StoredTopicsMarks?
    suspend fun save(marks: StoredTopicsMarks): Boolean
    suspend fun deleteAll(): Boolean
}

internal const val TOPICS_FILE_NAME = "parlance-topics.bin"
internal const val TOPICS_KEY_PURPOSE = "parlance.topics.data-key.v1"
private const val TOPICS_STATE_PURPOSE = "parlance.topics.state.v1"
private const val TOPICS_KEY_ALIAS = "parlance.topics.key-wrapper"

/**
 * Production encrypted store backed by Android Keystore (AES-256-GCM wrapped per-save data key)
 * inside `noBackupFilesDir`.
 *
 * Awaiting physical-device verification: Android Keystore runs on the phone, so JVM tests substitute
 * an in-memory AES key while exercising the exact same wrapping and file format.
 */
internal fun encryptedTopicsStore(context: Context): TopicsStore {
    val appContext = context.applicationContext
    val keystoreKey = AndroidKeystoreKey(appContext, TOPICS_KEY_ALIAS)
    return EncryptedTopicsStore(
        folder = { appContext.noBackupFilesDir },
        wrapper = AesGcmKeyWrapper(
            purpose = TOPICS_KEY_PURPOSE,
            keyForWrapping = keystoreKey::existingOrNew,
            keyForUnwrapping = keystoreKey::existing,
        ),
        deleteKey = keystoreKey::delete,
    )
}

/**
 * File layout: 1 format-version byte, 1 unsigned byte wrapped-key length, wrapped AES-256 data key,
 * then AES-256-GCM encrypted JSON of [StoredTopicsMarks]. Plaintext and key bytes are zeroed after
 * use. Catches [LinkageError] as well as [Exception]. Nothing is logged.
 */
internal class EncryptedTopicsStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
    private val deleteKey: () -> Unit = {},
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : TopicsStore {

    private val mutex = Mutex()
    private val file: File by lazy { File(folder(), TOPICS_FILE_NAME) }

    override suspend fun load(): StoredTopicsMarks? = mutex.withLock {
        withContext(io) {
            if (!file.exists()) return@withContext StoredTopicsMarks()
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
                    json.decodeFromString(StoredTopicsMarks.serializer(), plain.decodeToString())
                } finally {
                    plain.fill(0)
                }
            }
        }
    }

    override suspend fun save(marks: StoredTopicsMarks): Boolean = mutex.withLock {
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
                val plain = json.encodeToString(StoredTopicsMarks.serializer(), marks).encodeToByteArray()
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
                // Already absent or unavailable.
            } catch (_: ProviderException) {
                // Keystore unavailable on this device/test runtime.
            } catch (_: LinkageError) {
                // Native or Keystore library could not load.
            }
            fileRemoved
        }
    }

    private fun bodyCipher(key: SecretKey) =
        AesGcmKeyWrapper(TOPICS_STATE_PURPOSE, keyForWrapping = { key }, keyForUnwrapping = { key })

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
            throw IOException("Topics marks file could not be stored.")
        }
    }

    override fun toString(): String = "EncryptedTopicsStore"

    internal companion object {
        const val FORMAT_VERSION: Byte = 1
        val json = Json { ignoreUnknownKeys = true }
    }
}
