package app.parlance.feature.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Called on a worker. Re-encode pixels only, so no EXIF or location is copied. */
internal suspend fun Context.saveCopy(photo: Bitmap) {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "Parlance-" + java.util.UUID.randomUUID() + ".jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Parlance")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = contentResolver
    val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
    var published = false
    try {
        checkNotNull(resolver.openOutputStream(uri)).use {
            check(photo.compress(Bitmap.CompressFormat.JPEG, 95, it))
        }
        currentCoroutineContext().ensureActive()
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        published = resolver.update(uri, values, null, null) == 1
        check(published)
    } finally {
        if (!published) resolver.delete(uri, null, null)
    }
}
