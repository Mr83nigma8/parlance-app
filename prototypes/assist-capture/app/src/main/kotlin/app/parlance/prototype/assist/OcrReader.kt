package app.parlance.prototype.assist

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * On-device text recognition with ML Kit's Latin model, which is bundled in the APK: nothing
 * is downloaded and nothing leaves the phone (the app has no internet permission at all).
 */
object OcrReader {

    /** Reads [bitmap]; calls [onDone] on the main thread with the blocks, or null and the kind of error. */
    fun read(bitmap: Bitmap, onDone: (List<RecognizedBlock>?, String?) -> Unit) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
            recognizer.close()
            if (task.isSuccessful) {
                onDone(task.result.textBlocks.map { toBlock(it) }, null)
            } else {
                onDone(null, task.exception?.javaClass?.simpleName ?: "TextRecognitionFailed")
            }
        }
    }

    private fun toBlock(block: Text.TextBlock): RecognizedBlock =
        RecognizedBlock(
            block.lines.mapNotNull { line ->
                line.boundingBox?.let { RecognizedLine(line.text, Box(it.left, it.top, it.right, it.bottom)) }
            },
        )
}
