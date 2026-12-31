package app.parlance.feature.settings

import android.content.Context
import app.parlance.core.gateway.ChatGptConnection
import app.parlance.core.gateway.ChatGptStore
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

private const val CHATGPT_FILE_NAME = "parlance-chatgpt.bin"

/** Bound to the encrypted file. Must not change across updates. */
internal const val CHATGPT_PURPOSE = "parlance.settings.chatgpt.v1"
private const val CHATGPT_KEY_ALIAS = "parlance.settings.chatgpt"

/**
 * His ChatGPT connection, encrypted with a key of its own in Android Keystore, in the folder Android never
 * backs up. Parlance's own backups leave it out too: a renewal token works once, so a copy would only break it.
 * Nothing is logged.
 */
internal class EncryptedChatGptStore(
    folder: () -> File,
    private val wrapper: KeyWrapper,
    private val deleteKey: () -> Unit = {},
) : ChatGptStore {

    private val file by lazy { File(folder(), CHATGPT_FILE_NAME) }
    private val temporary by lazy { File(file.parentFile, "$CHATGPT_FILE_NAME.new") }
    private val mutex = Mutex()

    override suspend fun load(): ChatGptConnection? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (Files.notExists(file.toPath())) return@withLock null
            val bytes = wrapper.unwrap(file.readBytes())
            try {
                json.decodeFromString(ChatGptConnection.serializer(), bytes.decodeToString(throwOnInvalidSequence = true))
            } finally {
                bytes.fill(0)
            }
        }
    }

    override suspend fun save(connection: ChatGptConnection) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val bytes = json.encodeToString(ChatGptConnection.serializer(), connection).encodeToByteArray()
            val encrypted = try {
                wrapper.wrap(bytes)
            } finally {
                bytes.fill(0)
            }
            try {
                FileOutputStream(temporary).use {
                    it.write(encrypted)
                    it.fd.sync()
                }
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temporary.delete()
            }
            Unit
        }
    }

    override suspend fun delete() = withContext(Dispatchers.IO) {
        mutex.withLock {
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(temporary.toPath())
            try {
                deleteKey()
            } catch (_: GeneralSecurityException) {
                // Gone already.
            } catch (_: ProviderException) {
                // Keystore can't be reached. Without the file the key opens nothing.
            }
        }
    }

    override fun toString(): String = "EncryptedChatGptStore"

    internal companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun onPhone(context: Context): EncryptedChatGptStore {
            val app = context.applicationContext
            val key = AndroidKeystoreKey(app, CHATGPT_KEY_ALIAS)
            return EncryptedChatGptStore({ app.noBackupFilesDir }, AesGcmKeyWrapper(CHATGPT_PURPOSE, key::existingOrNew, key::existing), key::delete)
        }
    }
}
