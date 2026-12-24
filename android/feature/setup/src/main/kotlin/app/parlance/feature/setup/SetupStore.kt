package app.parlance.feature.setup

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
import app.parlance.core.onboarding.*

private const val FILE_NAME = "parlance-setup.bin"
private const val PURPOSE = "parlance.setup.state.v1"

private fun wrappingKey(context: Context): KeyWrapper {
    val key = AndroidKeystoreKey(context, "parlance.setup.state")
    return AesGcmKeyWrapper(PURPOSE, key::existingOrNew, key::existing)
}

@Singleton
internal class SetupStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({ context.noBackupFilesDir }, wrappingKey(context))

    private val file by lazy { File(folder(), FILE_NAME) }
    private val mutex = Mutex()

    suspend fun load(): OnboardingPrefs = withContext(Dispatchers.IO) { mutex.withLock { read() } }

    /** The authenticated read must succeed before even a reset can replace the file. */
    suspend fun update(transform: (OnboardingPrefs) -> OnboardingPrefs): OnboardingPrefs = withContext(Dispatchers.IO) {
        mutex.withLock {
            val before = read()
            val next = transform(before)
            if (next != before) write(next)
            next
        }
    }

    private fun read(): OnboardingPrefs {
        if (Files.notExists(file.toPath())) return OnboardingPrefs()
        val bytes = wrapper.unwrap(file.readBytes())
        return try {
            val decoded = OnboardingPrefsCodec.decode(bytes.decodeToString(throwOnInvalidSequence = true))
            check(decoded is OnboardingDecodeResult.Success)
            decoded.prefs
        } finally {
            bytes.fill(0)
        }
    }

    private fun write(book: OnboardingPrefs) {
        val bytes = OnboardingPrefsCodec.encode(book).encodeToByteArray()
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
