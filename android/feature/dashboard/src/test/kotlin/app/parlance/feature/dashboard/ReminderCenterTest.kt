package app.parlance.feature.dashboard

import android.content.Intent
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Showing what's due and setting the next alarm, on Android 17 with Robolectric. TEST DATA throughout. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReminderCenterTest {
    private lateinit var world: DashboardTestWorld

    @Before
    fun setUp() {
        world = DashboardTestWorld()
        world.save { it.copy(notificationsOn = true) }
    }

    @After
    fun tearDown() = world.close()

    private fun wake(at: String? = null) = runBlocking {
        if (at != null) world.now = LocalDateTime.parse(at)
        world.center.wake()
    }

    @Test
    fun backupRemapsPeopleAndKeepsGeneralRemindersWithoutDeliveringDuringPreview() {
        val first = testReminder("a", "2026-12-23T13:00", "old")
        val second = testReminder("b", "2026-12-23T14:00")
        world.save { it.copy(reminders = listOf(first, second, first.copy(id = "c", personId = "lost"))) }
        val part = RemindersBackupModule.part(world.center)
        val bytes = runBlocking { checkNotNull(part.export()) }
        assertTrue(world.notifier.shown.isEmpty())
        world.save { it.copy(notificationsOn = false, reminders = emptyList()) }
        runBlocking {
            assertTrue(part.restore(bytes, mapOf("old" to "fresh")))
            assertEquals(listOf(first.copy(personId = "fresh"), second), world.center.backupReminders())
        }
    }

    @Test
    fun aReminderIsShownDiscreetlyOnceAndTheNextAlarmIsSet() {
        world.save { it.copy(reminders = listOf(testReminder("a", "2026-12-23T13:00"))) }
        wake()
        assertEquals(world.instant("2026-12-23T13:00"), world.alarm.at)

        wake("2026-12-23T13:20")
        assertEquals(listOf("a"), world.notifier.shown.map { it.first })
        assertNull("discreet by default", world.notifier.shown.single().second)
        assertEquals(world.instant("2026-12-24T10:00"), world.alarm.at)

        wake("2026-12-23T13:21")
        assertEquals(1, world.notifier.shown.size)
    }

    @Test
    fun withDetailsOnItSaysWhatAndWho() {
        val cleo = world.person("Cleo Marrowick", birthday = "December 24").value
        world.save { it.copy(showDetails = true, reminders = listOf(testReminder("a", "2026-12-23T13:00", cleo))) }
        wake("2026-12-23T13:00")
        val own = world.notifier.shown.first { it.first == "a" }.second!!
        assertEquals("TEST bring the kite", own.title)
        assertEquals("Cleo Marrowick", own.text)
        val early = world.notifier.shown.first { it.first == NoticeKeys.birthdayEarly(cleo) }.second!!
        assertEquals("Cleo Marrowick's birthday", early.title)
        assertEquals("Tomorrow", early.text)
    }

    @Test
    fun aPlanFromAnotherScreenGetsAReminderBeforeItAndNeverAfter() {
        val quick = QuickReminder(world.center)
        fun add(at: String) = runBlocking { quick.add("TEST coffee", world.instant(at).toEpochMilli()) }
        assertTrue(add("2026-12-24T19:00"))
        assertTrue("Less than two hours away", add("2026-12-23T13:00"))
        assertFalse("Already past", add("2026-12-23T11:00"))

        val saved = runBlocking { world.center.refresh() }.state!!.reminders
        assertEquals(listOf("2026-12-24T17:00", "2026-12-23T12:30"), saved.map { it.at })
        assertTrue(saved.all { it.text.startsWith("TEST coffee, ") })
        assertEquals("What the home screen asks about afterward", StoredPlan("TEST coffee", world.instant("2026-12-24T19:00").toEpochMilli()), saved[0].plan)
    }

    @Test
    fun onlyConfirmedBirthdaysCount() {
        world.person("Bram Tidewell", suggestedBirthday = "December 23")
        wake()
        assertTrue(world.notifier.shown.isEmpty())
    }

    @Test
    fun whileNotificationsAreOffNothingIsShownAndNoAlarmIsSet() {
        world.save { it.copy(notificationsOn = false, reminders = listOf(testReminder("a", "2026-12-23T11:00"))) }
        runBlocking { world.center.refresh() }
        assertTrue(world.notifier.shown.isEmpty())
        assertNull(world.alarm.at)
    }

    @Test
    fun whileAndroidBlocksThemNothingPilesUp() {
        world.notifier.blocked = true
        world.save { it.copy(reminders = listOf(testReminder("a", "2026-12-23T11:00"))) }
        wake()
        world.notifier.blocked = false
        wake("2026-12-23T12:30")
        assertTrue(world.notifier.shown.isEmpty())
    }

    @Test
    fun aFailedSaveWaitsAnHourBeforeShowingAgain() {
        world.save { it.copy(reminders = listOf(testReminder("a", "2026-12-23T11:00"))) }
        world.store.savesFail = true
        wake()
        assertEquals(world.instant("2026-12-23T13:00"), world.alarm.at)
    }

    @Test
    fun unreadableRemindersAreNeverReplaced() {
        world.store.state = null
        val update = runBlocking { world.center.update { state, _ -> state.copy(showDetails = true) } }
        assertFalse(update.saved)
        assertNull(update.snapshot.state)
        assertNull(world.store.state)
        assertEquals("it looks again later", world.instant("2026-12-23T18:00"), world.alarm.at)
    }

    @Test
    fun aLockedVaultStillShowsOwnReminders() {
        world.vaultLocked = true
        world.save { it.copy(showDetails = true, reminders = listOf(testReminder("a", "2026-12-23T11:00", "p1"))) }
        wake()
        assertNull(world.notifier.shown.single().second!!.text)
        assertEquals(world.instant("2026-12-23T13:00"), world.alarm.at)
    }

    @Test
    fun snoozeOnANotificationBringsItBackInAnHour() = runBlocking {
        world.save { it.copy(reminders = listOf(testReminder("a", "2026-12-23T11:00"))) }
        wake()
        val snooze = Intent(DashboardReceiver.ACTION_SNOOZE).putExtra(DashboardReceiver.EXTRA_KEY, "a")
        DashboardReceiver.handle(world.center, snooze)
        assertEquals(listOf("a"), world.notifier.cleared)
        assertEquals(world.instant("2026-12-23T13:00"), world.alarm.at)
        world.now = LocalDateTime.parse("2026-12-23T13:00")
        DashboardReceiver.handle(world.center, Intent(DashboardReceiver.ACTION_ALARM))
        assertEquals(listOf("a", "a"), world.notifier.shown.map { it.first })
    }
}
