package app.parlance.feature.aboutyou

import android.content.Context
import app.parlance.core.gateway.AboutNote
import app.parlance.core.gateway.AboutUser
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.security.AndroidKeystoreKey
import app.parlance.core.security.KeyWrapper
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.ProviderException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private const val FILE_NAME = "parlance-about-you.bin"

/** Bound to the encrypted file. Must not change across updates. */
internal const val ABOUT_YOU_PURPOSE = "parlance.aboutyou.notes.v1"
private const val KEY_ALIAS = "parlance.aboutyou.notes"

/**
 * His notes about himself, encrypted with a key in Android Keystore, in the folder Android never backs up.
 * One for the whole app, so changes never overwrite each other. Nothing is logged.
 */
internal class AboutYouStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
    private val deleteKey: () -> Unit = {},
) : AboutUser {

    private val file by lazy { File(folder(), FILE_NAME) }
    private val mutex = Mutex()

    /** Throws when they can't be read, so nothing mistakes that for having none. */
    suspend fun load(): StoredNotes = withContext(Dispatchers.IO) { mutex.withLock { read() } }

    /** The authenticated read must succeed before anything replaces the file. */
    suspend fun update(change: (StoredNotes) -> StoredNotes): StoredNotes = withContext(Dispatchers.IO) {
        mutex.withLock {
            val before = read()
            val after = change(before)
            if (after != before) write(after)
            after
        }
    }

    /** Deletes the notes and their key, also when they can't be read any more. */
    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(File(file.parentFile, "$FILE_NAME.new").toPath())
            try {
                deleteKey()
            } catch (_: GeneralSecurityException) {
                // Gone already.
            } catch (_: ProviderException) {
                // Keystore can't be reached. Without the file the key opens nothing.
            }
            Unit
        }
    }

    override suspend fun notes(): List<AboutNote> =
        load().takeIf { it.inUse }?.notes.orEmpty().map { AboutNote(it.text, it.topic) }

    override suspend fun isUnknown(): Boolean = load().notes.isEmpty()

    private fun read(): StoredNotes {
        if (Files.notExists(file.toPath())) return StoredNotes()
        val bytes = wrapper.unwrap(file.readBytes())
        return try {
            json.decodeFromString(StoredNotes.serializer(), bytes.decodeToString(throwOnInvalidSequence = true))
        } finally {
            bytes.fill(0)
        }
    }

    private fun write(notes: StoredNotes) {
        val bytes = json.encodeToString(StoredNotes.serializer(), notes).encodeToByteArray()
        val encrypted = try {
            wrapper.wrap(bytes)
        } finally {
            bytes.fill(0)
        }
        val temporary = File(file.parentFile, "$FILE_NAME.new")
        try {
            FileOutputStream(temporary).use {
                it.write(encrypted)
                it.fd.sync()
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    override fun toString(): String = "AboutYouStore"

    internal companion object {
        val json = Json { ignoreUnknownKeys = true }

        fun onPhone(context: Context): AboutYouStore {
            val app = context.applicationContext
            val key = AndroidKeystoreKey(app, KEY_ALIAS)
            return AboutYouStore({ app.noBackupFilesDir }, AesGcmKeyWrapper(ABOUT_YOU_PURPOSE, key::existingOrNew, key::existing), key::delete)
        }
    }
}
