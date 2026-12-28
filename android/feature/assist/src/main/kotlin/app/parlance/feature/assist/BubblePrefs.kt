package app.parlance.feature.assist

import android.content.Context

/**
 * Remembers only the bubble's three switches (on or off, replies beside the chat, and pictures or only
 * words) in a small private preferences file (the app's backup rules keep it off Android's backups).
 * Nothing that was read is ever stored.
 */
object BubblePrefs {
    private const val FILE = "assist_bubble"
    private const val HIDDEN = "hidden"
    private const val FULL_SCREEN = "full_screen"
    private const val WORDS_ONLY = "words_only"

    fun isHidden(context: Context): Boolean = prefs(context).getBoolean(HIDDEN, false)

    fun setHidden(context: Context, hidden: Boolean) {
        prefs(context).edit().putBoolean(HIDDEN, hidden).apply()
    }

    /** Whether Reply ideas shares the open phone's screen with the chat: yes, until he turns it off. */
    fun opensBeside(context: Context): Boolean = !prefs(context).getBoolean(FULL_SCREEN, false)

    fun setOpensBeside(context: Context, beside: Boolean) {
        prefs(context).edit().putBoolean(FULL_SCREEN, !beside).apply()
    }

    /** Whether a tap takes pictures while he scrolls, like a screen recording: yes, until he turns it off. */
    fun takesPictures(context: Context): Boolean = !prefs(context).getBoolean(WORDS_ONLY, false)

    fun setTakesPictures(context: Context, pictures: Boolean) {
        prefs(context).edit().putBoolean(WORDS_ONLY, !pictures).apply()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
