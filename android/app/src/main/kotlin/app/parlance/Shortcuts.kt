package app.parlance

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.navigation3.runtime.NavKey
import app.parlance.feature.connections.PeopleRoute
import app.parlance.feature.recording.RecordingRoute
import app.parlance.feature.reply.ReplyRoute

/** What a long press on Parlance's icon offers (owner-delegated, 2026-12-28). Each one opens a screen and carries nothing. */
internal enum class Shortcut(@param:StringRes val label: Int, @param:DrawableRes val icon: Int, val route: NavKey) {
    REPLY(R.string.shortcut_reply, R.drawable.shortcut_reply, ReplyRoute),
    RECORDING(R.string.shortcut_recording, R.drawable.shortcut_recording, RecordingRoute()),
    PEOPLE(R.string.shortcut_people, R.drawable.shortcut_people, PeopleRoute),
    ;

    val action: String get() = "app.parlance.action.OPEN_$name"
}

/** The shortcut an Intent came from, or null. */
internal fun shortcutFor(action: String?): Shortcut? = Shortcut.entries.firstOrNull { it.action == action }

/** Offers them on the icon. Android keeps them, so this only has to run when the app starts. */
internal fun Context.offerShortcuts() {
    val offered = Shortcut.entries.map { shortcut ->
        ShortcutInfoCompat.Builder(this, shortcut.name.lowercase())
            .setShortLabel(getString(shortcut.label))
            .setRank(shortcut.ordinal)
            .setIcon(IconCompat.createWithResource(this, shortcut.icon))
            .setIntent(
                Intent(this, MainActivity::class.java)
                    .setAction(shortcut.action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
            .build()
    }
    ShortcutManagerCompat.setDynamicShortcuts(this, offered)
}
