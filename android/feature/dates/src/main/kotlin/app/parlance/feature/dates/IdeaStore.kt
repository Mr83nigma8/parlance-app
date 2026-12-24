package app.parlance.feature.dates

import android.content.Context
import app.parlance.core.model.ConnectionId
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.security.AndroidKeystoreKey
import app.parlance.core.security.KeyWrapper
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal enum class Mark { SAVED, DISMISSED, DONE }

/** Catalog titles only. Even the list of activities someone picked stays out of diagnostics. */
@Serializable
internal data class Marks(val byTitle: Map<String, Mark> = emptyMap()) {
    override fun toString() = "Marks()"
}

@Serializable
internal data class Book(val lists: Map<String, Marks> = emptyMap()) {
    override fun toString() = "Book()"
}

private const val FILE_NAME = "parlance-dates.bin"
private const val PURPOSE = "parlance.dates.lists.v1"

private fun wrappingKey(context: Context): KeyWrapper {
    val key = AndroidKeystoreKey(context, "parlance.dates.lists")
    return AesGcmKeyWrapper(PURPOSE, key::existingOrNew, key::existing)
}

/**
 * Never store the person's name, interests, filters or checklist. The empty key is the list
 * without a person, distinct from every X Vault UUID. Only the requested list leaves the store.
 * Awaiting physical-device verification of the Android Keystore.
 */
@Singleton
internal class IdeaStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({ context.noBackupFilesDir }, wrappingKey(context))

    private val file by lazy { File(folder(), FILE_NAME) }
    private val mutex = Mutex()

    suspend fun load(id: ConnectionId?): Marks = withContext(Dispatchers.IO) {
        mutex.withLock { read().lists[id?.value.orEmpty()] ?: Marks() }
    }

    /** Re-read under the same lock before changing anything. Never replace an unreadable file. */
    suspend fun set(id: ConnectionId?, title: String, mark: Mark?): Marks = withContext(Dispatchers.IO) {
        mutex.withLock {
            val key = id?.value.orEmpty()
            val lists = read().lists.toMutableMap()
            val titles = lists[key]?.byTitle.orEmpty().toMutableMap()
            if (mark == null) titles.remove(title) else titles[title] = mark
            val updated = Marks(titles)
            if (titles.isEmpty()) lists.remove(key) else lists[key] = updated
            write(Book(lists))
            updated
        }
    }

    internal suspend fun forBackup(): Book = withContext(Dispatchers.IO) { mutex.withLock { read() } }

    internal suspend fun restore(book: Book): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            read() // Refuse to overwrite an unreadable store.
            write(book)
            true
        }
    }

    private fun read(): Book {
        if (Files.notExists(file.toPath())) return Book()
        val bytes = wrapper.unwrap(file.readBytes())
        return try {
            Json.decodeFromString(Book.serializer(), bytes.decodeToString(throwOnInvalidSequence = true))
        } finally {
            bytes.fill(0)
        }
    }

    private fun write(book: Book) {
        val bytes = Json.encodeToString(Book.serializer(), book).encodeToByteArray()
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
}
