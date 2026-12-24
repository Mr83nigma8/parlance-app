package app.parlance.feature.dashboard

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The real notifications, alarm and manifest, on Android 17 with Robolectric. TEST DATA throughout. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AndroidNotificationsTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val notifier = AndroidReminderNotifier(context)
    private val details = NoticeDetails("TEST bring the kite", "Cleo Marrowick")

    private fun posted(key: String): Notification? =
        shadowOf(notifications).getNotification(key, AndroidReminderNotifier.NOTIFICATION_ID)

    private fun Notification.title(): String = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun discreetTextSaysNothingPersonal() {
        notifier.show("a", details = null)
        val shown = posted("a")!!
        assertEquals("You have a reminder in Parlance", shown.title())
        assertNull(shown.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(Notification.VISIBILITY_PUBLIC, shown.visibility)
        assertEquals(1, notifications.notificationChannels.size)
    }

    @Test
    fun detailsAreHiddenFromASecureLockScreen() {
        notifier.show("a", details)
        val shown = posted("a")!!
        assertEquals("TEST bring the kite", shown.title())
        assertEquals(Notification.VISIBILITY_SECRET, shown.visibility)
        assertEquals("You have a reminder in Parlance", shown.publicVersion.title())
    }

    @Test
    fun whileThePhoneIsLockedTheTextIsDiscreetWhateverTheSetting() {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        notifier.show("a", details)
        assertEquals("You have a reminder in Parlance", posted("a")!!.title())
        assertNull(posted("a")!!.extras.getCharSequence(Notification.EXTRA_TEXT))
    }

    @Test
    fun tappingOpensTheAppAndEachSnoozeKnowsItsReminder() {
        val main = ComponentName(context.packageName, "test.Main")
        shadowOf(context.packageManager).addActivityIfNotPresent(main)
        shadowOf(context.packageManager).addIntentFilterForActivity(
            main,
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
        notifier.show("a", details = null)
        notifier.show("b", details = null)
        assertEquals(main, shadowOf(posted("a")!!.contentIntent).savedIntent.component)
        for (key in listOf("a", "b")) {
            val snooze = shadowOf(posted(key)!!.actions.single().actionIntent).savedIntent
            assertEquals(DashboardReceiver.ACTION_SNOOZE, snooze.action)
            assertEquals(key, snooze.getStringExtra(DashboardReceiver.EXTRA_KEY))
        }
        notifier.clear("a")
        assertNull(posted("a"))
    }

    @Test
    fun blockedNotificationsAreNoticed() {
        shadowOf(notifications).setNotificationsEnabled(false)
        assertFalse(notifier.canShow())
        shadowOf(notifications).setNotificationsEnabled(true)
        assertTrue(notifier.canShow())
    }

    @Test
    fun thereIsOnlyEverOneAlarm() {
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        val alarm = AndroidReminderAlarm(context)
        alarm.set(Instant.ofEpochMilli(5_000_000_000_000))
        alarm.set(Instant.ofEpochMilli(4_000_000_000_000))
        assertEquals(4_000_000_000_000, alarms.scheduledAlarms.single().getTriggerAtMs())
        assertTrue("it also comes while the phone sleeps", alarms.scheduledAlarms.single().isAllowWhileIdle())
        alarm.cancel()
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    @Suppress("DEPRECATION") // The int-flags lookups work on every SDK Robolectric runs.
    fun theManifestCoversRestartsAndClockChangesWithoutExactAlarms() {
        val manager = context.packageManager
        for (action in listOf(
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
        )) {
            val receivers = manager.queryBroadcastReceivers(Intent(action).setPackage(context.packageName), 0).map { it.activityInfo }
            val ours = receivers.single { it.name == DashboardReceiver::class.java.name }
            assertFalse(action, ours.exported)
        }
        val asked = manager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toSet()
        assertTrue(asked.containsAll(listOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECEIVE_BOOT_COMPLETED)))
        assertFalse(Manifest.permission.SCHEDULE_EXACT_ALARM in asked || Manifest.permission.USE_EXACT_ALARM in asked)
    }
}
