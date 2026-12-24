package app.parlance.feature.dashboard

import app.parlance.core.occasions.OccasionKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dashboard's lists. TEST DATA: everyone here is invented. */
class DashboardListsTest {
    private val zone = ZoneId.of("America/New_York")
    private val now = LocalDateTime.parse("2026-12-23T12:00").atZone(zone)
    private val event = PersonEvent("e1", "Kite festival January 9", WrittenDate(MonthDay.of(1, 9), null), Instant.parse("2026-12-20T12:00:00Z"))
    private val cleo = DashboardPerson("p1", "Cleo Marrowick", birthday = MonthDay.of(1, 2), events = listOf(event))
    private val bram = DashboardPerson("p2", "Bram Tidewell", birthdayUnclear = true)
    private val anouk = DashboardPerson("p3", "Anouk Farrow", birthday = MonthDay.of(7, 1))

    private fun own(id: String, at: String, personId: String? = null) = StoredReminder(id, personId, "TEST $id", at)

    @Test
    fun comingUpMixesBirthdaysEventsAndChosenHolidaysInOrder() {
        val state = DashboardState(holidays = setOf(OccasionKind.CHRISTMAS_DAY.name))
        val upcoming = DashboardLists.from(state, listOf(cleo, bram, anouk), now).upcoming

        assertEquals(
            listOf(LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 9)),
            upcoming.map { it.day },
        )
        assertEquals(OccasionKind.CHRISTMAS_DAY, upcoming[0].holiday)
        assertEquals("Cleo Marrowick", upcoming[1].personName)
        assertEquals("Kite festival January 9", upcoming[2].eventText)
    }

    @Test
    fun anEventThatHasPassedIsntMovedToNextYear() {
        val old = PersonEvent("e2", "Ferry trip March 4", WrittenDate(MonthDay.of(3, 4), null), Instant.parse("2026-02-01T12:00:00Z"))
        val later = LocalDateTime.parse("2027-02-20T12:00").atZone(zone)
        assertTrue(DashboardLists.from(DashboardState(), listOf(DashboardPerson("p1", "Cleo", events = listOf(old))), later).upcoming.isEmpty())
    }

    @Test
    fun peopleShowWhatsNextForEachSoonestFirst() {
        val state = DashboardState(
            reminders = listOf(
                own("late", "2027-02-01T09:00", "p1"),
                own("soon", "2026-12-24T09:00", "p3"),
                own("off", "2026-12-24T08:00", "p2").copy(enabled = false),
            ),
            mutedPeople = setOf("p2"),
        )
        val people = DashboardLists.from(state, listOf(cleo, bram, anouk), now).people

        assertEquals(listOf("p3", "p1", "p2"), people.map { it.id })
        assertEquals("TEST soon", people[0].nextText)
        assertNull("their birthday comes first", people[1].nextText)
        assertEquals(LocalDate.of(2027, 1, 2), people[1].nextAt!!.toLocalDate())
        assertNull(people[2].nextAt)
        assertTrue(people[2].muted && people[2].birthdayUnclear)
    }

    @Test
    fun remindersSayHowTheyStand() {
        val snoozed = own("snoozed", "2026-12-22T09:00").copy(snoozedUntil = now.plusHours(1).toInstant().toEpochMilli())
        val state = DashboardState(
            reminders = listOf(
                own("past", "2026-12-20T09:00").copy(done = true), own("off", "2026-12-30T09:00").copy(enabled = false),
                own("held", "2026-12-23T09:00"), own("on", "2026-12-24T09:00", "gone"), snoozed,
            ),
            notificationsOn = true,
        )
        val reminders = DashboardLists.from(state, listOf(cleo), now).reminders

        assertEquals(listOf("held", "snoozed", "on", "off", "past"), reminders.map { it.id })
        assertEquals(
            listOf(ReminderStatus.WAITING, ReminderStatus.SNOOZED, ReminderStatus.ON, ReminderStatus.OFF, ReminderStatus.PAST),
            reminders.map { it.status },
        )
        assertTrue(reminders[2].personMissing)
        assertFalse("not while X Vault can't be read", DashboardLists.from(state, null, now).reminders[2].personMissing)
        val off = DashboardLists.from(state.copy(notificationsOn = false), listOf(cleo), now).reminders
        assertEquals(ReminderStatus.PAST, off.first { it.id == "held" }.status)
    }

    @Test
    fun nothingPersonalIsInToString() {
        val state = DashboardState(listOf(own("secret-id", "2026-12-24T09:00", "p1")))
        val lists = DashboardLists.from(state, listOf(cleo), now)
        val words = NoticeDetails("TEST Cleo", "Kite")
        for (value in listOf(state, state.reminders, cleo, event, lists, lists.upcoming, lists.reminders, lists.people, words)) {
            for (text in listOf("Cleo", "TEST", "Kite")) assertFalse(text, value.toString().contains(text))
        }
    }
}
