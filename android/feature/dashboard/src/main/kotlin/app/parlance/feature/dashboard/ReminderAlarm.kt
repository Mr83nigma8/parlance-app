package app.parlance.feature.dashboard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.Instant

/** Wakes Parlance once, at or after a time. There's only ever one alarm: the next one. */
internal interface ReminderAlarm {
    fun set(at: Instant)

    fun cancel()
}

/**
 * An inexact alarm that also runs while the phone sleeps, which needs no exact-alarm permission.
 * Android can run it late (docs/DECISIONS.md, 2026-12-23), but never early.
 */
internal class AndroidReminderAlarm(private val context: Context) : ReminderAlarm {
    private val manager get() = context.getSystemService(AlarmManager::class.java)

    override fun set(at: Instant) =
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), alarmIntent())

    override fun cancel() = manager.cancel(alarmIntent())

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, DashboardReceiver::class.java).setAction(DashboardReceiver.ACTION_ALARM),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
