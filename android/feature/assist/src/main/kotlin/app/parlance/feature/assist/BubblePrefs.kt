package app.parlance.feature.assist

import android.content.Context

/**
 * Remembers only whether the owner turned the bubble off, and whether replies open beside the chat, in a small private preferences file
 * (the app's backup rules keep it off Android's backups). Nothing that was read is ever stored.
 */
object BubblePrefs {
    private const val FILE = "assist_bubble"
    private const val HIDDEN = "hidden"
    private const val FULL_SCREEN = "full_screen"

    fun isHidden(context: Context): Boolean = prefs(context).getBoolean(HIDDEN, false)

    fun setHidden(context: Context, hidden: Boolean) {
        prefs(context).edit().putBoolean(HIDDEN, hidden).apply()
    }

    /** Whether Reply ideas shares the open phone's screen with the chat: yes, until he turns it off. */
    fun opensBeside(context: Context): Boolean = !prefs(context).getBoolean(FULL_SCREEN, false)

    fun setOpensBeside(context: Context, beside: Boolean) {
        prefs(context).edit().putBoolean(FULL_SCREEN, !beside).apply()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
