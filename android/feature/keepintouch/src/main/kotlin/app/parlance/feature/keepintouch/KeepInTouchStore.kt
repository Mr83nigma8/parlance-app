package app.parlance.feature.keepintouch

import android.content.Context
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
import kotlinx.serialization.json.Json

private const val FILE_NAME = "parlance-keepintouch.bin"
private const val PURPOSE = "parlance.keepintouch.state.v1"

private fun wrappingKey(context: Context): KeyWrapper {
    val key = AndroidKeystoreKey(context, "parlance.keepintouch.state")
    return AesGcmKeyWrapper(PURPOSE, key::existingOrNew, key::existing)
}

@Singleton
internal class KeepInTouchStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({ context.noBackupFilesDir }, wrappingKey(context))

    private val file by lazy { File(folder(), FILE_NAME) }
    private val mutex = Mutex()

    suspend fun load(): Tracker = withContext(Dispatchers.IO) { mutex.withLock { read() } }

    /** The authenticated read must succeed before even a reset can replace the file. */
    suspend fun update(transform: (Tracker) -> Tracker): Tracker = withContext(Dispatchers.IO) {
        mutex.withLock {
            val before = read()
            val next = transform(before)
            if (next != before) write(next)
            next
        }
    }

    private fun read(): Tracker {
        if (Files.notExists(file.toPath())) return Tracker()
        val bytes = wrapper.unwrap(file.readBytes())
        return try {
            Json.decodeFromString(Tracker.serializer(), bytes.decodeToString(throwOnInvalidSequence = true))
        } finally {
            bytes.fill(0)
        }
    }

    private fun write(book: Tracker) {
        val bytes = Json.encodeToString(Tracker.serializer(), book).encodeToByteArray()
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
