package app.parlance.feature.faceoff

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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private const val FILE_NAME = "parlance-faceoff.bin"
private const val PURPOSE = "parlance.faceoff.state.v1"

private fun wrappingKey(context: Context): KeyWrapper {
    val key = AndroidKeystoreKey(context, "parlance.faceoff.state")
    return AesGcmKeyWrapper(PURPOSE, key::existingOrNew, key::existing)
}

@Singleton
internal class FaceOffStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({ context.noBackupFilesDir }, wrappingKey(context))

    private val file by lazy { File(folder(), FILE_NAME) }
    private val mutex = Mutex()

    /** Reading a backup preview must never clean up files. */
    suspend fun rankingsForBackup(): List<Ranking> = withContext(Dispatchers.IO) { mutex.withLock { read().rankings } }

    suspend fun load(): Archive = withContext(Dispatchers.IO) { mutex.withLock { read().also(::clean) } }

    /** The authenticated read must succeed before even a reset can replace the file. */
    suspend fun update(transform: (Archive) -> Archive): Archive = withContext(Dispatchers.IO) {
        mutex.withLock {
            val before = read()
            val next = transform(before)
            if (next != before) write(next)
            next
        }
    }

    private val directory by lazy { File(file.parentFile, "faceoff-copies") }

    /** Photos are written once. Only the small index changes on a pick or undo. */
    suspend fun begin(round: Round, encode: (Int) -> ByteArray): Archive = withContext(Dispatchers.IO) {
        mutex.withLock {
            val old = read()
            check(old.active == null)
            val folder = File(directory, round.id)
            check(folder.mkdirs())
            var committed = false
            try {
                for (index in 1..round.count) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val jpeg = encode(index)
                    try {
                        FileOutputStream(File(folder, index.toString())).use {
                            it.write(wrapper.wrap(jpeg))
                            it.fd.sync()
                        }
                    } finally {
                        jpeg.fill(0)
                    }
                }
                val next = old.copy(active = round)
                write(next)
                committed = true
                next
            } finally {
                if (!committed) folder.deleteRecursively()
            }
        }
    }

    suspend fun photo(round: Round, number: Int, small: Boolean = false): android.graphics.Bitmap = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(read().active?.id == round.id && number in 1..round.count)
            val bytes = wrapper.unwrap(File(File(directory, round.id), number.toString()).readBytes())
            try {
                val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = if (small) 4 else 1 }
                checkNotNull(android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
            } finally {
                bytes.fill(0)
            }
        }
    }

    suspend fun closeRound(round: Round, save: Boolean): Archive = withContext(Dispatchers.IO) {
        mutex.withLock {
            val old = read()
            check(old.active == round && !round.locked)
            val next = if (save) Archive(null, listOf(round.finish(System.currentTimeMillis())) + old.rankings)
            else Archive(null, old.rankings)
            write(next)
            clean(next)
            next
        }
    }

    /** Finish cleanup after an interrupted import or close, only after authenticating the index. */
    private fun clean(archive: Archive) {
        if (!directory.exists()) return
        for (child in checkNotNull(directory.listFiles())) {
            if (child.name != archive.active?.id) check(child.deleteRecursively())
        }
    }

    private fun read(): Archive {
        if (Files.notExists(file.toPath())) return Archive()
        val bytes = wrapper.unwrap(file.readBytes())
        return try {
            Json.decodeFromString(Archive.serializer(), bytes.decodeToString(throwOnInvalidSequence = true))
        } finally {
            bytes.fill(0)
        }
    }

    private fun write(book: Archive) {
        val bytes = Json.encodeToString(Archive.serializer(), book).encodeToByteArray()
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
