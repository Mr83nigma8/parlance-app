package app.parlance.feature.safedate

import app.parlance.core.checkin.Place
import app.parlance.core.checkin.State
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. No real contacts or alarms. */
class SessionTest {
    private fun at(minute: Int) = Instant.EPOCH.plusSeconds(minute * 60L)
    private val session = Session(0, at(120).toEpochMilli(), 30, "UNKNOWN", true, "TEST DATA", "0000000")

    @Test
    fun overdueProposalAndReminderSurviveRestart() {
        assertEquals(at(30), session.status(at(0)).nextWake)
        assertEquals(State.CHECK_IN_DUE, session.status(at(30)).state)
        assertEquals(at(45), session.status(at(30)).nextWake)
        assertNotNull(session.status(at(45)).proposal)
        val snoozed = session.act(Action.SNOOZE, at(31))!!
        val reopened = Json.decodeFromString(Session.serializer(), Json.encodeToString(Session.serializer(), snoozed))
        assertNotEquals(session.token, reopened.token)
        assertEquals(at(41), reopened.status(at(35)).nextCheckIn)
        val checked = reopened.act(Action.OK, at(41))!!
        assertEquals(at(60), checked.status(at(45)).nextWake)
        assertNull(checked.act(Action.END, at(46)))
        assertEquals(State.OVERDUE, session.status(at(180)).state)
        assertNull(session.act(Action.OK, at(180)))
        assertFalse(session.toString().contains("TEST DATA"))
    }

    @Test
    fun extensionKeepsOriginalDeadlineAndAddsNewEnd() {
        val later = session.act(Action.EXTEND, at(85))!!
        assertEquals(at(30), later.status(at(85)).nextCheckIn)
        assertEquals(at(150), later.act(Action.OK, at(120))!!.status(at(120)).nextCheckIn)
        assertFalse(session.canSnooze(at(120)))
    }

    @Test
    fun draftRejectsBadNumbersAndDates() {
        val draft = Draft("1970-01-01 00:00", "1970-01-01 02:00", number = "000-0000")
        assertTrue(draft.suggestsPublic())
        assertFalse(draft.copy(place = Place.PUBLIC).suggestsPublic())
        assertEquals("0000000", draft.build(at(1), ZoneOffset.UTC).phone)
        assertTrue(runCatching { draft.copy(number = "123;000").build(at(0), ZoneOffset.UTC) }.isFailure)
        assertTrue(runCatching { draft.build(at(130), ZoneOffset.UTC) }.isFailure)
    }

    @Test
    fun wallTimeMustBeUniqueAndEndMustFollowStart() {
        val zone = java.time.ZoneId.of("America/Chicago")
        for ((start, end) in listOf(
            "2026-03-08 02:30" to "2026-03-08 04:00",
            "2026-11-01 01:30" to "2026-11-01 03:00",
            "2026-06-01 17:00" to "2026-06-01 16:00",
        )) {
            org.junit.Assert.assertTrue(runCatching { Draft(start, end).build(Instant.EPOCH, zone) }.isFailure)
        }
        val valid = Draft("2026-03-08 01:30", "2026-03-08 03:30").build(Instant.EPOCH, zone)
        org.junit.Assert.assertEquals(3_600_000L, valid.end - valid.start)
    }

    @Test
    fun defaultDraftIsAlwaysValidOnSpringForwardAndFallBackNights() {
        val zone = java.time.ZoneId.of("America/Chicago")
        val trickyMoments = listOf(
            // +2h lands in the 02:30 spring-forward gap if computed with LocalDateTime.
            java.time.ZonedDateTime.of(2026, 3, 8, 0, 30, 0, 0, zone),
            // +2h lands in the 01:30 fall-back overlap.
            java.time.ZonedDateTime.of(2026, 10, 31, 23, 30, 0, 0, zone),
            // Starting inside the 01:30 fall-back overlap itself.
            java.time.ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, zone),
        )
        for (now in trickyMoments) {
            val draft = Draft.default(now)
            val session = draft.build(now.toInstant(), zone)
            assertTrue("End must follow start for $now", session.end > session.start)
            assertTrue("End must be in the future for $now", session.end > now.toInstant().toEpochMilli())
        }
    }
}
