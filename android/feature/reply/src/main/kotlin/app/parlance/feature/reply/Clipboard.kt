package app.parlance.feature.reply

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** Puts [text] on the clipboard, ready to paste into the chat. */
internal fun copyToClipboard(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
}

/** The clipboard's text, or null when it holds none. */
internal fun readClipboardText(context: Context): String? {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
}
