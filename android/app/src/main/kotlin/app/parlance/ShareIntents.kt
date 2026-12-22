package app.parlance

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat

/** Reads what another app shared into Parlance through Android's share sheet: text, pictures or a video. */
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

    /**
     * The addresses of pictures shared into Parlance (issue #57), in the order they were shared and
     * each once: one from ACTION_SEND, any number from ACTION_SEND_MULTIPLE, with an image type, or
     * with the any-type wildcard that Android uses when a share mixes pictures with other files.
     * Empty for anything else, text shares included, which [sharedText] reads as before.
     *
     * Only `content:` addresses count: that's how Android shares files between apps, and a `file:`
     * address could point at Parlance's own private files. Text that comes with pictures, such as a
     * caption, a link or a subject line, is left out: it's rarely part of the chat. The pictures
     * aren't opened here: the reply screen reads them into memory as soon as it opens.
     */
    fun sharedPictures(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return emptyList()
        val type = intent.type?.lowercase() ?: return emptyList()
        if (!type.startsWith("image/") && type != ANY_TYPE) return emptyList()
        // Another app wrote these extras, so anything odd in them means no pictures, never a crash.
        val shared = try {
            streams(intent).ifEmpty { clipUris(intent) }
        } catch (malformed: RuntimeException) {
            emptyList()
        }
        return shared.filter { it.scheme == ContentResolver.SCHEME_CONTENT }.distinct()
    }

    /**
     * The address of one video shared into Parlance (issue #118), or null. As for pictures, only a
     * `content:` address counts, and the video isn't opened here.
     */
    fun sharedVideo(intent: Intent?): Uri? {
        if (intent == null || intent.action != Intent.ACTION_SEND) return null
        if (intent.type?.lowercase()?.startsWith("video/") != true) return null
        val shared = try {
            streams(intent).ifEmpty { clipUris(intent) }
        } catch (malformed: RuntimeException) {
            emptyList()
        }
        return shared.firstOrNull { it.scheme == ContentResolver.SCHEME_CONTENT }
    }

    /**
     * A copy of [intent] without anything another app put in it: no extras, ClipData or data. The
     * activity keeps this copy once the share has been read, because Android copies the activity's
     * Intent extras into every ViewModel's SavedStateHandle as default arguments, and Android saves
     * those with the screen's state, which must never hold shared text or pictures' addresses.
     * Android's permission to read the shared pictures belongs to the activity, so it stays.
     */
    fun withoutSharedContent(intent: Intent): Intent = Intent(intent).apply {
        replaceExtras(null as Bundle?)
        clipData = null
        setDataAndType(null, type)
    }

    /** EXTRA_STREAM, as one address or a list; some apps send the other form than their action calls for. */
    private fun streams(intent: Intent): List<Uri> {
        val single = { listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)) }
        val list = {
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filterIsInstance<Uri>()
        }
        return if (intent.action == Intent.ACTION_SEND) single().ifEmpty(list) else list().ifEmpty(single)
    }

    /** The addresses in the share's ClipData, for apps that put them only there. */
    private fun clipUris(intent: Intent): List<Uri> {
        val clip = intent.clipData ?: return emptyList()
        return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
    }

    private const val ANY_TYPE = "*/*"
}
