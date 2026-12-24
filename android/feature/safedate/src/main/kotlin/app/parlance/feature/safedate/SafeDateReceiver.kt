package app.parlance.feature.safedate

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import app.parlance.core.checkin.State
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val CHANNEL = "parlance_check_in"
private const val ALERT = 160
private const val WAKE = "app.parlance.feature.safedate.WAKE"
private const val OK = "app.parlance.feature.safedate.OK"
private const val SNOOZE = "app.parlance.feature.safedate.SNOOZE"

internal class SafeDateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = when (intent.action) {
            OK -> Action.OK
            SNOOZE -> Action.SNOOZE
            WAKE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> null
            else -> return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(9_000) {
                    val service = EntryPointAccessors.fromApplication(
                        context.applicationContext, CheckInEntry::class.java,
                    ).timer()
                    service.sync(action = action, token = intent.identifier, force = action == null)
                }
            } catch (_: Exception) {
                // The app can retry. Never replace a plan we could not read.
            } catch (_: LinkageError) {
                // Keystore unavailable.
            } finally {
                pending.finish()
            }
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface CheckInEntry {
    fun timer(): TimerService
}

internal class TimerSnapshot(val session: Session?, val now: Instant, val alerts: Boolean)

@Singleton
internal class TimerService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: SafeDateStore,
) {
    private val gate = Mutex()
    private val notifications get() = checkNotNull(context.getSystemService(NotificationManager::class.java))
    private val alarms get() = checkNotNull(context.getSystemService(AlarmManager::class.java))
    private var last: String? = null

    /** Serialize the receiver and screen, including their alarm and notification changes. */
    suspend fun sync(
        start: Session? = null,
        action: Action? = null,
        token: String? = null,
        force: Boolean = false,
    ): TimerSnapshot = withContext(Dispatchers.IO) {
        gate.withLock {
            val now = Instant.now()
            val session = store.update { saved ->
                val current = saved.active
                when {
                    start != null && current == null -> Schedule(start)
                    action != null && current != null && token == current.token -> Schedule(current.act(action, now))
                    else -> saved
                }
            }.active
            val enabled = try {
                schedule(session, now, force)
            } catch (_: Exception) {
                last = null
                false
            } catch (_: LinkageError) {
                last = null
                false
            }
            TimerSnapshot(session, now, enabled)
        }
    }

    private fun intent(action: String, token: String? = null): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0, Intent(context, SafeDateReceiver::class.java).setAction(action).setIdentifier(token),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun schedule(session: Session?, now: Instant, force: Boolean): Boolean {
        val status = session?.status(now)
        val enabled = (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(
            android.Manifest.permission.POST_NOTIFICATIONS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED) && notifications.areNotificationsEnabled() &&
            notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        val key = listOf(session?.token, status?.state, enabled).joinToString()
        if (key == last && !force) return enabled
        val next = status?.nextWake
        if (next == null) alarms.cancel(intent(WAKE))
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), intent(WAKE))
        if (session != null && enabled && (status?.state == State.CHECK_IN_DUE || status?.state == State.OVERDUE)) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.safedate_title), NotificationManager.IMPORTANCE_HIGH),
            )
            notifications.notify(ALERT, notification(session, now))
        } else {
            notifications.cancel(ALERT)
        }
        last = key
        return enabled
    }

    /** No contact details, location or timing in either version. */
    internal fun notification(session: Session, now: Instant): Notification {
        val icon = Icon.createWithResource(context, R.drawable.safedate_clock)
        fun builder() = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.safedate_clock)
            .setContentTitle(context.getString(R.string.safedate_discreet))
            .setCategory(Notification.CATEGORY_REMINDER)
        fun button(action: String, label: Int): Notification.Action {
            val b = Notification.Action.Builder(icon, context.getString(label), intent(action, session.token))
            if (Build.VERSION.SDK_INT >= 31) b.setAuthenticationRequired(true)
            return b.build()
        }
        val safe = builder().setVisibility(Notification.VISIBILITY_PUBLIC).build()
        val full = builder().setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(safe)
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            full.setContentIntent(PendingIntent.getActivity(context, ALERT, it, PendingIntent.FLAG_IMMUTABLE))
        }
        full.addAction(button(OK, R.string.safedate_ok))
        if (session.canSnooze(now)) full.addAction(button(SNOOZE, R.string.safedate_snooze))
        return full.build()
    }
}
