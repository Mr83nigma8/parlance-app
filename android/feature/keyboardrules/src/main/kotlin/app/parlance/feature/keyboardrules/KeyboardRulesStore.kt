package app.parlance.feature.keyboardrules

import android.content.Context
import app.parlance.core.keyboardprefs.FieldPolicyInput
import app.parlance.core.keyboardprefs.KeyboardDecision
import app.parlance.core.keyboardprefs.KeyboardPolicyCodec
import app.parlance.core.keyboardprefs.KeyboardPolicyDecodeResult
import app.parlance.core.keyboardprefs.KeyboardPolicyEngine
import app.parlance.core.keyboardprefs.KeyboardPolicyRules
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

/** Encrypted persistence for [KeyboardPolicyRules]. */
internal interface KeyboardRulesStore {
    /** Returns saved rules, [KeyboardPolicyRules.EMPTY] if absent, or null if the existing file is unreadable. */
    suspend fun load(): KeyboardPolicyRules?

    /** Atomically encrypts and saves [rules]. Returns false on error without touching the last good file. */
    suspend fun save(rules: KeyboardPolicyRules): Boolean

    /** Permanently deletes the encrypted file and its Keystore wrapping key. */
    suspend fun deleteAll(): Boolean
}

internal const val KEYBOARD_RULES_FILE_NAME = "parlance-keyboard-rules.bin"
internal const val KEYBOARD_RULES_KEY_PURPOSE = "parlance.keyboardrules.data-key.v1"
private const val KEYBOARD_RULES_STATE_PURPOSE = "parlance.keyboardrules.state.v1"
private const val KEYBOARD_RULES_KEY_ALIAS = "parlance.keyboardrules.key-wrapper"

/**
 * Production encrypted store backed by Android Keystore (AES-256-GCM wrapped per-save data key)
 * inside `noBackupFilesDir`.
 *
 * Awaiting physical-device verification: Android Keystore runs on the phone, so JVM tests substitute
 * an in-memory AES key while exercising the exact same wrapping and file format.
 */
internal fun encryptedKeyboardRulesStore(context: Context): KeyboardRulesStore {
    val appContext = context.applicationContext
    val keystoreKey = AndroidKeystoreKey(appContext, KEYBOARD_RULES_KEY_ALIAS)
    return EncryptedKeyboardRulesStore(
        folder = { appContext.noBackupFilesDir },
        wrapper = AesGcmKeyWrapper(
            purpose = KEYBOARD_RULES_KEY_PURPOSE,
            keyForWrapping = keystoreKey::existingOrNew,
            keyForUnwrapping = keystoreKey::existing,
        ),
        deleteKey = keystoreKey::delete,
    )
}

/**
 * File layout: 1 format-version byte, 1 unsigned byte wrapped-key length, wrapped AES-256 data key,
 * then AES-256-GCM encrypted [KeyboardPolicyCodec] schema-v1 JSON. Plaintext and key bytes are
 * zeroed after use. Catches [LinkageError] as well as [Exception]. Nothing is logged.
 */
internal class EncryptedKeyboardRulesStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
    private val deleteKey: () -> Unit = {},
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : KeyboardRulesStore {

    private val mutex = Mutex()
    private val file: File by lazy { File(folder(), KEYBOARD_RULES_FILE_NAME) }

    override suspend fun load(): KeyboardPolicyRules? = mutex.withLock {
        withContext(io) {
            if (!file.exists()) return@withContext KeyboardPolicyRules.EMPTY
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
                    when (val decoded = KeyboardPolicyCodec.decode(plain.decodeToString())) {
                        is KeyboardPolicyDecodeResult.Success -> decoded.rules
                        is KeyboardPolicyDecodeResult.Failure -> null
                    }
                } finally {
                    plain.fill(0)
                }
            }
        }
    }

    override suspend fun save(rules: KeyboardPolicyRules): Boolean = mutex.withLock {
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
                val plain = KeyboardPolicyCodec.encode(rules).encodeToByteArray()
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
        AesGcmKeyWrapper(KEYBOARD_RULES_STATE_PURPOSE, keyForWrapping = { key }, keyForUnwrapping = { key })

    private inline fun <T : Any> guarded(work: () -> T?): T? = try {
        work()
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: ProviderException) {
        null
    } catch (_: IOException) {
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
            throw IOException("Keyboard rules file could not be stored.")
        }
    }

    override fun toString(): String = "EncryptedKeyboardRulesStore"

    internal companion object {
        const val FORMAT_VERSION: Byte = 1
    }
}

/**
 * Single Hilt-bound coordinator implementing [KeyboardRules] over [KeyboardRulesStore].
 * If the encrypted file is unreadable, falls back conservatively to [KeyboardPolicyRules.EMPTY]
 * so sensitive fields and default-sensitive apps remain blocked.
 */
internal class KeyboardRulesRepository(
    private val store: KeyboardRulesStore,
) : KeyboardRules {

    private val mutex = Mutex()

    suspend fun load(): KeyboardPolicyRules? = mutex.withLock { store.load() }

    suspend fun save(rules: KeyboardPolicyRules): Boolean = mutex.withLock { store.save(rules) }

    suspend fun deleteAll(): Boolean = mutex.withLock { store.deleteAll() }

    override suspend fun currentRules(): KeyboardPolicyRules = try {
        load() ?: KeyboardPolicyRules.EMPTY
    } catch (_: LinkageError) {
        KeyboardPolicyRules.EMPTY
    } catch (_: Exception) {
        KeyboardPolicyRules.EMPTY
    }

    override suspend fun evaluate(
        packageName: String,
        field: FieldPolicyInput,
        nowEpochMillis: Long,
    ): KeyboardDecision {
        val rules = currentRules()
        return KeyboardPolicyEngine.evaluate(
            packageName = packageName,
            field = field,
            rules = rules,
            nowEpochMillis = nowEpochMillis,
        )
    }

    override fun toString(): String = "KeyboardRulesRepository"
}
