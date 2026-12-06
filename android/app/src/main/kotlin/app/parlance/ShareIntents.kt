package app.parlance

import android.content.Intent

/** Reads text that another app shared into Parlance through Android's share sheet. */
internal object ShareIntents {

    /** True for a plain-text share (ACTION_SEND with a text type). */
    fun isTextShare(intent: Intent?): Boolean {
        if (intent == null || intent.action != Intent.ACTION_SEND) return false
        return intent.type?.startsWith("text/") == true
    }

    /** The shared text, or null when the intent isn't a text share or carries no text. */
    fun sharedText(intent: Intent?): String? {
        if (intent == null || !isTextShare(intent)) return null
        return intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }
    }
}
