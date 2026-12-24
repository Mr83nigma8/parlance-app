package app.parlance.feature.dashboard

import java.time.LocalDate
import java.time.MonthDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Dates typed as text. Everything here is invented. */
class WrittenDatesTest {

    @Test
    fun clearBirthdaysAreRead() {
        val march3 = MonthDay.of(3, 3)
        val ways = listOf(
            "March 3", "march 3rd", "Mar. 3", "3 March", "3rd of March", "March 3, 1998", "3 March 1998", "1998-03-03", "3/3", "03/03/1998",
            "It's March 3!",
        )
        for (text in ways) assertEquals(text, march3, WrittenDates.birthday(text))
        assertEquals(MonthDay.of(3, 25), WrittenDates.birthday("3/25/1998"))
        assertEquals(MonthDay.of(3, 25), WrittenDates.birthday("25.3.1998"))
        assertEquals(MonthDay.of(2, 29), WrittenDates.birthday("Feb 29"))
        assertEquals(MonthDay.of(9, 9), WrittenDates.birthday("Sept 9"))
    }

    @Test
    fun unclearBirthdaysAreNeverGuessed() {
        for (text in listOf("3/4", "03/04/1998", "in March", "March 1998", "Feb 30", "March 3 or March 5", "Pisces", "", "31", "marching 3")) {
            assertNull(text, WrittenDates.birthday(text))
        }
    }

    @Test
    fun anEventNeedsOneWrittenDate() {
        assertEquals(WrittenDate(MonthDay.of(6, 5), 2027), WrittenDates.event("Kite festival June 5, 2027 at 7"))
        assertEquals(WrittenDate(MonthDay.of(6, 5), null), WrittenDates.event("Kite festival on 5 June"))
        assertNull(WrittenDates.event("Kite festival 6/5"))
        assertNull(WrittenDates.event("Ferry trip June 5 to June 9"))
        assertNull(WrittenDates.event("Kite festival someday"))
    }

    @Test
    fun withoutAYearItsTheNextSuchDay() {
        val from = LocalDate.of(2026, 12, 23)
        assertEquals(LocalDate.of(2027, 6, 5), WrittenDate(MonthDay.of(6, 5), null).onOrAfter(from))
        assertEquals(from, WrittenDate(MonthDay.of(12, 23), null).onOrAfter(from))
        assertEquals(LocalDate.of(2027, 2, 28), WrittenDate(MonthDay.of(2, 29), null).onOrAfter(from))
        assertEquals(LocalDate.of(2020, 6, 5), WrittenDate(MonthDay.of(6, 5), 2020).onOrAfter(from))
        assertFalse(WrittenDate(MonthDay.of(6, 5), 2020).toString().contains("6"))
    }
}
