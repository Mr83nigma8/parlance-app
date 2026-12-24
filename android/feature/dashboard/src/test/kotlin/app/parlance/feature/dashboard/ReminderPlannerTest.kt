package app.parlance.feature.dashboard

import app.parlance.core.occasions.OccasionKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What's due and when to look again. TEST DATA: the people are invented IDs. */
class ReminderPlannerTest {
    private val newYork = ZoneId.of("America/New_York")
    private val losAngeles = ZoneId.of("America/Los_Angeles")

    private fun at(text: String, zone: ZoneId = newYork): ZonedDateTime = LocalDateTime.parse(text).atZone(zone)

    private fun own(id: String, at: String, personId: String? = null) = StoredReminder(id, personId, "TEST $id", at)

    private fun state(vararg reminders: StoredReminder) = DashboardState(reminders.toList(), notificationsOn = true)

    private fun plan(state: DashboardState, now: ZonedDateTime, birthdays: Map<String, MonthDay>? = emptyMap()) =
        ReminderPlanner.plan(state, birthdays, now)

    /** Plans and records, as ReminderCenter does. */
    private fun step(
        state: DashboardState,
        now: ZonedDateTime,
        birthdays: Map<String, MonthDay>? = emptyMap(),
    ): Triple<List<String>, DashboardState, Instant> {
        val plan = plan(state, now, birthdays)
        return Triple(plan.due.map { it.key }, state.after(plan, now, counted = true), plan.nextAt)
    }

    @Test
    fun aReminderIsDueAtItsTimeAndOnlyOnce() {
        val start = state(own("a", "2026-12-24T09:15"))
        val (before, waiting, next) = step(start, at("2026-12-24T09:00"))
        assertEquals(emptyList<String>(), before)
        assertEquals(at("2026-12-24T09:15").toInstant(), next)

        val (due, shown, _) = step(waiting, at("2026-12-24T09:15"))
        assertEquals(listOf("a"), due)
        assertTrue(shown.reminders.single().done)
        assertEquals(emptyList<String>(), step(shown, at("2026-12-24T09:16")).first)
    }

    @Test
    fun aLateAlarmOrAPhoneThatWasOffStillShowsIt() {
        val (due, _, _) = step(state(own("a", "2026-12-24T09:15"), own("b", "2026-12-23T12:00")), at("2026-12-26T11:00"))
        assertEquals(listOf("b", "a"), due)
    }

    @Test
    fun offAndDoneRemindersNeverCome() {
        val state = state(own("a", "2026-12-24T09:15").copy(enabled = false), own("b", "2026-12-24T09:15").copy(done = true))
        val plan = plan(state, at("2026-12-24T09:30"))
        assertTrue(plan.due.isEmpty())
        assertEquals("only the daily look is left", at("2026-12-24T10:00").toInstant(), plan.nextAt)
    }

    @Test
    fun quietHoursHoldARemindersUntilTheyEnd() {
        val (held, state, next) = step(state(own("a", "2026-12-24T23:00")), at("2026-12-24T23:20"))
        assertTrue(held.isEmpty())
        assertEquals(at("2026-12-25T08:00").toInstant(), next)
        assertEquals(listOf("a"), step(state, at("2026-12-25T08:00")).first)
    }

    @Test
    fun theDailyLimitMovesTheRestToTomorrow() {
        val start = state(own("a", "2026-12-24T09:00"), own("b", "2026-12-24T09:01"), own("c", "2026-12-24T09:02")).copy(dailyLimit = 2)
        val (first, state, next) = step(start, at("2026-12-24T09:30"))
        assertEquals(listOf("a", "b"), first)
        assertEquals(2, state.countedNotices)
        assertEquals("the daily look comes first", at("2026-12-24T10:00").toInstant(), next)
        val (none, later, tomorrow) = step(state, at("2026-12-24T10:00"))
        assertTrue(none.isEmpty())
        assertEquals(at("2026-12-25T08:00").toInstant(), tomorrow)
        val (rest, after, _) = step(later, at("2026-12-25T08:00"))
        assertEquals(listOf("c"), rest)
        assertEquals(1, after.countedNotices)
    }

    @Test
    fun mutedPeopleAreLeftOutAndUnmutingBringsNoOldOnes() {
        val now = at("2026-12-24T12:00")
        val muted = state(own("a", "2026-12-24T09:00", "p1"), own("b", "2026-12-24T09:00", "p2")).withPersonMuted("p1", true, now)
        val (due, state, _) = step(muted, now, mapOf("p1" to MonthDay.of(12, 24)))
        assertEquals(listOf("b"), due)

        val again = state.withPersonMuted("p1", false, now)
        assertTrue(again.reminders.first { it.id == "a" }.done)
        assertEquals("a birthday that's today still counts", listOf(NoticeKeys.birthday("p1")), step(again, now, mapOf("p1" to MonthDay.of(12, 24))).first)
    }

    @Test
    fun turningNotificationsOnBringsNoOldOnes() {
        val now = at("2026-12-24T12:00")
        val on = state(own("a", "2026-12-24T09:00"), own("b", "2026-12-24T13:00")).copy(notificationsOn = false).turnedOn(now)
        val (due, _, next) = step(on, now)
        assertTrue(due.isEmpty())
        assertEquals(at("2026-12-24T13:00").toInstant(), next)
    }

    @Test
    fun aBirthdayComesEarlyThenOnTheDayThenNextYear() {
        val birthdays = mapOf("p1" to MonthDay.of(3, 3))
        val early = NoticeKeys.birthdayEarly("p1")
        val onTheDay = NoticeKeys.birthday("p1")
        val seen = mutableListOf<Pair<String, String>>()
        var state = state()
        var now = at("2027-02-20T09:00")
        while (now < at("2028-03-10T00:00")) {
            val (due, after, next) = step(state, now, birthdays)
            due.forEach { seen += it to now.toLocalDateTime().toString() }
            state = after
            assertTrue("time moves on", next > now.toInstant())
            now = next.atZone(newYork)
        }
        assertEquals(
            listOf(
                early to "2027-02-28T10:00", onTheDay to "2027-03-03T10:00",
                early to "2028-02-29T10:00", onTheDay to "2028-03-03T10:00",
            ),
            seen,
        )
    }

    @Test
    fun aLeapDayBirthdayComesEveryYear() {
        val birthdays = mapOf("p1" to MonthDay.of(2, 29))
        assertEquals(listOf(NoticeKeys.birthday("p1")), step(state(), at("2027-02-28T10:00"), birthdays).first)
        assertEquals(LocalDate.of(2028, 2, 29), plan(state(), at("2028-02-29T10:00"), birthdays).due.single().day)
    }

    @Test
    fun flyingWestOrSettingTheClockBackNeverRepeatsABirthday() {
        val birthdays = mapOf("p1" to MonthDay.of(3, 3))
        val (due, state, _) = step(state(), at("2027-03-03T10:00"), birthdays)
        assertEquals(1, due.size)
        for (now in listOf(at("2027-03-03T07:01", losAngeles), at("2027-03-03T10:00", losAngeles), at("2027-03-02T10:00"))) {
            assertFalse(NoticeKeys.birthday("p1") in step(state, now, birthdays).first)
        }
    }

    @Test
    fun aClockThatWasWrongForAWhileDoesntSilenceLaterBirthdays() {
        val birthdays = mapOf("p1" to MonthDay.of(3, 3))
        val (_, wrong, _) = step(state(), at("2035-03-03T10:00"), birthdays)
        assertEquals(listOf(NoticeKeys.birthday("p1")), step(wrong, at("2027-03-03T10:00"), birthdays).first)
    }

    @Test
    fun aBirthdayHeldPastItsDayStillComesButOnlyForTwoDays() {
        val birthdays = mapOf("p1" to MonthDay.of(3, 3))
        val planned = step(state(), at("2027-03-02T12:00"), birthdays).second
        assertEquals(LocalDate.of(2027, 3, 3), plan(planned, at("2027-03-05T09:00"), birthdays).due.single().day)
        assertTrue(plan(planned, at("2027-03-06T09:00"), birthdays).due.isEmpty())
        assertTrue("one only just added isn't announced late", plan(state(), at("2027-03-04T09:00"), birthdays).due.isEmpty())
    }

    @Test
    fun aLockedVaultKeepsBirthdaysPlannedAndLooksAgainSoon() {
        val birthdays = mapOf("p1" to MonthDay.of(3, 3))
        val planned = step(state(), at("2027-03-02T12:00"), birthdays).second
        val (due, state, next) = step(planned, at("2027-03-03T10:00"), null)
        assertTrue(due.isEmpty())
        assertEquals(at("2027-03-03T11:00").toInstant(), next)
        assertEquals(listOf(NoticeKeys.birthday("p1")), step(state, at("2027-03-04T09:00"), birthdays).first)
    }

    @Test
    fun birthdaysCanBeTurnedOffOrKeptToTheDay() {
        val birthdays = mapOf("p1" to MonthDay.of(3, 3))
        val now = at("2027-03-01T10:00")
        assertEquals(1, plan(state(), now, birthdays).due.size)
        assertTrue(plan(state().copy(birthdayEarlyDays = 0), now, birthdays).due.isEmpty())
        assertTrue(plan(state().copy(birthdaysOn = false), at("2027-03-03T10:00"), birthdays).due.isEmpty())
    }

    @Test
    fun onlyHolidaysSwitchedOnComeAndEachOnlyOnce() {
        val now = at("2027-01-31T10:00")
        assertTrue(plan(state(), now).due.isEmpty())
        val (due, state, _) = step(state().copy(holidays = setOf(OccasionKind.VALENTINES_DAY.name)), now)
        assertEquals(listOf(NoticeKeys.holiday(OccasionKind.VALENTINES_DAY)), due)
        for (day in 1..14) assertTrue(step(state, now.plusDays(day.toLong())).first.isEmpty())
        assertEquals(14, HOLIDAY_KINDS.size)
    }

    @Test
    fun aReminderKeepsItsWallTimeInAnotherTimeZoneAndASnoozeKeepsItsMoment() {
        val state = state(own("a", "2026-12-24T15:00"))
        assertEquals(at("2026-12-24T15:00", losAngeles).toInstant(), plan(state, at("2026-12-24T11:00", losAngeles)).nextAt)

        val snoozed = state.snoozed("a", SnoozeStep.HOUR, at("2026-12-24T15:10"))
        assertEquals(at("2026-12-24T13:10", losAngeles).toInstant(), plan(snoozed, at("2026-12-24T12:20", losAngeles)).nextAt)
    }

    @Test
    fun snoozingStartsFromItsTimeOrFromNowWhicheverIsLater() {
        val now = at("2026-12-24T15:10")
        val ahead = state(own("a", "2026-12-26T09:00")).snoozed("a", SnoozeStep.DAY, now)
        assertEquals(at("2026-12-27T09:00").toInstant(), ahead.reminders.single().dueAt(newYork))
        val past = state(own("a", "2026-12-24T09:00").copy(done = true)).snoozed("a", SnoozeStep.WEEK, now)
        assertEquals(at("2026-12-31T15:10").toInstant(), past.reminders.single().dueAt(newYork))
        assertFalse(past.reminders.single().done)
    }

    @Test
    fun aSnoozedBirthdayComesBackOnce() {
        val birthdays = mapOf("p1" to MonthDay.of(3, 3))
        val key = NoticeKeys.birthday("p1")
        val shown = step(state(), at("2027-03-03T10:00"), birthdays).second
        val snoozed = shown.snoozed(key, SnoozeStep.HOUR, at("2027-03-03T10:05"))
        assertEquals(at("2027-03-03T11:05").toInstant(), plan(snoozed, at("2027-03-03T10:06"), birthdays).nextAt)
        val (due, after, _) = step(snoozed, at("2027-03-03T11:05"), birthdays)
        assertEquals(listOf(key), due)
        assertTrue(step(after, at("2027-03-03T11:06"), birthdays).first.isEmpty())
        assertEquals("an unknown key changes nothing", after, after.snoozed("birthday:p9", SnoozeStep.HOUR, at("2027-03-03T12:00")))
    }

    @Test
    fun aRepeatedHourStillMakesProgress() {
        // Clocks go back at 2 AM on November 7, 2027 in New York.
        val state = state(own("a", "2027-11-07T01:30")).copy(quietHoursOn = false)
        assertEquals(at("2027-11-07T01:30").toInstant(), plan(state, at("2027-11-07T00:30")).nextAt)
        assertEquals(listOf("a"), step(state, at("2027-11-07T01:30").withLaterOffsetAtOverlap()).first)
    }

    @Test
    fun blockedNotificationsAreDoneWithoutUsingTheLimit() {
        val now = at("2026-12-24T09:30")
        val state = state(own("a", "2026-12-24T09:00"))
        val after = state.after(plan(state, now), now, counted = false)
        assertTrue(after.reminders.single().done)
        assertEquals(0, after.countedNotices)
    }

    @Test
    fun quietHoursSayWhenAReminderComes() {
        val quiet = DashboardState().quietHours
        assertEquals(minuteOfDay(480), quiet.heldUntil(minuteOfDay(22 * 60)))
        assertEquals(minuteOfDay(480), quiet.heldUntil(minuteOfDay(60)))
        assertEquals(null, quiet.heldUntil(minuteOfDay(480)))
        assertEquals(null, DashboardState(quietHoursOn = false).quietHours.heldUntil(minuteOfDay(60)))
    }
}
