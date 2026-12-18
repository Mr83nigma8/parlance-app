package app.parlance.feature.assist

import android.content.Context

/**
 * Remembers only whether the owner turned the bubble off, in a small private preferences file
 * (the app's backup rules keep it off Android's backups). Nothing that was read is ever stored.
 */
object BubblePrefs {
    private const val FILE = "assist_bubble"
    private const val HIDDEN = "hidden"

    fun isHidden(context: Context): Boolean = prefs(context).getBoolean(HIDDEN, false)

    fun setHidden(context: Context, hidden: Boolean) {
        prefs(context).edit().putBoolean(HIDDEN, hidden).apply()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
