package app.parlance.core.reminders

import app.parlance.core.reminders.ReminderTime.Birthday
import app.parlance.core.reminders.ReminderTime.Custom
import app.parlance.core.reminders.ReminderTime.Event
import app.parlance.core.reminders.ReminderTime.FollowUp
import app.parlance.core.reminders.ReminderTime.IfNoReply
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. All IDs and dates are invented. The default clock is 09:00 in Chicago on January 15. */
class ReminderSchedulerTest {
    private val chicago = ZoneId.of("America/Chicago")
    private val overnight = QuietHours(LocalTime.of(22, 0), LocalTime.of(7, 0))
    private val midday = QuietHours(LocalTime.NOON, LocalTime.of(13, 30))
    private val today = scheduler()
    private val lastMessage = zoned("2026-01-14T18:00")

    private fun scheduler(now: String = "2026-01-15T15:00:00Z", zone: ZoneId = chicago) =
        ReminderScheduler(Clock.fixed(Instant.parse(now), zone))

    private fun local(time: String) = LocalDateTime.parse(time)
    private fun zoned(time: String) = local(time).atZone(chicago)
    private fun item(timing: ReminderTime) = Reminder("r-001", "p-001", timing)
    private fun custom(time: String, id: String = "r-001") = Reminder(id, "p-001", Custom(local(time)))

    private fun next(
        timing: ReminderTime,
        quiet: QuietHours? = null,
        scheduler: ReminderScheduler = today,
    ) = scheduler.plan(listOf(item(timing)), quiet).single()

    private fun assertAt(expected: String, result: ScheduledReminder) {
        assertEquals(zoned(expected).toInstant(), result.fireAt)
    }

    @Test fun birthdayWithoutYearFiresThisYear() {
        val result = next(Birthday(MonthDay.of(2, 7)))
        assertAt("2026-02-07T10:00", result)
        assertEquals(ReminderKind.BIRTHDAY, result.kind)
    }

    @Test fun knownBirthYearStillRecursAnnually() {
        assertAt("2027-01-13T10:00", next(Birthday(MonthDay.of(1, 13), 1992)))
    }

    @Test fun birthdaysTodayAreStillDueBeforeTheChosenTime() {
        assertAt("2026-01-15T10:00", next(Birthday(MonthDay.of(1, 15))))
    }

    @Test fun birthdayAlreadyPassedTodayMovesToNextYear() {
        assertAt("2027-01-15T08:00", next(Birthday(MonthDay.of(1, 15), at = LocalTime.of(8, 0))))
    }

    @Test fun birthdayLeadIsInCalendarDays() {
        assertAt("2026-03-08T10:00", next(Birthday(MonthDay.of(3, 9), daysBefore = 1)))
    }

    @Test fun passedLeadTimeDoesNotFireAgainOnTheBirthday() {
        assertAt("2027-01-14T10:00", next(Birthday(MonthDay.of(1, 15), daysBefore = 1)))
    }

    @Test fun januaryBirthdayCanFireInDecember() {
        assertAt("2026-12-31T10:00", next(Birthday(MonthDay.of(1, 1), daysBefore = 1)))
    }

    @Test fun lastYearsBirthdayStillInQuietHoursIsDeliveredThisMorning() {
        val clock = scheduler("2027-01-01T08:00:00Z")
        val birthday = Birthday(MonthDay.of(12, 31), at = LocalTime.of(23, 0))
        assertAt("2027-01-01T07:00", next(birthday, overnight, clock))
    }

    @Test fun leapBirthdayUsesFebruary28InOrdinaryYears() {
        assertAt("2026-02-28T10:00", next(Birthday(MonthDay.of(2, 29), 2000)))
    }

    @Test fun leapBirthdayUsesFebruary29InLeapYears() {
        val clock = scheduler("2028-02-28T17:00:00Z")
        assertAt("2028-02-29T10:00", next(Birthday(MonthDay.of(2, 29)), scheduler = clock))
    }

    @Test fun leapBirthdayIsAdjustedBeforeSubtractingLead() {
        assertAt("2026-02-27T10:00", next(Birthday(MonthDay.of(2, 29), daysBefore = 1)))
    }

    @Test fun invalidKnownBirthDateIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { Birthday(MonthDay.of(2, 29), 2001) }
    }

    @Test fun eventUsesTheChosenTime() {
        val result = next(Event(zoned("2026-01-18T17:30")))
        assertEquals(ReminderKind.EVENT, result.kind)
        assertAt("2026-01-18T17:30", result)
    }

    @Test fun eventLeadCanCrossMidnightAndYearEnd() {
        val event = Event(zoned("2027-01-01T01:00"), Duration.ofMinutes(90))
        assertAt("2026-12-31T23:30", next(event))
    }

    @Test fun eventLeadIsAppliedBeforeQuietHours() {
        val event = Event(zoned("2026-01-16T08:00"), Duration.ofHours(2))
        assertAt("2026-01-16T07:00", next(event, overnight))
    }

    @Test fun explicitFollowUpUsesItsSpecifiedMinute() {
        val result = next(FollowUp(local("2026-01-15T09:37")))
        assertEquals(ReminderKind.FOLLOW_UP, result.kind)
        assertAt("2026-01-15T09:37", result)
    }

    @Test fun noReplyAfterNDaysUsesLastMessageTime() {
        val result = next(IfNoReply(lastMessage, days = 3))
        assertEquals(ReminderKind.FOLLOW_UP, result.kind)
        assertAt("2026-01-17T18:00", result)
    }

    @Test fun unrelatedOlderReplyDoesNotCancelFollowUp() {
        val timing = IfNoReply(lastMessage, 1, lastMessage.toInstant().minusSeconds(1))
        assertAt("2026-01-15T18:00", next(timing))
    }

    @Test fun replyAtTheSameTimestampCancelsFollowUp() {
        val timing = IfNoReply(lastMessage, 1, lastMessage.toInstant())
        assertTrue(today.plan(listOf(item(timing))).isEmpty())
    }

    @Test fun laterReplyCancelsEvenASnoozedFollowUp() {
        val timing = IfNoReply(lastMessage, 1, lastMessage.toInstant().plusSeconds(20))
        val pending = item(timing).copy(snoozedUntil = zoned("2026-01-17T10:00").toInstant())
        assertTrue(today.plan(listOf(pending)).isEmpty())
    }

    @Test fun noReplyDelayMustBePositive() {
        assertThrows(IllegalArgumentException::class.java) { IfNoReply(lastMessage, 0) }
    }

    @Test fun customReminderReturnsOnlyItsTimingKindAndIds() {
        val result = today.plan(listOf(custom("2026-01-16T16:00"))).single()
        val expected = ScheduledReminder(Instant.parse("2026-01-16T22:00:00Z"), ReminderKind.CUSTOM, "r-001", "p-001")
        assertEquals(expected, result)
    }

    @Test fun dueExactlyNowIsIncluded() {
        assertAt("2026-01-15T09:00", next(Custom(local("2026-01-15T09:00"))))
    }

    @Test fun expiredOneShotsAreSkipped() {
        val before = local("2026-01-15T08:59")
        val times = listOf(
            Custom(before),
            FollowUp(before),
            Event(before.atZone(chicago)),
            IfNoReply(lastMessage.minusDays(2), 1),
        )
        assertTrue(today.plan(times.mapIndexed { index, time -> item(time).copy(id = "r-$index") }).isEmpty())
    }

    @Test fun quietStartIsInclusive() {
        assertAt("2026-01-15T13:30", next(Custom(local("2026-01-15T12:00")), midday))
    }

    @Test fun quietEndIsExclusive() {
        assertAt("2026-01-15T13:30", next(Custom(local("2026-01-15T13:30")), midday))
    }

    @Test fun justBeforeQuietStartIsUnchanged() {
        assertAt("2026-01-15T11:59:59", next(Custom(local("2026-01-15T11:59:59")), midday))
    }

    @Test fun eveningInsideQuietHoursMovesToTomorrow() {
        assertAt("2026-01-16T07:00", next(Custom(local("2026-01-15T22:00")), overnight))
    }

    @Test fun morningInsideQuietHoursStaysOnTheSameDay() {
        assertAt("2026-01-16T07:00", next(FollowUp(local("2026-01-16T06:59")), overnight))
    }

    @Test fun equalQuietEndpointsTurnQuietOff() {
        val disabled = QuietHours(LocalTime.NOON, LocalTime.NOON)
        assertAt("2026-01-15T12:00", next(Custom(local("2026-01-15T12:00")), disabled))
    }

    @Test fun pastDeadlineStillDeferredByQuietHoursIsIncluded() {
        val clock = scheduler("2026-01-15T19:00:00Z")
        assertAt("2026-01-15T13:30", next(Custom(local("2026-01-15T12:10")), midday, clock))
    }

    @Test fun quietHoursThatEndAtMidnightRollToNextYear() {
        val quiet = QuietHours(LocalTime.of(20, 0), LocalTime.MIDNIGHT)
        assertAt("2027-01-01T00:00", next(Custom(local("2026-12-31T21:00")), quiet))
    }

    @Test fun disabledRemindersDoNotConsumeSlots() {
        val off = custom("2026-01-15T09:30", "r-off").copy(enabled = false)
        val active = custom("2026-01-15T10:30")
        assertAt("2026-01-15T10:30", today.plan(listOf(off, active), dailyLimit = 1).single())
    }

    @Test fun muteMatchesExactlyAndSuppressesEveryKindForThatPerson() {
        val muted = listOf(
            item(Birthday(MonthDay.of(3, 1))),
            item(Event(zoned("2026-01-16T16:00"))),
            item(IfNoReply(lastMessage, 3)),
            custom("2026-01-17T12:00"),
        ).mapIndexed { index, reminder -> reminder.copy(id = "r-$index") }
        val other = custom("2026-01-18T12:00").copy(personId = "p-0010")
        val result = today.plan(muted + other, mutedPersonIds = setOf("p-001"))
        assertEquals("p-0010", result.single().personId)
    }

    @Test fun muteOverridesSnooze() {
        val reminder = custom("2026-01-15T09:15").copy(snoozedUntil = zoned("2026-01-15T10:00").toInstant())
        assertTrue(today.plan(listOf(reminder), mutedPersonIds = setOf(reminder.personId)).isEmpty())
    }

    @Test fun debugStringsOmitIdentifiers() {
        val reminder = custom("2026-01-15T10:00")
        val result = today.plan(listOf(reminder)).single()
        for (value in listOf(reminder.toString(), result.toString())) {
            assertFalse(value.contains(reminder.id))
            assertFalse(value.contains(reminder.personId))
        }
    }

    @Test fun blankPersonIdIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { custom("2026-01-15T10:00").copy(personId = " ") }
    }

    @Test fun snoozeKeepsAnAlreadyDueOneShotPending() {
        val reminder = custom("2026-01-15T08:00").copy(snoozedUntil = zoned("2026-01-15T09:20").toInstant())
        assertAt("2026-01-15T09:20", today.plan(listOf(reminder)).single())
    }

    @Test fun snoozeCannotAdvanceAnUpcomingOneShot() {
        val reminder = custom("2026-01-16T08:00").copy(snoozedUntil = zoned("2026-01-15T09:20").toInstant())
        assertAt("2026-01-16T08:00", today.plan(listOf(reminder)).single())
    }

    @Test fun snoozedBirthdayIsNotLostUntilNextYear() {
        val birthday = item(Birthday(MonthDay.of(1, 14))).copy(snoozedUntil = zoned("2026-01-15T10:00").toInstant())
        assertAt("2026-01-15T10:00", today.plan(listOf(birthday)).single())
    }

    @Test fun expiredBirthdaySnoozeReturnsToAnnualRule() {
        val birthday = item(Birthday(MonthDay.of(1, 14))).copy(snoozedUntil = zoned("2026-01-15T08:00").toInstant())
        assertAt("2027-01-14T10:00", today.plan(listOf(birthday)).single())
    }

    @Test fun snoozeIsStillSubjectToQuietHours() {
        val reminder = custom("2026-01-15T16:00").copy(snoozedUntil = zoned("2026-01-15T23:00").toInstant())
        assertAt("2026-01-16T07:00", today.plan(listOf(reminder), overnight).single())
    }

    @Test fun inputOrderIsPreservedForIdenticalDeadlines() {
        val ids = listOf("r-b", "r-a", "r-d", "r-c")
        val reminders = ids.map { custom("2026-01-15T15:00", it) }
        val result = today.plan(reminders, dailyLimit = 2)
        assertEquals(ids, result.map { it.reminderId })
        assertAt("2026-01-15T15:00", result[1])
        assertAt("2026-01-16T00:00", result[2])
        assertAt("2026-01-16T00:00", result[3])
    }

    @Test fun earlierDeadlineGoesFirstWhenQuietHoursCombineThem() {
        val later = custom("2026-01-16T02:00", "r-1")
        val earlier = custom("2026-01-15T23:00", "r-2")
        val result = today.plan(listOf(later, earlier), overnight, dailyLimit = 1)
        assertEquals(listOf("r-2", "r-1"), result.map { it.reminderId })
        assertAt("2026-01-16T07:00", result.first())
        assertAt("2026-01-17T07:00", result.last())
    }

    @Test fun overflowStaysAheadOfLaterArrivalsAcrossMultipleDays() {
        val reminders = listOf(
            custom("2026-01-16T10:00", "r-3"),
            custom("2026-01-15T12:00", "r-2"),
            custom("2026-01-15T10:00", "r-1"),
        )
        val result = today.plan(reminders, overnight, dailyLimit = 1)
        assertEquals(listOf("r-1", "r-2", "r-3"), result.map { it.reminderId })
        assertAt("2026-01-15T10:00", result[0])
        assertAt("2026-01-16T07:00", result[1])
        assertAt("2026-01-17T07:00", result[2])
    }

    @Test fun localDatesGetSeparateLimitsEvenWithinOneUtcDay() {
        val a = custom("2026-01-15T23:30", "r-1")
        val b = custom("2026-01-16T00:15", "r-2")
        val result = today.plan(listOf(a, b), dailyLimit = 1)
        assertAt("2026-01-16T00:15", result.last())
    }

    @Test fun alreadyDeliveredRemindersCountOnlyToday() {
        val a = custom("2026-01-15T09:15", "r-1")
        val b = custom("2026-01-16T16:00", "r-2")
        val result = today.plan(listOf(a, b), dailyLimit = 2, firedToday = 2)
        assertAt("2026-01-16T00:00", result.first())
        assertAt("2026-01-16T16:00", result.last())
    }

    @Test fun overflowCanCrossNewYear() {
        val reminders = listOf("r-1", "r-2").map { custom("2026-12-31T18:00", it) }
        assertAt("2027-01-01T07:00", today.plan(reminders, overnight, dailyLimit = 1).last())
    }

    @Test fun zeroLimitPausesAllReminders() {
        assertTrue(today.plan(listOf(custom("2026-01-15T10:00")), dailyLimit = 0).isEmpty())
    }

    @Test fun negativeLimitIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { today.plan(emptyList(), dailyLimit = -1) }
    }

    @Test fun repeatedPlansHaveNoHiddenDeliveryState() {
        val input = listOf("r-x", "r-y").map { custom("2026-01-15T10:00", it) }
        assertEquals(today.plan(input, overnight, 1), today.plan(input, overnight, 1))
    }

    @Test fun springGapShiftsTheMissingTimeForwardOneHour() {
        val result = next(Custom(local("2026-03-08T02:30")))
        assertEquals(Instant.parse("2026-03-08T08:30:00Z"), result.fireAt)
    }

    @Test fun quietHoursEndingInTheGapStopAsSoonAsTheClockJumps() {
        val quiet = QuietHours(LocalTime.of(22, 0), LocalTime.of(2, 30))
        val result = next(Custom(local("2026-03-08T01:00")), quiet)
        assertEquals(Instant.parse("2026-03-08T08:00:00Z"), result.fireAt)
    }

    @Test fun springEventLeadUsesElapsedMinutes() {
        val result = next(Event(zoned("2026-03-08T03:30"), Duration.ofHours(1)))
        assertAt("2026-03-08T01:30", result)
    }

    @Test fun springNoReplyDayTakes23Hours() {
        val sent = zoned("2026-03-07T12:00")
        val result = next(IfNoReply(sent, 1))
        assertEquals(sent.toInstant().plus(Duration.ofHours(23)), result.fireAt)
    }

    @Test fun fallNoReplyDayTakes25Hours() {
        val sent = zoned("2026-10-31T12:00")
        val result = next(IfNoReply(sent, 1))
        assertEquals(sent.toInstant().plus(Duration.ofHours(25)), result.fireAt)
    }

    @Test fun ambiguousLocalFollowUpFiresOnlyAtTheFirstOccurrence() {
        val result = next(FollowUp(local("2026-11-01T01:15")))
        assertEquals(Instant.parse("2026-11-01T06:15:00Z"), result.fireAt)
    }

    @Test fun replanningDuringTheRepeatedHourDoesNotDuplicateFirstOccurrence() {
        val clock = scheduler("2026-11-01T07:05:00Z")
        assertTrue(clock.plan(listOf(custom("2026-11-01T01:15"))).isEmpty())
    }

    @Test fun explicitLaterOffsetOfAnEventIsHonored() {
        val second = zoned("2026-11-01T01:15").withLaterOffsetAtOverlap()
        assertEquals(Instant.parse("2026-11-01T07:15:00Z"), next(Event(second)).fireAt)
    }

    @Test fun quietEndInTheRepeatedHourNeverMovesTheReminderBackwards() {
        val quiet = QuietHours(LocalTime.of(22, 0), LocalTime.of(1, 45))
        val second = zoned("2026-11-01T01:15").withLaterOffsetAtOverlap()
        assertEquals(Instant.parse("2026-11-01T07:45:00Z"), next(Event(second), quiet).fireAt)
    }

    @Test fun bothCopiesOfTheRepeatedHourShareOneDailyLimit() {
        val first = zoned("2026-11-01T01:15")
        val a = item(Event(first))
        val b = item(Event(first.withLaterOffsetAtOverlap())).copy(id = "r-002")
        val result = today.plan(listOf(b, a), dailyLimit = 1)
        assertEquals(a.id, result.first().reminderId)
        assertAt("2026-11-02T00:00", result.last())
    }

    @Test fun eventTravelsAtItsOriginalLocalTime() {
        val clock = scheduler(zone = ZoneId.of("America/Los_Angeles"))
        val result = next(Event(zoned("2026-01-16T10:00")), scheduler = clock)
        assertEquals(Instant.parse("2026-01-16T18:00:00Z"), result.fireAt)
    }

    @Test fun birthdayTravelsAtTheSameWallTimeAcrossDateLine() {
        val clock = scheduler(zone = ZoneId.of("Asia/Tokyo"))
        val result = next(Birthday(MonthDay.of(1, 16)), scheduler = clock)
        assertEquals(Instant.parse("2026-01-16T01:00:00Z"), result.fireAt)
    }

    @Test fun snoozeKeepsItsExactInstantAcrossTravel() {
        val clock = scheduler(zone = ZoneId.of("Asia/Tokyo"))
        val until = Instant.parse("2026-01-16T01:30:00Z")
        val reminder = custom("2026-01-15T10:00").copy(snoozedUntil = until)
        assertEquals(until, clock.plan(listOf(reminder)).single().fireAt)
    }
}
