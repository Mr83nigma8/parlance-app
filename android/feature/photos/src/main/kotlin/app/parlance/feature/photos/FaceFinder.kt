package app.parlance.feature.photos

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.FaceDetector

/** Whether a face can be seen, so a scan can put photos of people first. Never whose it is. */
internal interface FaceFinder {
    /** How many faces are easy to see, or null if this phone can't say. */
    fun faces(photo: Bitmap): Int?
}

/**
 * Android's own face finder. It works on the phone without any service, and only counts faces turned
 * to the camera: it can't tell who anyone is.
 *
 * Awaiting physical-device verification: it's part of Android itself, so tests use a stand-in.
 */
internal class PhoneFaceFinder : FaceFinder {
    @Synchronized
    override fun faces(photo: Bitmap): Int? = try {
        val small = photo.scaledTo(LONG_SIDE)
        // It takes only this format, and only even widths.
        val copy = Bitmap.createBitmap(maxOf(2, small.width - small.width % 2), small.height, Bitmap.Config.RGB_565)
        Canvas(copy).drawBitmap(small, 0f, 0f, null)
        FaceDetector(copy.width, copy.height, MOST_FACES).findFaces(copy, arrayOfNulls<FaceDetector.Face>(MOST_FACES))
    } catch (failed: Exception) {
        null
    } catch (missing: LinkageError) {
        null
    }

    private companion object {
        const val LONG_SIDE = 640
        const val MOST_FACES = 5
    }
}
