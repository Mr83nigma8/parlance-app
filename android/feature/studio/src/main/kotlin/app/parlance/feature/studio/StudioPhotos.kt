package app.parlance.feature.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import app.parlance.core.studio.AutoEnhancer
import app.parlance.core.studio.EditStack
import app.parlance.core.studio.StudioImage
import app.parlance.core.studio.StudioRenderer
import kotlin.math.roundToInt

/** ImageDecoder applies EXIF orientation before returning a software-readable bitmap. */
internal fun Context.decodePhoto(uri: Uri, limit: Int): Bitmap {
    require(uri.scheme == "content")
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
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

internal class Source(val uri: Uri, val original: Bitmap) {
    val pixels = original.pixelsForStudio()
    val suggested = AutoEnhancer.suggest(pixels)
    override fun toString() = "Studio source"
}

internal suspend fun Context.export(source: Source, stack: EditStack) {
    val full = decodePhoto(source.uri, 3072)
    val pixels = try {
        full.pixelsForStudio()
    } finally {
        full.recycle()
    }
    val output = pixels.render(stack)
    try {
        saveCopy(output)
    } finally {
        output.recycle()
    }
}
