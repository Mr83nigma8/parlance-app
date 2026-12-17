package app.parlance.prototype.assist

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * "Share to Parlance Assist Test": takes shared text (one message per line) or a shared
 * picture (read with on-device text recognition), then opens the result panel.
 */
class ShareActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_share)
        SystemBars.pad(findViewById(R.id.root))
        // After a fold or rotation the reading is already running; it opens the panel itself.
        if (savedInstanceState != null) return
        val type = intent.type.orEmpty()
        when {
            intent.action != Intent.ACTION_SEND -> finish()
            type.startsWith("text/") -> {
                val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
                val lines = SharedTextParser.parse(text)
                AssistReader.show(this, CaptureResult(ResultHolder.newId(), ReadMethod.SHARED_TEXT, lines))
                finish()
            }
            type.startsWith("image/") -> {
                val uri = imageUri()
                if (uri == null) finish() else SharedImageReader.read(this, uri)
            }
            else -> finish()
        }
    }

    private fun imageUri(): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
}

/** Decodes a shared picture off the main thread, reads its text, and discards the picture. */
object SharedImageReader {
    /** Big enough for a long scrolling screenshot; larger pictures are scaled down. */
    private const val MAX_PIXELS = 16_000_000L

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun read(context: Context, uri: Uri) {
        val app = context.applicationContext
        val id = ResultHolder.newId()
        val started = SystemClock.elapsedRealtime()
        val rtl = Locales.isRtl()
        worker.execute {
            var problem: String? = null
            val bitmap = try {
                decode(app, uri)
            } catch (e: Exception) {
                problem = e.javaClass.simpleName
                null
            }
            main.post {
                if (bitmap == null) {
                    AssistReader.show(app, failure(id, problem ?: "PictureUnreadable"))
                    return@post
                }
                val picture = Box(0, 0, bitmap.width, bitmap.height)
                OcrReader.read(bitmap) { blocks, ocrProblem ->
                    bitmap.recycle() // The picture is discarded as soon as its text is read.
                    val elapsed = SystemClock.elapsedRealtime() - started
                    val result = if (blocks == null) {
                        failure(id, ocrProblem ?: "TextRecognition")
                    } else {
                        CaptureResult(
                            id,
                            ReadMethod.SHARED_IMAGE,
                            ScreenshotLines.toChatLines(blocks, picture, rtl = rtl),
                            elapsedMillis = elapsed,
                        )
                    }
                    AssistReader.show(app, result)
                }
            }
        }
    }

    private fun failure(id: Long, problem: String) =
        CaptureResult(id, ReadMethod.SHARED_IMAGE, emptyList(), ReadStatus.FAILED, problem = problem)

    private fun decode(context: Context, uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            // Text recognition needs a bitmap it can read pixel by pixel.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val width = info.size.width
            val height = info.size.height
            val pixels = width.toLong() * height
            if (pixels > MAX_PIXELS) {
                val scale = sqrt(MAX_PIXELS.toDouble() / pixels)
                decoder.setTargetSize(
                    (width * scale).roundToInt().coerceAtLeast(1),
                    (height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
    }
}
