package app.parlance.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.edit

/**
 * Installing an update closes Parlance. When he started it with Parlance's own Update button, this opens
 * Parlance again, so he sees that it worked and what's new. Installed any other way, it stays closed.
 */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val noted = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val since = System.currentTimeMillis() - noted.getLong(ASKED_AT, 0)
        noted.edit { clear() }
        if (since !in 0..WAITS_MILLIS) return
        val home = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        try {
            context.startActivity(home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: RuntimeException) {
            // Android doesn't want it opened by itself. He can open it.
        }
    }

    companion object {
        private const val FILE = "update"
        private const val ASKED_AT = "asked_at"
        private const val WAITS_MILLIS = 10 * 60_000L

        /** Just before Android asks him whether to install. */
        internal fun openAfterwards(context: Context) =
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit(commit = true) { putLong(ASKED_AT, System.currentTimeMillis()) }
    }
}
