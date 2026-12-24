package app.parlance.feature.photos

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Which of the phone's photos Android lets Parlance read. */
enum class PhoneAccess { NONE, SOME, ALL }

/**
 * A photo on the phone. [toString] says nothing about it.
 *
 * @property key changes when the photo is edited, so an edited photo is scanned again.
 * @property atMillis when it was taken, or last changed if that isn't known.
 */
class PhonePhoto(val photo: Uri, val key: String, val atMillis: Long) {
    override fun toString(): String = "PhonePhoto"
}

/** Every photo on the phone, for the scan he starts. */
interface PhonePhotos {
    fun access(): PhoneAccess

    /** The photos worth scanning, newest first, or null if they can't be listed. */
    suspend fun list(): List<PhonePhoto>?
}

/** What to ask Android for before a scan. Newer versions let him allow only some photos. */
internal val PHOTO_PERMISSIONS: Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/** Lists the phone's photos through Android's MediaStore. Photos that are only in the cloud aren't there. */
internal class MediaStorePhonePhotos(private val context: Context) : PhonePhotos {
    override fun access(): PhoneAccess = when {
        context.checkSelfPermission(PHOTO_PERMISSIONS.first()) == PackageManager.PERMISSION_GRANTED -> PhoneAccess.ALL
        PHOTO_PERMISSIONS.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } -> PhoneAccess.SOME
        else -> PhoneAccess.NONE
    }

    override suspend fun list(): List<PhonePhoto>? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, COLUMNS, null, null, null)?.use { row ->
                val photos = ArrayList<PhonePhoto>(row.count)
                while (row.moveToNext()) {
                    if (!worthScanning(row.getString(3), row.getInt(4), row.getInt(5))) continue
                    val id = row.getLong(0)
                    val changed = row.getLong(1)
                    photos += PhonePhoto(
                        photo = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                        key = "$id:$changed",
                        atMillis = row.getLong(2).takeIf { it > 0 } ?: (changed * 1000),
                    )
                }
                photos.sortedByDescending { it.atMillis }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (refused: Exception) {
            null
        }
    }

    private companion object {
        val COLUMNS = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
        )
    }
}

/** Not screenshots, the lineups Parlance saved, or pictures too small for a profile. A size of 0 isn't known. */
internal fun worthScanning(folder: String?, width: Int, height: Int): Boolean {
    if (folder != null && (folder.contains("screenshots", ignoreCase = true) || folder.startsWith("Pictures/Parlance/"))) return false
    return width <= 0 || height <= 0 || minOf(width, height) >= SMALLEST_SIDE
}

private const val SMALLEST_SIDE = 400
