package app.parlance.feature.photos

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Saves a photo to the phone's gallery, only when the owner taps Save. */
interface PhotoGallery {
    /** Whether [jpeg] was saved as [name]. One at a time, so a lineup is never in memory all at once. */
    suspend fun save(jpeg: ByteArray, name: String): Boolean
}

/** Adds photos to Pictures/Parlance. Android needs no permission for an app to add its own pictures. */
internal class MediaStorePhotoGallery(private val context: Context) : PhotoGallery {
    override suspend fun save(jpeg: ByteArray, name: String): Boolean = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val details = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Parlance")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, details)
        } catch (refused: RuntimeException) {
            null
        } ?: return@withContext false
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(jpeg) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            true
        } catch (failed: Exception) {
            // Nothing half-written stays behind.
            try {
                resolver.delete(uri, null, null)
            } catch (alreadyGone: RuntimeException) {
                // Then there's nothing to tidy up.
            }
            false
        }
    }
}
