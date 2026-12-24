package app.parlance.feature.voice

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

/** Encrypted persistence for [StoredVoiceLibrary]. */
internal interface VoiceStore {
    /** Returns the saved library, an empty library if nothing is saved, or null if unreadable. */
    suspend fun load(): StoredVoiceLibrary?

    /** Saves [library] encrypted atomically. Returns false on error without touching the last good file. */
    suspend fun save(library: StoredVoiceLibrary): Boolean

    /** Permanently deletes the encrypted file and its wrapping key. Returns false if file deletion failed. */
    suspend fun deleteAll(): Boolean
}

/** Stored inside `noBackupFilesDir`, excluded from Android Backup and device transfer. */
internal const val VOICE_FILE_NAME = "parlance-voice-styles.bin"

/** Bound to the wrapped data key and encrypted payload. Must not change across updates. */
internal const val VOICE_KEY_PURPOSE = "parlance.voice.data-key.v1"
private const val VOICE_STATE_PURPOSE = "parlance.voice.state.v1"
private const val VOICE_KEY_ALIAS = "parlance.voice.key-wrapper"

/**
 * Production encrypted store backed by Android Keystore (AES-256-GCM wrapped per-save data key)
 * inside `noBackupFilesDir`. Nothing is touched until the owner saves a style.
 *
 * Awaiting physical-device verification: Android Keystore runs on the phone, so JVM tests substitute
 * an in-memory AES key while exercising the exact same wrapping and file format.
 */
internal fun encryptedVoiceStore(context: Context): VoiceStore {
    val appContext = context.applicationContext
    val keystoreKey = AndroidKeystoreKey(appContext, VOICE_KEY_ALIAS)
    return EncryptedVoiceStore(
        folder = { appContext.noBackupFilesDir },
        wrapper = AesGcmKeyWrapper(
            purpose = VOICE_KEY_PURPOSE,
            keyForWrapping = keystoreKey::existingOrNew,
            keyForUnwrapping = keystoreKey::existing,
        ),
        deleteKey = keystoreKey::delete,
    )
}

/**
 * File layout: 1 format-version byte, 1 unsigned byte wrapped-key length, wrapped AES-256 data key,
 * then AES-256-GCM encrypted JSON of [StoredVoiceLibrary]. Plaintext and data key bytes are zeroed
 * after use. Nothing is logged.
 */
internal class EncryptedVoiceStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
    private val deleteKey: () -> Unit = {},
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : VoiceStore {

    private val file: File by lazy { File(folder(), VOICE_FILE_NAME) }

    override suspend fun load(): StoredVoiceLibrary? = withContext(io) {
        if (!file.exists()) return@withContext StoredVoiceLibrary()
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
                json.decodeFromString(StoredVoiceLibrary.serializer(), plain.decodeToString())
            } finally {
                plain.fill(0)
            }
        }
    }

    override suspend fun save(library: StoredVoiceLibrary): Boolean = withContext(io) {
        guarded {
            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val rawKey = key.encoded
            val wrappedKey = try {
                wrapper.wrap(rawKey)
            } finally {
                rawKey.fill(0)
            }
            check(wrappedKey.size <= 0xFF)
            val plain = json.encodeToString(StoredVoiceLibrary.serializer(), library).encodeToByteArray()
            val body = try {
                bodyCipher(key).wrap(plain)
            } finally {
                plain.fill(0)
            }
            writeAtomically(byteArrayOf(FORMAT_VERSION, wrappedKey.size.toByte()) + wrappedKey + body)
            true
        } ?: false
    }

    override suspend fun deleteAll(): Boolean = withContext(io) {
        val fileRemoved = !file.exists() || file.delete()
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
        }
        fileRemoved
    }

    private fun bodyCipher(key: SecretKey) =
        AesGcmKeyWrapper(VOICE_STATE_PURPOSE, keyForWrapping = { key }, keyForUnwrapping = { key })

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
            throw IOException("Voice style file could not be stored.")
        }
    }

    internal companion object {
        const val FORMAT_VERSION: Byte = 1
        val json = Json { ignoreUnknownKeys = true }
    }
}

/**
 * Single app-wide coordinator over [VoiceStore], serializing reads/writes and serving
 * [VoiceStyleSource.guidance] for future reply integration.
 */
internal class VoiceStyleRepository(
    private val store: VoiceStore,
) : VoiceStyleSource {

    private val mutex = Mutex()

    suspend fun load(): StoredVoiceLibrary? = mutex.withLock { store.load() }

    suspend fun save(library: StoredVoiceLibrary): Boolean = mutex.withLock { store.save(library) }

    suspend fun deleteAll(): Boolean = mutex.withLock { store.deleteAll() }

    override suspend fun guidance(context: String?): String? {
        val library = load() ?: return null
        if (library.paused || library.styles.isEmpty()) return null
        val requestedKey = context?.let(VoicePresets::normalizeKey)?.takeIf { it.isNotEmpty() }
        val chosen = when {
            requestedKey != null -> library.styles.firstOrNull { it.key == requestedKey }
            else -> {
                val active = library.activeStyleKey
                library.styles.firstOrNull { it.key == active }
                    ?: library.styles.firstOrNull { it.profile.messageCount > 0 }
            }
        } ?: return null
        return VoiceSummary.guidanceFor(chosen)
    }

    override fun toString(): String = "VoiceStyleRepository"
}
