package app.parlance.feature.planfinder

import android.content.Intent
import android.provider.CalendarContract
import app.parlance.core.timeparse.PlanCategory
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Unit tests for [PlanFinderLogic] covering ambiguity, DST transitions, past times, UTC all-day, and pickers. TEST DATA. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PlanFinderLogicTest {

    private val ny = ZoneId.of("America/New_York")
    private val wednesday = ZonedDateTime.of(2026, 12, 23, 14, 0, 0, 0, ny)

    @Test
    fun findsPlanCategoryAndMatchedPhrase() {
        val found = PlanFinderLogic.analyze("Want to grab coffee Friday at 7pm?", wednesday)
        assertEquals(1, found.size)
        val item = found.single()
        assertEquals(PlanCategory.COFFEE, item.category)
        assertTrue(item.matchedPhrase.contains("Friday", ignoreCase = true))
        assertEquals(LocalDate.of(2026, 12, 25), item.mention.start.toLocalDate())
    }

    @Test
    fun detectsTwoDateAmbiguityForSlashDateAndNextWeekday() {
        val slashItems = PlanFinderLogic.analyze("Free for dinner on 3/4 at 7pm?", wednesday)
        assertEquals(1, slashItems.size)
        val slashChoices = slashItems.single().dateChoices
        assertEquals(2, slashChoices.size)
        assertEquals(LocalDate.of(2027, 3, 4), slashChoices[0].date)
        assertEquals(LocalDate.of(2027, 4, 3), slashChoices[1].date)

        val nextFriItems = PlanFinderLogic.analyze("Let's get drinks next Friday at 8pm", wednesday)
        assertEquals(1, nextFriItems.size)
        val friChoices = nextFriItems.single().dateChoices
        assertEquals(2, friChoices.size)
        assertEquals(LocalDate.of(2026, 12, 25), friChoices[0].date)
        assertEquals(LocalDate.of(2027, 1, 1), friChoices[1].date)
    }

    @Test
    fun handlesDstSpringForwardGapAndFallBackOverlapCleanly() {
        val beforeSpring = ZonedDateTime.of(2026, 3, 7, 12, 0, 0, 0, ny)
        val springDraft = CalendarEventDraft(
            title = "Late night diner (TEST DATA)",
            dateText = "2026-03-08",
            startTimeText = "02:30",
            endTimeText = "03:00",
        )
        val springResult = PlanFinderLogic.resolveDraft(springDraft, beforeSpring, ny) as DraftResolution.Valid
        assertEquals(DstNotice.SPRING_FORWARD_GAP, springResult.event.dstNotice)
        assertTrue(springResult.event.end.isAfter(springResult.event.start))

        val beforeFall = ZonedDateTime.of(2026, 10, 31, 12, 0, 0, 0, ny)
        val fallDraft = CalendarEventDraft(
            title = "Midnight walk (TEST DATA)",
            dateText = "2026-11-01",
            startTimeText = "01:30",
            endTimeText = "02:30",
        )
        val fallResult = PlanFinderLogic.resolveDraft(fallDraft, beforeFall, ny) as DraftResolution.Valid
        assertEquals(DstNotice.FALL_BACK_OVERLAP, fallResult.event.dstNotice)
        assertTrue(fallResult.event.end.isAfter(fallResult.event.start))
    }

    @Test
    fun detectsPastTimeAndMovesForwardCleanly() {
        val pastDraft = CalendarEventDraft(
            title = "Morning coffee (TEST DATA)",
            dateText = "2026-12-23",
            startTimeText = "09:00",
            endTimeText = "10:00",
        )
        val pastResolved = PlanFinderLogic.resolveDraft(pastDraft, wednesday, ny) as DraftResolution.Valid
        assertTrue(pastResolved.event.isInPast)

        val moved = PlanFinderLogic.moveToNextUpcomingDate(pastDraft, wednesday)
        val movedResolved = PlanFinderLogic.resolveDraft(moved, wednesday, ny) as DraftResolution.Valid
        assertFalse(movedResolved.event.isInPast)
        assertEquals(LocalDate.of(2026, 12, 24), movedResolved.event.start.toLocalDate())
    }

    @Test
    fun buildsCalendarInsertIntentWithExpectedExtrasAndNoLocationWhenBlank() {
        val draft = CalendarEventDraft(
            title = "Coffee with Maya (TEST DATA)",
            dateText = "2026-12-25",
            startTimeText = "19:00",
            endTimeText = "20:00",
            place = "Harbor Roasters",
        )
        val valid = PlanFinderLogic.resolveDraft(draft, wednesday, ny) as DraftResolution.Valid
        val intent = PlanFinderLogic.buildCalendarInsertIntent(valid.event)

        assertEquals(Intent.ACTION_INSERT, intent.action)
        assertEquals(CalendarContract.Events.CONTENT_URI, intent.data)
        assertEquals("Coffee with Maya (TEST DATA)", intent.getStringExtra(CalendarContract.Events.TITLE))
        assertEquals("Harbor Roasters", intent.getStringExtra(CalendarContract.Events.EVENT_LOCATION))
        assertEquals(valid.event.start.toInstant().toEpochMilli(), intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, -1L))
        assertEquals(valid.event.end.toInstant().toEpochMilli(), intent.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, -1L))
        assertFalse(intent.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true))
        assertNotNull(intent.getStringExtra(CalendarContract.Events.EVENT_TIMEZONE))

        val noPlaceValid = PlanFinderLogic.resolveDraft(draft.copy(place = "   "), wednesday, ny) as DraftResolution.Valid
        val noPlaceIntent = PlanFinderLogic.buildCalendarInsertIntent(noPlaceValid.event)
        assertNull(noPlaceIntent.getStringExtra(CalendarContract.Events.EVENT_LOCATION))
    }

    @Test
    fun allDayEventsLandOnUtcMidnightInChicagoLondonAndTokyo() {
        val zones = listOf(
            ZoneId.of("America/Chicago"),
            ZoneId.of("Europe/London"),
            ZoneId.of("Asia/Tokyo"),
        )
        val dates = listOf(
            LocalDate.of(2026, 12, 25), // winter (CST -6, GMT 0, JST +9)
            LocalDate.of(2026, 7, 4), // summer DST (CDT -5, BST +1, JST +9)
        )

        for (zone in zones) {
            for (targetDate in dates) {
                val now = ZonedDateTime.of(targetDate.minusDays(2), LocalTime.of(12, 0), zone)
                val draft = CalendarEventDraft(
                    title = "Day trip (TEST DATA)",
                    dateText = targetDate.toString(),
                    allDay = true,
                )
                val valid = PlanFinderLogic.resolveDraft(draft, now, zone) as DraftResolution.Valid
                val intent = PlanFinderLogic.buildCalendarInsertIntent(valid.event)

                val expectedBeginUtc = targetDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                val expectedEndUtc = targetDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                val actualBegin = intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, -1L)
                val actualEnd = intent.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, -1L)

                assertTrue("Expected ALL_DAY=true in $zone", intent.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false))
                assertEquals("Expected UTC timezone for all-day in $zone", "UTC", intent.getStringExtra(CalendarContract.Events.EVENT_TIMEZONE))
                assertEquals("All-day begin must be UTC midnight in $zone on $targetDate", expectedBeginUtc, actualBegin)
                assertEquals("All-day end must be next UTC midnight in $zone on $targetDate", expectedEndUtc, actualEnd)
                assertEquals(targetDate, Instant.ofEpochMilli(actualBegin).atZone(ZoneOffset.UTC).toLocalDate())
                assertEquals(targetDate.plusDays(1), Instant.ofEpochMilli(actualEnd).atZone(ZoneOffset.UTC).toLocalDate())
                assertEquals(targetDate, PlanFinderLogic.utcPickerMillisToLocalDate(PlanFinderLogic.allDayUtcStartMillis(targetDate)))
            }
        }
    }

    @Test
    fun localizedDateAndTimeFormattingRespectsLocaleAndClockMode() {
        val evening = LocalTime.of(19, 30)
        val formatted24 = formatLocalizedTime(evening, is24Hour = true, locale = Locale.US)
        val formatted12 = formatLocalizedTime(evening, is24Hour = false, locale = Locale.US)

        assertTrue("24-hour clock must show 19:30, got '$formatted24'", formatted24.contains("19") && formatted24.contains("30"))
        assertTrue("12-hour clock must show 7:30, got '$formatted12'", formatted12.contains("7") && formatted12.contains("30"))
        assertNotEquals(formatted24, formatted12)

        val date = LocalDate.of(2026, 12, 25)
        val usDate = formatLocalizedDate(date, Locale.US)
        val frDate = formatLocalizedDate(date, Locale.FRANCE)
        assertNotEquals(usDate, frDate)
    }
}
