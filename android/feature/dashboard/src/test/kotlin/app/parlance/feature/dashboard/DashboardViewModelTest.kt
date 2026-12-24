package app.parlance.feature.dashboard

import app.parlance.core.occasions.OccasionKind
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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

/** What the dashboard's buttons do, on Android 17 with Robolectric. TEST DATA: everyone here is invented. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DashboardViewModelTest {
    private lateinit var world: DashboardTestWorld

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        world = DashboardTestWorld()
    }

    @After
    fun tearDown() {
        world.close()
        Dispatchers.resetMain()
    }

    private fun open(): DashboardViewModel = DashboardViewModel(world.center).also { model ->
        model.refresh()
        waitUntil("the dashboard") { model.loaded }
    }

    private val saved get() = checkNotNull(world.store.state)

    @Test
    fun aReminderIsAddedWithThePersonsIdAndNeverTheirName() {
        val cleo = world.person("Cleo Marrowick").value
        val model = open()
        model.onAdd(cleo)
        assertEquals(LocalDateTime.parse("2026-12-24T10:00"), model.draft!!.at)
        model.onText("Ask about the ferry")
        model.onDate(LocalDate.of(2026, 12, 26))
        model.onTime(LocalTime.of(18, 30))
        model.onSave()
        waitUntil("saved") { model.page == DashboardPage.HOME }

        val reminder = saved.reminders.single()
        assertEquals(cleo, reminder.personId)
        assertEquals("2026-12-26T18:30", reminder.at)
        assertEquals("Cleo Marrowick", model.lists.reminders.single().personName)
        assertNull(model.draft)
        assertNull("nothing is scheduled until notifications are on", world.alarm.at)
    }

    @Test
    fun aPastTimeIsRefusedAndTheTextStays() {
        val model = open()
        model.onAdd()
        model.onText("Bring the kite")
        model.onDate(LocalDate.of(2026, 12, 23))
        model.onTime(LocalTime.of(11, 59))
        model.onSave()
        waitUntil("an answer") { model.notice != null }
        assertEquals(DashboardNotice.PAST_TIME, model.notice)
        assertEquals("Bring the kite", model.draft!!.text)
        assertTrue(saved.reminders.isEmpty())
    }

    @Test
    fun editingReplacesTheReminderAndTakesItsNotificationDown() {
        world.save { it.copy(reminders = listOf(testReminder("a", "2026-12-24T09:00").copy(done = true))) }
        val model = open()
        model.onEdit("a")
        model.onText("Bring the big kite")
        model.onSave()
        waitUntil("saved") { model.page == DashboardPage.HOME }
        assertEquals("Bring the big kite", saved.reminders.single().text)
        assertFalse(saved.reminders.single().done)
        assertEquals(listOf("a"), world.notifier.cleared)
    }

    @Test
    fun remindersCanBeTurnedOffSnoozedAndDeleted() {
        world.save { it.copy(notificationsOn = true, reminders = listOf(testReminder("a", "2026-12-24T09:00"))) }
        val model = open()
        model.onTurnReminder("a", false)
        waitUntil("off") { model.lists.reminders.single().status == ReminderStatus.OFF }
        assertEquals("only the daily look is left", world.instant("2026-12-24T10:00"), world.alarm.at)
        model.onTurnReminder("a", true)
        waitUntil("on") { model.lists.reminders.single().status == ReminderStatus.ON }
        model.onSnooze("a", SnoozeStep.DAY)
        waitUntil("snoozed") { model.lists.reminders.single().status == ReminderStatus.SNOOZED }
        assertEquals(LocalDateTime.parse("2026-12-25T09:00"), model.lists.reminders.single().at)
        model.onAskDelete("a")
        assertEquals(1, saved.reminders.size)
        model.onConfirmDelete()
        waitUntil("deleted") { model.lists.reminders.isEmpty() }
        assertTrue(saved.reminders.isEmpty())
    }

    @Test
    fun turningOnAPastReminderAsksForANewTime() {
        world.save { it.copy(reminders = listOf(testReminder("a", "2026-12-20T09:00").copy(done = true))) }
        val model = open()
        model.onTurnReminder("a", true)
        assertEquals(DashboardPage.EDITOR, model.page)
        assertEquals("a", model.draft!!.id)
    }

    @Test
    fun turningNotificationsOnSetsTheAlarmAndOffCancelsIt() {
        world.save { it.copy(reminders = listOf(testReminder("old", "2026-12-23T09:00"), testReminder("a", "2026-12-23T18:00"))) }
        val model = open()
        model.onTurnOn()
        waitUntil("on") { model.state!!.notificationsOn }
        assertEquals(world.instant("2026-12-23T18:00"), world.alarm.at)
        assertTrue(world.notifier.shown.isEmpty())
        model.onTurnOff()
        waitUntil("off") { !model.state!!.notificationsOn }
        assertNull(world.alarm.at)
    }

    @Test
    fun aFailedSaveSaysSoAndKeepsTheDraft() {
        val model = open()
        model.onAdd()
        model.onText("Bring the kite")
        world.store.savesFail = true
        model.onSave()
        waitUntil("an answer") { model.notice != null }
        assertEquals(DashboardNotice.NOT_SAVED, model.notice)
        assertEquals("Bring the kite", model.draft!!.text)
        assertFalse(model.saving)
    }

    @Test
    fun settingsAreSaved() {
        val model = open()
        assertEquals(LocalDate.of(2026, 12, 25), model.holidayDates[OccasionKind.CHRISTMAS_DAY])
        assertEquals(HOLIDAY_KINDS.toSet(), model.holidayDates.keys)
        model.onShowDetails(true)
        model.onQuietStart(LocalTime.of(23, 15))
        model.onQuietEnd(LocalTime.of(7, 0))
        model.onDailyLimit(3)
        model.onBirthdayEarly(7)
        model.onHoliday(OccasionKind.CHRISTMAS_DAY, true)
        waitUntil("all of it") { model.lists.upcoming.isNotEmpty() }
        assertEquals(
            DashboardState(
                showDetails = true, quietStartMinute = 23 * 60 + 15, quietEndMinute = 7 * 60, dailyLimit = 3, birthdayEarlyDays = 7,
                holidays = setOf("CHRISTMAS_DAY"),
            ),
            saved,
        )
    }

    @Test
    fun peopleComeFromXVaultWithConfirmedDetailsOnly() {
        world.person("Cleo Marrowick", birthday = "January 2", event = "Kite festival January 9")
        world.person("Bram Tidewell", birthday = "3/4", suggestedBirthday = "January 5")
        val model = open()
        assertEquals(listOf(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 9)), model.lists.upcoming.map { it.day })
        assertTrue(model.lists.people.single { it.name == "Bram Tidewell" }.birthdayUnclear)

        model.onAddFor(model.lists.upcoming.last())
        assertEquals("Kite festival January 9", model.draft!!.text)
        assertEquals(LocalDate.of(2027, 1, 9), model.draft!!.date)
    }

    @Test
    fun aLockedVaultIsSaidPlainly() {
        world.vaultLocked = true
        val model = open()
        assertFalse(model.peopleReadable)
        assertTrue(model.state != null)
    }
}
