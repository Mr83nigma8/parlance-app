package app.parlance.feature.settings

import android.content.Context
import app.parlance.core.common.MyUsernames
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.Usernames
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.security.AndroidKeystoreKey
import app.parlance.core.security.KeyWrapper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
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

/** The owner's usernames' file, in the app's no-backup folder: Android backup and device transfer never copy it. */
internal const val USERNAMES_FILE_NAME = "parlance-my-usernames.bin"

/** The purpose bound to the wrapped list. It must never change: saved usernames would no longer open. */
internal const val USERNAMES_PURPOSE = "parlance.settings.my-usernames.v1"

/** The Android Keystore key that wraps them; the Gemini key and X Vault each have their own. */
internal const val USERNAMES_KEY_ALIAS = "parlance.settings.usernames-wrapper"

/**
 * The store the app uses for My usernames (issue #61): AES-256-GCM under a non-exportable Android
 * Keystore key, as for the Gemini key (:core:security). Making it does no work; files and the
 * Keystore are touched on first use, and a phone with no usernames saved never touches the Keystore.
 *
 * Awaiting physical-device verification: the Keystore only runs on the phone, so tests use an
 * in-memory stand-in for its key.
 */
internal fun encryptedMyUsernames(context: Context): MyUsernames {
    val appContext = context.applicationContext
    val keystoreKey = AndroidKeystoreKey(appContext, USERNAMES_KEY_ALIAS)
    return EncryptedMyUsernames(
        folder = { appContext.noBackupFilesDir },
        wrapper = AesGcmKeyWrapper(
            purpose = USERNAMES_PURPOSE,
            keyForWrapping = keystoreKey::existingOrNew,
            keyForUnwrapping = keystoreKey::existing,
        ),
    )
}

/**
 * Keeps the owner's usernames in one file: a format version byte, then the list wrapped by
 * [wrapper], never in readable form. The list is each platform and username as UTF-8, after a count.
 * Saving writes a new file and renames it over the old one, so a crash never leaves half a list;
 * saving an empty list deletes the file. Nothing here logs, and errors never carry a username.
 */
internal class EncryptedMyUsernames(
    folder: () -> File,
    private val wrapper: KeyWrapper,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : MyUsernames {

    private val file: File by lazy { File(folder(), USERNAMES_FILE_NAME) }
    private val lock = Mutex()

    override suspend fun load(): List<OwnUsername>? = withContext(io) {
        lock.withLock { read() }
    }

    override suspend fun save(usernames: List<OwnUsername>): Boolean = withContext(io) {
        lock.withLock {
            val cleaned = Usernames.clean(usernames)
            if (cleaned.isEmpty()) {
                file.delete()
                return@withLock !file.exists()
            }
            val plain = encode(cleaned)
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

    private fun read(): List<OwnUsername>? {
        if (!file.exists()) return emptyList()
        return try {
            val stored = file.readBytes()
            if (stored.size < 2 || stored[0] != FORMAT_VERSION) return null
            val plain = wrapper.unwrap(stored.copyOfRange(1, stored.size))
            try {
                decode(plain)
            } finally {
                plain.fill(0)
            }
        } catch (e: GeneralSecurityException) {
            // Includes a Keystore key that's gone: the file stays, and nothing is written over it.
            null
        } catch (e: ProviderException) {
            null
        } catch (e: IOException) {
            null
        }
    }

    private fun encode(usernames: List<OwnUsername>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(usernames.size)
            for (entry in usernames) {
                out.writeUTF(entry.platform)
                out.writeUTF(entry.username)
            }
        }
        return bytes.toByteArray()
    }

    /** The list, or null if it isn't one this version wrote. */
    private fun decode(plain: ByteArray): List<OwnUsername>? {
        DataInputStream(ByteArrayInputStream(plain)).use { input ->
            val count = input.readInt()
            if (count !in 0..Usernames.MAX_SAVED) return null
            val usernames = List(count) { OwnUsername(input.readUTF(), input.readUTF()) }
            return Usernames.clean(usernames)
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
            throw IOException("The usernames couldn't be stored.")
        }
    }

    private companion object {
        const val FORMAT_VERSION: Byte = 1
    }
}
