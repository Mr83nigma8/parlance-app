package app.parlance.navigation

import android.content.Context
import androidx.core.content.edit
import app.parlance.feature.help.NEWS_NUMBER

/** Whether What's new still waits for him. Only the number of the last list he opened or put away is kept. */
internal class SeenNews(private val context: Context) {
    private val stored = context.getSharedPreferences("whats_new", Context.MODE_PRIVATE)

    /** Never right after a first install: there's nothing old to compare it with. */
    fun isWaiting(): Boolean {
        if (stored.getInt(SEEN, 0) >= NEWS_NUMBER) return false
        val app = context.packageManager.getPackageInfo(context.packageName, 0)
        return app.lastUpdateTime > app.firstInstallTime
    }

    fun onSeen() = stored.edit { putInt(SEEN, NEWS_NUMBER) }

    private companion object {
        const val SEEN = "seen"
    }
}
