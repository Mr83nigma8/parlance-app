package app.parlance.feature.backup

import android.content.Context
import android.net.Uri
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.ByteArrayOutputStream
import java.io.IOException

/** The file the owner picked, on the phone or in an app such as Google Drive. */
internal interface BackupDocuments {
    /** @throws IOException */
    fun write(document: Uri, bytes: ByteArray)

    /** At most one byte more than [limit], so the caller can tell when it's too big. @throws IOException */
    fun read(document: Uri, limit: Int): ByteArray
}

internal class PhoneBackupDocuments(private val context: Context) : BackupDocuments {
    override fun write(document: Uri, bytes: ByteArray) {
        // "wt" also shortens a longer file that was there before.
        val output = context.contentResolver.openOutputStream(document, "wt") ?: throw IOException("No file.")
        output.use { it.write(bytes) }
    }

    override fun read(document: Uri, limit: Int): ByteArray {
        val input = context.contentResolver.openInputStream(document) ?: throw IOException("No file.")
        return input.use { stream ->
            val read = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (read.size() <= limit) {
                val count = stream.read(buffer, 0, minOf(buffer.size, limit + 1 - read.size()))
                if (count < 0) break
                read.write(buffer, 0, count)
            }
            read.toByteArray()
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal object BackupModule {
    @Provides
    fun provideBackupDocuments(@ApplicationContext context: Context): BackupDocuments = PhoneBackupDocuments(context)
}
