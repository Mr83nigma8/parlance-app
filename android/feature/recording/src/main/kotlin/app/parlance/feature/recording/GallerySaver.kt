package app.parlance.feature.recording

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import app.parlance.core.gateway.ChatImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Saves frames to the phone's gallery, only when the owner taps Save. */
interface GallerySaver {
    /** How many were saved. */
    suspend fun save(pictures: List<ChatImage>): Int
}

/** Adds them to Pictures/Parlance. Android needs no permission for an app to add its own pictures. */
internal class MediaStoreGallerySaver(private val context: Context) : GallerySaver {
    override suspend fun save(pictures: List<ChatImage>): Int = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        pictures.withIndex().count { (index, picture) -> saveOne(picture, "Parlance_${started}_${index + 1}.jpg") }
    }

    private fun saveOne(picture: ChatImage, name: String): Boolean {
        val resolver = context.contentResolver
        val details = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, picture.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Parlance")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, details)
        } catch (refused: RuntimeException) {
            null
        } ?: return false
        return try {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(picture.bytes) }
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
