package app.parlance.feature.dashboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Woken by the reminder alarm, by Snooze on a notification, and by Android after a restart, a
 * change of time or time zone, or an app update. Each time it shows what's due and sets the next
 * alarm.
 */
internal class DashboardReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        val result = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                runSafely {
                    val center = EntryPointAccessors.fromApplication(
                        context.applicationContext,
                        DashboardEntryPoint::class.java,
                    ).reminderCenter()
                    withTimeoutOrNull(MAX_MILLIS) { handle(center, intent) }
                }
            } finally {
                result.finish()
            }
        }
    }

    internal companion object {
        const val ACTION_ALARM = "app.parlance.feature.dashboard.ALARM"
        const val ACTION_SNOOZE = "app.parlance.feature.dashboard.SNOOZE"
        const val EXTRA_KEY = "key"

        /** Android allows a broadcast about 10 seconds. */
        private const val MAX_MILLIS = 9_000L
        private val ACTIONS = setOf(
            ACTION_ALARM,
            ACTION_SNOOZE,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )

        internal suspend fun runSafely(block: suspend () -> Unit) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keystore, vault or alarm can be temporarily unavailable on boot/wake.
            } catch (_: LinkageError) {
                // Native SQLCipher or Keystore library unavailable.
            }
        }

        suspend fun handle(center: ReminderCenter, intent: Intent) {
            if (intent.action == ACTION_SNOOZE) {
                center.snooze(intent.getStringExtra(EXTRA_KEY) ?: return, SnoozeStep.HOUR)
            } else {
                center.wake()
            }
        }
    }
}

/** Android makes receivers itself, so this one asks Hilt for what it needs. */
@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface DashboardEntryPoint {
    fun reminderCenter(): ReminderCenter
}
