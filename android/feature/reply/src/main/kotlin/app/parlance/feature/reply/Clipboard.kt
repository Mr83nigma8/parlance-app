package app.parlance.feature.reply

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * Puts [text] on the clipboard, ready to paste into the chat. Marks the clip sensitive on Android
 * 13+ so the system clipboard overlay hides the private reply text.
 */
internal fun copyToClipboard(context: Context, label: String, text: String) {
    val clip = ClipData.newPlainText(label, text).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
    }
    try {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
    } catch (_: SecurityException) {
        // Focus can shift momentarily during multi-window or fold transitions.
    }
}

/** The clipboard's text, or null when it holds none or access is refused. */
internal fun readClipboardText(context: Context): String? {
    val clip = try {
        context.getSystemService(ClipboardManager::class.java)?.primaryClip
    } catch (_: SecurityException) {
        null
    } ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
}
