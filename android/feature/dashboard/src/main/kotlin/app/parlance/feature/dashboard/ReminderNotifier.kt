package app.parlance.feature.dashboard

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import java.time.LocalDate

/** The words for one notification with details on. Both are personal, so [toString] leaves them out. */
internal class NoticeDetails(val title: String, val text: String?) {
    override fun toString(): String = "NoticeDetails"
}

/** Shows reminders as Android notifications. */
internal interface ReminderNotifier {
    /** False while Android blocks Parlance's notifications, or this kind of them. */
    fun canShow(): Boolean

    /** @param details null for the discreet text. */
    fun show(key: String, details: NoticeDetails?)

    fun clear(key: String)
}

/**
 * One channel. The text is discreet unless [show] gets details, and details never reach a secure
 * lock screen: a reminder that comes while the phone is locked gets the discreet text whatever the
 * setting, and one that came with details is hidden there until the phone is unlocked
 * (VISIBILITY_SECRET). Android's "private" visibility isn't enough, because it shows everything
 * when the phone is set to show notification content while locked.
 *
 * Awaiting physical-device verification: how Samsung's lock screen treats both.
 */
internal class AndroidReminderNotifier(private val context: Context) : ReminderNotifier {
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    override fun canShow(): Boolean =
        manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE

    override fun show(key: String, details: NoticeDetails?) {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.dashboard_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val discreet = builder(key).setVisibility(Notification.VISIBILITY_PUBLIC).build()
        val notification = if (details == null || isLocked()) {
            discreet
        } else {
            builder(key)
                .setContentTitle(details.title)
                .setContentText(details.text)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setPublicVersion(discreet)
                .build()
        }
        manager.notify(key, NOTIFICATION_ID, notification)
    }

    override fun clear(key: String) = manager.cancel(key, NOTIFICATION_ID)

    private fun isLocked(): Boolean {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        return keyguard.isKeyguardLocked || keyguard.isDeviceLocked
    }

    private fun builder(key: String): Notification.Builder =
        Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.dashboard_ic_notification)
            .setContentTitle(context.getString(R.string.dashboard_notification_discreet))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openApp())
            .addAction(snoozeAction(key))

    /** Opens the app the way its icon does. */
    private fun openApp(): PendingIntent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

    private fun snoozeAction(key: String): Notification.Action {
        // The identifier keeps one reminder's snooze apart from another's. The key holds only opaque IDs.
        val intent = Intent(context, DashboardReceiver::class.java)
            .setAction(DashboardReceiver.ACTION_SNOOZE)
            .setIdentifier(key)
            .putExtra(DashboardReceiver.EXTRA_KEY, key)
        val snooze = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val icon = Icon.createWithResource(context, R.drawable.dashboard_ic_notification)
        val action = Notification.Action.Builder(icon, context.getString(R.string.dashboard_notification_snooze), snooze)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) action.setAuthenticationRequired(true)
        return action.build()
    }

    internal companion object {
        const val CHANNEL_ID = "reminders"
        const val NOTIFICATION_ID = 1
    }
}

/** Puts a due notice into words. Null when Parlance no longer knows what it was about. */
internal class NoticeWords(private val context: Context) {
    fun of(notice: Notice, state: DashboardState, people: List<DashboardPerson>?, today: LocalDate): NoticeDetails? {
        val name = notice.personId?.let { id -> people?.firstOrNull { it.id == id }?.name }
        val day = notice.day
        if (day == null) {
            val reminder = state.reminders.firstOrNull { it.id == notice.key } ?: return null
            return NoticeDetails(reminder.text, name)
        }
        val holiday = NoticeKeys.holidayOf(notice.key)
        val title = when {
            holiday != null -> context.getString(holidayName(holiday))
            name != null -> context.getString(R.string.dashboard_birthday_of, name)
            else -> return null
        }
        return NoticeDetails(title, daysAway(context.resources, day, today))
    }
}
