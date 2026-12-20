package app.parlance.feature.assist

import android.content.Context

/**
 * Remembers the owner's chat-area frames (issue #61) in a small private preferences file that the
 * app's backup rules keep off Android's backups. Each entry holds only the screen, the app's package
 * name or the website's domain (its key) and the rectangle as shares of the screen (its value).
 * Nothing that was read is ever stored.
 */
object ChatFrameStore {
    internal const val FILE = "assist_chat_frames"

    /** The frame remembered for [key], or null if there's none yet (or it can't be read). */
    fun frame(context: Context, key: FrameKey): FrameRect? = FrameRect.decode(prefs(context).getString(key.storageName, null))

    /** Remembers [frame] for [key], replacing the one before. */
    fun remember(context: Context, key: FrameKey, frame: FrameRect) {
        prefs(context).edit().putString(key.storageName, frame.encode()).apply()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
