package app.parlance.feature.aboutyou

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

internal const val CHATGPT_APP = "com.openai.chatgpt"
private const val CHATGPT_SITE = "https://chatgpt.com/"

/**
 * Opens ChatGPT with [question]: in its message box where the app takes shared text, otherwise the app or its
 * website. The question is on the clipboard too, for when the box is empty. Nothing about him is in it, and
 * Parlance sends nothing: he taps Send himself. False when there's nowhere to open.
 */
internal fun askChatGpt(context: Context, question: String): Boolean {
    copyQuestion(context, question)
    val apps = context.packageManager
    val shared = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(CHATGPT_APP).putExtra(Intent.EXTRA_TEXT, question)
    val ways = listOfNotNull(
        shared.takeIf { it.resolveActivity(apps) != null },
        apps.getLaunchIntentForPackage(CHATGPT_APP),
        Intent(Intent.ACTION_VIEW, Uri.parse(CHATGPT_SITE)),
    )
    return ways.any { way ->
        try {
            context.startActivity(way.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            // It has a door that isn't open to other apps.
            false
        }
    }
}

internal fun copyQuestion(context: Context, question: String) {
    try {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.about_you_question_label), question))
    } catch (_: SecurityException) {
        // Focus can shift for a moment while the phone is folded.
    }
}

/** The clipboard's text, or null when it holds none or access is refused. Read only on his tap. */
internal fun clipboardText(context: Context): String? = try {
    context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
} catch (_: SecurityException) {
    null
}
