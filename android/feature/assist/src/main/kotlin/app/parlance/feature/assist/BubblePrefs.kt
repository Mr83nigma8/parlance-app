package app.parlance.feature.assist

import android.content.Context

/**
 * Remembers only the bubble's four switches (on or off, replies beside the chat, pictures or only words,
 * and whether he checks the pictures first) in a small private preferences file (the app's backup rules keep it off Android's backups).
 * Nothing that was read is ever stored.
 */
object BubblePrefs {
    private const val FILE = "assist_bubble"
    private const val HIDDEN = "hidden"
    private const val FULL_SCREEN = "full_screen"
    private const val WORDS_ONLY = "words_only"
    private const val UNCHECKED = "unchecked"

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

    /** Whether the pictures go to Gemini as soon as he taps Done, without his checking them: no, until he says so. */
    fun goesStraightToIdeas(context: Context): Boolean = prefs(context).getBoolean(UNCHECKED, false)

    fun setGoesStraightToIdeas(context: Context, straight: Boolean) {
        prefs(context).edit().putBoolean(UNCHECKED, straight).apply()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
