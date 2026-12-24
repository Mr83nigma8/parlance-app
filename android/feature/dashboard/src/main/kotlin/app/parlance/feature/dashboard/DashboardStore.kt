package app.parlance.feature.dashboard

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
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Keeps [DashboardState]. */
internal interface DashboardStore {
    /** What's saved, an empty state if nothing is, or null if it can't be read. */
    suspend fun load(): DashboardState?

    /** False if it couldn't be saved, which leaves the last saved state in place. */
    suspend fun save(state: DashboardState): Boolean
}

/** The file, in the app's no-backup folder: Android backup and device transfer never copy it. */
internal const val DASHBOARD_FILE_NAME = "parlance-dashboard.bin"

/** Bound to the wrapped key and the encrypted state. They must never change: saved reminders would no longer open. */
internal const val DASHBOARD_KEY_PURPOSE = "parlance.dashboard.data-key.v1"
private const val DASHBOARD_STATE_PURPOSE = "parlance.dashboard.state.v1"

private const val DASHBOARD_KEY_ALIAS = "parlance.dashboard.key-wrapper"

/**
 * The store the app uses, under its own Android Keystore key. Nothing is touched until it's used.
 *
 * Awaiting physical-device verification: the Keystore only runs on the phone, so tests use an
 * in-memory stand-in for its key.
 */
internal fun encryptedDashboardStore(context: Context): DashboardStore {
    val appContext = context.applicationContext
    val keystoreKey = AndroidKeystoreKey(appContext, DASHBOARD_KEY_ALIAS)
    return EncryptedDashboardStore(
        folder = { appContext.noBackupFilesDir },
        wrapper = AesGcmKeyWrapper(
            purpose = DASHBOARD_KEY_PURPOSE,
            keyForWrapping = keystoreKey::existingOrNew,
            keyForUnwrapping = keystoreKey::existing,
        ),
    )
}

/**
 * One file: a format version byte, the length of the wrapped key, a data key wrapped by [wrapper],
 * then the state as JSON encrypted with that data key (AES-256-GCM). Each save makes a new data
 * key, so the slow secure hardware only ever handles 32 bytes. Saving writes a new file and renames
 * it over the old one, so a crash never leaves half a file. Nothing here logs, and errors never
 * carry what was in the file.
 */
internal class EncryptedDashboardStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : DashboardStore {

    private val file: File by lazy { File(folder(), DASHBOARD_FILE_NAME) }

    override suspend fun load(): DashboardState? = withContext(io) {
        if (!file.exists()) return@withContext DashboardState()
        guarded {
            val stored = file.readBytes()
            if (stored.size < 2 || stored[0] != FORMAT_VERSION) return@guarded null
            val bodyStart = 2 + (stored[1].toInt() and 0xFF)
            if (stored.size <= bodyStart) return@guarded null
            val key = wrapper.unwrap(stored.copyOfRange(2, bodyStart))
            val plain = bodyCipher(SecretKeySpec(key, "AES")).unwrap(stored.copyOfRange(bodyStart, stored.size))
            json.decodeFromString(DashboardState.serializer(), plain.decodeToString()).also {
                key.fill(0)
                plain.fill(0)
            }
        }
    }

    override suspend fun save(state: DashboardState): Boolean = withContext(io) {
        guarded {
            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val wrappedKey = wrapper.wrap(key.encoded)
            check(wrappedKey.size <= 0xFF)
            val plain = json.encodeToString(DashboardState.serializer(), state).encodeToByteArray()
            val body = bodyCipher(key).wrap(plain)
            plain.fill(0)
            writeAtomically(byteArrayOf(FORMAT_VERSION, wrappedKey.size.toByte()) + wrappedKey + body)
            true
        } ?: false
    }

    private fun bodyCipher(key: SecretKey) =
        AesGcmKeyWrapper(DASHBOARD_STATE_PURPOSE, keyForWrapping = { key }, keyForUnwrapping = { key })

    /** Null when the Keystore, the file or its contents fail. The file stays as it was. */
    private inline fun <T : Any> guarded(work: () -> T?): T? = try {
        work()
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: ProviderException) {
        null
    } catch (e: IOException) {
        null
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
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
            throw IOException("The reminders couldn't be stored.")
        }
    }

    private companion object {
        const val FORMAT_VERSION: Byte = 1
        val json = Json { ignoreUnknownKeys = true }
    }
}
