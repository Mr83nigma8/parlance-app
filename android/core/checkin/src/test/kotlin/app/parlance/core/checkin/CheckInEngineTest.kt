package app.parlance.core.checkin

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. Invented plan, opaque contact and timestamps. No live clock or delivery service. */
class CheckInEngineTest {
    private val start = Instant.parse("2026-04-14T16:00:00Z")
    private fun minute(n: Long) = start.plusSeconds(60 * n)
    private class TestClock(var fixed: Clock) : Clock() {
        override fun getZone(): ZoneId = fixed.zone
        override fun withZone(zone: ZoneId): Clock = fixed.withZone(zone)
        override fun instant(): Instant = fixed.instant()
    }
    private val clock = TestClock(Clock.fixed(start, ZoneOffset.UTC))
    private fun at(n: Long) { clock.fixed = Clock.fixed(minute(n), ZoneOffset.UTC) }

    private fun plan(
        times: Collection<Instant> = listOf(minute(30), minute(90)),
        end: Instant = minute(300),
        grace: Duration = Duration.ofMinutes(15),
        place: Place = Place.PUBLIC,
        first: Boolean = false,
        contact: String? = null,
    ) = SafetyPlan(start, end, place, times, contact, first, grace)

    private val engine = CheckInEngine(plan(), clock)
    private fun state(n: Long): State {
        at(n)
        return engine.status().state
    }

    @Test fun scheduledWakesAtStart() {
        assertEquals(State.SCHEDULED, state(-1))
        assertEquals(start, engine.status().nextWake)
    }

    @Test fun startIsInclusive() {
        assertEquals(State.SCHEDULED, state(-1))
        assertEquals(State.ACTIVE, state(0))
        assertEquals(minute(30), engine.status().nextWake)
    }

    @Test fun firstReminderMayCoincideWithStart() {
        val date = CheckInEngine(plan(listOf(start)), clock)
        assertEquals(State.CHECK_IN_DUE, date.status().state)
    }

    @Test fun dueAtTheExactInstant() {
        clock.fixed = Clock.fixed(minute(30).minusNanos(1), ZoneOffset.UTC)
        assertEquals(State.ACTIVE, engine.status().state)
        assertEquals(State.CHECK_IN_DUE, state(30))
    }

    @Test fun defaultGraceEndsAtFifteenMinutes() {
        assertEquals(State.CHECK_IN_DUE, state(44))
        assertEquals(minute(45), engine.status().nextWake)
        assertEquals(State.OVERDUE, state(45))
        assertNull(engine.status().nextWake)
    }

    @Test fun configurableGrace() {
        val date = CheckInEngine(plan(grace = Duration.ofMinutes(2)), clock)
        at(30)
        assertEquals(minute(32), date.status().nextWake)
        at(32)
        assertEquals(State.OVERDUE, date.status().state)
    }

    @Test fun zeroGraceIsImmediatelyOverdue() {
        val date = CheckInEngine(plan(grace = Duration.ZERO), clock)
        at(30)
        assertEquals(State.OVERDUE, date.status().state)
    }

    @Test fun earlyAnswerDoesNotClearFutureReminder() {
        at(29)
        assertFalse(engine.checkIn())
        assertEquals(State.CHECK_IN_DUE, state(30))
    }

    @Test fun answerRestoresActive() {
        at(30)
        assertTrue(engine.checkIn())
        assertEquals(State.ACTIVE, engine.status().state)
        assertEquals(minute(90), engine.status().nextWake)
        assertFalse(engine.checkIn())
    }

    @Test fun lateAnswerClearsProposal() {
        assertEquals(State.OVERDUE, state(50))
        assertTrue(engine.checkIn())
        assertEquals(State.ACTIVE, engine.status().state)
        assertNull(engine.status().proposal)
    }

    @Test fun lateAnswerAcknowledgesOnlyPastAndCurrent() {
        val date = CheckInEngine(plan(listOf(minute(1), minute(2), minute(3))), clock)
        at(2)
        assertTrue(date.checkIn())
        assertEquals(minute(3), date.status().nextCheckIn)
    }

    @Test fun wakingLateStillFindsOldestUnansweredTime() {
        assertEquals(State.OVERDUE, state(95))
        assertEquals(minute(30), engine.status().nextCheckIn)
    }

    @Test fun answeredPlanEndsAutomatically() {
        at(90)
        engine.checkIn()
        assertEquals(minute(300), engine.status().nextWake)
        assertEquals(State.ACTIVE, state(299))
        assertEquals(State.ENDED, state(300))
        assertNull(engine.status().nextWake)
    }

    @Test fun noRemindersWakesAtEnd() {
        val date = CheckInEngine(plan(emptyList()), clock)
        assertEquals(minute(300), date.status().nextWake)
        at(301)
        assertEquals(State.ENDED, date.status().state)
        assertFalse(date.extend(minute(400)))
    }

    @Test fun finalReminderSurvivesEndUntilAnswered() {
        val date = CheckInEngine(plan(listOf(minute(300))), clock)
        at(300)
        assertEquals(State.CHECK_IN_DUE, date.status().state)
        assertEquals(minute(315), date.status().nextWake)
        at(315)
        assertEquals(State.OVERDUE, date.status().state)
        assertTrue(date.checkIn())
        assertEquals(State.ENDED, date.status().state)
    }

    @Test fun onTimeFinalAnswerCanEndPlan() {
        val date = CheckInEngine(plan(listOf(minute(300))), clock)
        at(300)
        assertTrue(date.checkIn())
        assertEquals(State.ENDED, date.status().state)
    }

    @Test fun canEndFromEveryStartedState() {
        for (n in listOf(0L, 30L, 46L)) {
            at(n)
            val date = CheckInEngine(plan(), clock)
            assertTrue(date.endEarly())
            assertEquals(State.ENDED, date.status().state)
            assertNull(date.status().proposal)
            assertNull(date.status().nextCheckIn)
        }
    }

    @Test fun canCancelEveryOpenState() {
        for (n in listOf(-1L, 0L, 30L, 46L)) {
            at(n)
            val date = CheckInEngine(plan(), clock)
            assertTrue(date.cancel())
            assertEquals(State.CANCELLED, date.status().state)
            assertNull(date.status().nextWake)
            assertNull(date.status().proposal)
        }
    }

    @Test fun scheduledCannotEndEarlyOrAnswerOrSnooze() {
        at(-10)
        assertFalse(engine.endEarly())
        assertFalse(engine.checkIn())
        assertFalse(engine.snooze())
    }

    @Test fun terminalStatesRejectAllLaterCommands() {
        for (cancel in listOf(true, false)) {
            val date = CheckInEngine(plan(), clock)
            if (cancel) date.cancel() else date.endEarly()
            val terminal = date.status().state
            at(50)
            assertFalse(date.checkIn())
            assertFalse(date.snooze())
            assertFalse(date.extend(minute(400)))
            assertFalse(date.startSharing())
            assertFalse(date.endEarly())
            assertFalse(date.cancel())
            assertEquals(terminal, date.status().state)
        }
    }

    @Test fun extensionMovesEndWake() {
        val date = CheckInEngine(plan(emptyList()), clock)
        assertTrue(date.extend(minute(360)))
        at(300)
        assertEquals(State.ACTIVE, date.status().state)
        assertEquals(minute(360), date.status().nextWake)
    }

    @Test fun extensionNeverShortens() {
        assertFalse(engine.extend(minute(300)))
        assertFalse(engine.extend(minute(200)))
        assertEquals(minute(300), engine.status().expectedEnd)
    }

    @Test fun extensionDoesNotAcknowledgeReminder() {
        at(50)
        assertTrue(engine.extend(minute(310)))
        assertEquals(State.OVERDUE, engine.status().state)
    }

    @Test fun snoozeIsUnavailableBeforeDue() {
        assertFalse(engine.snooze())
        assertEquals(2, engine.status().snoozesRemaining)
    }

    @Test fun snoozeMovesDueAndGraceTogether() {
        at(31)
        assertTrue(engine.snooze())
        assertEquals(State.ACTIVE, engine.status().state)
        assertEquals(minute(41), engine.status().nextWake)
        assertEquals(State.CHECK_IN_DUE, state(41))
        assertEquals(minute(56), engine.status().nextWake)
        assertEquals(State.OVERDUE, state(56))
    }

    @Test fun snoozeOverdueWithdrawsPrompt() {
        at(46)
        assertTrue(engine.snooze())
        assertNull(engine.status().proposal)
        assertEquals(State.ACTIVE, engine.status().state)
        assertEquals(State.CHECK_IN_DUE, state(56))
    }

    @Test fun snoozeIsLimitedPerReminder() {
        at(30)
        assertTrue(engine.snooze())
        assertFalse(engine.snooze())
        at(40)
        assertTrue(engine.snooze())
        at(50)
        assertEquals(0, engine.status().snoozesRemaining)
        assertFalse(engine.snooze())
        assertEquals(State.OVERDUE, state(65))
    }

    @Test fun answeringResetsSnoozeCount() {
        at(30)
        engine.snooze()
        at(40)
        engine.checkIn()
        at(90)
        assertEquals(2, engine.status().snoozesRemaining)
        assertTrue(engine.snooze())
    }

    @Test fun cannotSnoozeIntoNextReminder() {
        at(80)
        assertFalse(engine.snooze())
        assertEquals(2, engine.status().snoozesRemaining)
    }

    @Test fun cannotSnoozeBeyondEnd() {
        val date = CheckInEngine(plan(listOf(minute(295))), clock)
        at(295)
        assertFalse(date.snooze())
    }

    @Test fun trustedContactNeverEnablesAutomaticSharing() {
        val date = CheckInEngine(plan(contact = "test-contact"), clock)
        for (n in listOf(-1L, 0L, 30L, 50L, 400L)) {
            at(n)
            assertFalse(date.status().sharingActive)
        }
    }

    @Test fun overdueOnlyProposesAskingOwnerEveryTime() {
        for (contact in listOf(null, "test-contact")) {
            val date = CheckInEngine(plan(contact = contact), clock)
            at(45)
            repeat(4) {
                assertEquals(Proposal.ASK_OWNER_TO_CONTACT_TRUSTED_PERSON, date.status().proposal)
                assertFalse(date.status().sharingActive)
            }
        }
        assertEquals(listOf(Proposal.ASK_OWNER_TO_CONTACT_TRUSTED_PERSON), Proposal.entries)
    }

    @Test fun noProposalBeforeGraceEnds() {
        for (n in listOf(-1L, 0L, 30L, 44L)) {
            at(n)
            assertNull(engine.status().proposal)
        }
    }

    @Test fun scheduledCannotStartSharing() {
        at(-1)
        assertFalse(engine.startSharing())
    }

    @Test fun explicitSessionDefaultsToThreeHours() {
        assertTrue(engine.startSharing())
        assertTrue(engine.status().sharingActive)
        assertEquals(minute(180), engine.status().sharingUntil)
        assertEquals(minute(30), engine.status().nextWake)
    }

    @Test fun sessionExpiresWithoutCommand() {
        engine.startSharing(Duration.ofMinutes(5))
        assertEquals(minute(5), engine.status().nextWake)
        at(4)
        assertTrue(engine.status().sharingActive)
        at(5)
        assertFalse(engine.status().sharingActive)
        assertEquals(minute(30), engine.status().nextWake)
    }

    @Test fun sharingMayExpireDuringGrace() {
        at(30)
        engine.startSharing(Duration.ofMinutes(5))
        assertEquals(minute(35), engine.status().nextWake)
        at(35)
        assertEquals(minute(45), engine.status().nextWake)
    }

    @Test fun sharingExpiryAlsoWakesWhenOverdue() {
        at(50)
        engine.startSharing(Duration.ofMinutes(2))
        assertEquals(minute(52), engine.status().nextWake)
        at(52)
        assertNull(engine.status().nextWake)
    }

    @Test fun sharingCanBeRevokedImmediately() {
        engine.startSharing()
        assertTrue(engine.stopSharing())
        assertFalse(engine.status().sharingActive)
        assertFalse(engine.stopSharing())
    }

    @Test fun canExplicitlyRestartAfterRevocation() {
        engine.startSharing()
        engine.stopSharing()
        at(3)
        assertTrue(engine.startSharing(Duration.ofMinutes(1)))
        assertEquals(minute(4), engine.status().sharingUntil)
    }

    @Test fun activePermissionCannotBeSilentlyRenewed() {
        engine.startSharing(Duration.ofMinutes(1))
        assertFalse(engine.startSharing())
        assertEquals(minute(1), engine.status().sharingUntil)
    }

    @Test fun cancellationRevokesSharing() {
        engine.startSharing()
        engine.cancel()
        assertFalse(engine.status().sharingActive)
    }

    @Test fun endingEarlyRevokesSharing() {
        engine.startSharing()
        engine.endEarly()
        assertFalse(engine.status().sharingActive)
    }

    @Test fun expectedEndCapsSharingEvenWithPendingReminder() {
        at(280)
        assertTrue(engine.startSharing())
        assertEquals(minute(300), engine.status().sharingUntil)
        at(300)
        assertFalse(engine.status().sharingActive)
        assertFalse(engine.startSharing())
    }

    @Test fun extensionNeverExtendsPermission() {
        at(280)
        engine.startSharing()
        engine.extend(minute(420))
        assertEquals(minute(300), engine.status().sharingUntil)
        at(300)
        assertFalse(engine.status().sharingActive)
    }

    @Test fun invalidDurationsDoNotStartSession() {
        for (duration in listOf(Duration.ZERO, Duration.ofSeconds(-1), Duration.ofMinutes(181))) {
            assertFalse(engine.startSharing(duration))
            assertFalse(engine.status().sharingActive)
        }
    }

    @Test fun maximumCanReachTwelveHours() {
        val date = CheckInEngine(plan(end = minute(900)), clock, Duration.ofHours(12))
        assertFalse(date.startSharing(Duration.ofMinutes(721)))
        assertTrue(date.startSharing())
        assertEquals(minute(720), date.status().sharingUntil)
    }

    @Test(expected = IllegalArgumentException::class)
    fun maximumCannotExceedTwelveHours() { CheckInEngine(plan(), clock, Duration.ofHours(12).plusNanos(1)) }

    @Test(expected = IllegalArgumentException::class)
    fun maximumMustBePositive() { CheckInEngine(plan(), clock, Duration.ZERO) }

    @Test fun clockRollbackRevokesSession() {
        at(10)
        engine.startSharing()
        at(9)
        assertFalse(engine.status().sharingActive)
    }

    @Test fun clockRollbackCannotRestoreExpiredSharing() {
        engine.startSharing(Duration.ofMinutes(1))
        at(2)
        assertFalse(engine.status().sharingActive)
        at(0)
        assertFalse(engine.status().sharingActive)
    }

    @Test fun publicFirstDateNeedsNoTip() {
        assertNull(plan(first = true).advice)
    }

    @Test fun privateAndUnknownFirstDatesHaveGentleTip() {
        for (place in listOf(Place.PRIVATE, Place.UNKNOWN)) {
            assertEquals(Advice.SUGGEST_PUBLIC_PLACE, plan(first = true, place = place).advice)
        }
    }

    @Test fun laterDatesHaveNoFirstDateTip() {
        for (place in Place.entries) assertNull(plan(place = place).advice)
    }

    @Test fun timesAreSortedDeduplicatedAndDetached() {
        val times = mutableListOf(minute(90), minute(30), minute(30))
        val plan = plan(times)
        times.clear()
        assertEquals(listOf(minute(30), minute(90)), plan.checkIns)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyInterval() { plan(end = start, times = emptyList()) }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEarlyCheckIn() { plan(listOf(minute(-1))) }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsLateCheckIn() { plan(listOf(minute(301))) }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeGrace() { plan(grace = Duration.ofSeconds(-1)) }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankContact() { plan(contact = " ") }

    @Test fun descriptionsAreRedacted() {
        val plan = plan(contact = "test-contact")
        val date = CheckInEngine(plan, clock)
        for (obj in listOf(plan, date, date.status())) {
            assertFalse(obj.toString().contains("test-contact"))
            assertFalse(obj.toString().contains("2026"))
        }
    }

    private val chicago = ZoneId.of("America/Chicago")

    @Test fun springGapKeepsElapsedGraceAndSharing() {
        val due = ZonedDateTime.of(2026, 3, 8, 1, 55, 0, 0, chicago).toInstant()
        val plan = SafetyPlan(due, due.plusSeconds(7200), Place.PUBLIC, listOf(due))
        val local = TestClock(Clock.fixed(due, chicago))
        val date = CheckInEngine(plan, local)
        date.startSharing(Duration.ofMinutes(20))
        val afterGap = ZonedDateTime.of(2026, 3, 8, 3, 10, 0, 0, chicago).toInstant()
        assertEquals(afterGap, date.status().nextWake)
        local.fixed = Clock.fixed(afterGap, chicago)
        assertEquals(State.OVERDUE, date.status().state)
        assertEquals(afterGap.plusSeconds(300), date.status().nextWake)
    }

    @Test fun repeatedFallHourKeepsDistinctCheckIns() {
        val localTime = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, chicago)
        val first = localTime.withEarlierOffsetAtOverlap().toInstant()
        val second = localTime.withLaterOffsetAtOverlap().toInstant()
        val local = TestClock(Clock.fixed(first, chicago))
        val date = CheckInEngine(SafetyPlan(first, second, Place.PUBLIC, listOf(first, second)), local)
        date.startSharing(Duration.ofMinutes(45))
        assertTrue(date.checkIn())
        assertEquals(second, date.status().nextCheckIn)
        local.fixed = Clock.fixed(second, chicago)
        assertEquals(State.CHECK_IN_DUE, date.status().state)
        assertFalse(date.status().sharingActive)
    }
}
