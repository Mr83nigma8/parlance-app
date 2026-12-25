package app.parlance.feature.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import app.parlance.core.studio.AutoEnhancer
import app.parlance.core.studio.EditStack
import app.parlance.core.studio.StudioImage
import app.parlance.core.studio.StudioRenderer
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** ImageDecoder applies EXIF orientation before returning a software-readable bitmap. */
internal fun Context.decodePhoto(uri: Uri, limit: Int): Bitmap {
    require(uri.scheme == "content")
    return decodePhoto(ImageDecoder.createSource(contentResolver, uri), limit)
}

internal fun decodePhoto(jpeg: ByteArray, limit: Int): Bitmap = decodePhoto(ImageDecoder.createSource(ByteBuffer.wrap(jpeg)), limit)

private fun decodePhoto(source: ImageDecoder.Source, limit: Int): Bitmap =
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        val scale = limit.toDouble() / maxOf(info.size.width, info.size.height)
        if (scale < 1) {
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }

internal fun Bitmap.pixelsForStudio(): StudioImage {
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    return StudioImage(width, height, pixels)
}

internal fun StudioImage.render(stack: EditStack): Bitmap {
    val image = StudioRenderer.render(this, stack)
    return Bitmap.createBitmap(image.pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
}

/**
 * A photo held in memory: from Photos, as it was when the editor opened it, or with its background cleaned.
 *
 * @property id the photo in Photos it belongs beside, or null when it was picked from the phone.
 */
internal class LibraryPhoto(val id: String?, val jpeg: ByteArray) {
    override fun toString() = "LibraryPhoto"
}

/** The photo being edited, from Android's picker ([uri]) or from Photos ([library]). */
internal class Source(val uri: Uri?, val original: Bitmap, val library: LibraryPhoto? = null) {
    val pixels = original.pixelsForStudio()
    val suggested = AutoEnhancer.suggest(pixels)
    override fun toString() = "Studio source"
}

/** The whole photo with the edits. The caller recycles it. */
private fun Context.renderFull(source: Source, stack: EditStack, side: Int = FULL_SIDE): Bitmap {
    val full = source.library?.let { decodePhoto(it.jpeg, side) } ?: decodePhoto(checkNotNull(source.uri), side)
    val pixels = try {
        full.pixelsForStudio()
    } finally {
        full.recycle()
    }
    return pixels.render(stack)
}

/** The edited photo as a JPEG. Only pixels are encoded, so where and when it was taken isn't in it. */
internal fun Context.editedJpeg(source: Source, stack: EditStack, side: Int = FULL_SIDE): ByteArray {
    val output = renderFull(source, stack, side)
    return try {
        val out = ByteArrayOutputStream()
        check(output.compress(Bitmap.CompressFormat.JPEG, 95, out))
        out.toByteArray()
    } finally {
        output.recycle()
    }
}

private const val FULL_SIDE = 3072

internal suspend fun Context.export(source: Source, stack: EditStack) {
    val output = renderFull(source, stack)
    try {
        saveCopy(output)
    } finally {
        output.recycle()
    }
}
