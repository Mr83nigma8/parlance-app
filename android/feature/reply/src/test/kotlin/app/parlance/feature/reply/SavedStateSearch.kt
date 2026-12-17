package app.parlance.feature.reply

import android.os.Bundle
import android.os.Parcel
import android.util.SparseArray

/**
 * True when [text] appears anywhere in this saved state: in a key, in a value, or in anything
 * nested in one, including parcelables as Android would write them to disk.
 */
internal fun Bundle.mentions(text: String): Boolean = valueMentions(this, text) || writtenFormMentions(text)

@Suppress("DEPRECATION") // Bundle.get reads every kind of value, which is what this search needs.
private fun valueMentions(value: Any?, text: String): Boolean = when (value) {
    null -> false
    is CharSequence -> value.contains(text)
    is Bundle -> value.keySet().any { key -> key.contains(text) || valueMentions(value.get(key), text) }
    is Map<*, *> -> value.entries.any { (key, item) -> valueMentions(key, text) || valueMentions(item, text) }
    is Iterable<*> -> value.any { valueMentions(it, text) }
    is Array<*> -> value.any { valueMentions(it, text) }
    is CharArray -> String(value).contains(text)
    is SparseArray<*> -> (0 until value.size()).any { valueMentions(value.valueAt(it), text) }
    else -> value.toString().contains(text)
}

private fun Bundle.writtenFormMentions(text: String): Boolean {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeBundle(this)
        val bytes = parcel.marshall()
        bytes.containsSequence(text.toByteArray(Charsets.UTF_16LE)) || bytes.containsSequence(text.toByteArray(Charsets.UTF_8))
    } finally {
        parcel.recycle()
    }
}

private fun ByteArray.containsSequence(part: ByteArray): Boolean =
    (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }
