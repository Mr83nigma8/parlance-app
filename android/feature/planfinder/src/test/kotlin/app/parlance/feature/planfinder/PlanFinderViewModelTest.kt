package app.parlance.feature.planfinder

import app.parlance.feature.planfinder.di.PlanFinderClock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [PlanFinderViewModel]. TEST DATA throughout. */
class PlanFinderViewModelTest {

    private val ny = ZoneId.of("America/New_York")
    private val clock = object : PlanFinderClock {
        override fun now(): ZonedDateTime = ZonedDateTime.of(2026, 12, 23, 14, 0, 0, 0, ny)
    }

    @Test
    fun editChooseAmbiguousDateAndClearDropsAllText() {
        val vm = PlanFinderViewModel(clock)
        vm.onMessageTextChange("Dinner on 3/4 at 7:30pm near Harbor Market (TEST DATA)?")

        assertEquals(1, vm.items.size)
        assertEquals(2, vm.selectedItem!!.dateChoices.size)

        vm.chooseAmbiguousDate(LocalDate.of(2027, 4, 3))
        assertEquals("2027-04-03", vm.draft.dateText)

        vm.onTitleChange("Harbor Dinner (TEST DATA)")
        vm.onPlaceChange("Pier 4 Bistro")
        assertTrue(vm.resolution is DraftResolution.Valid)

        // toString never leaks pasted message, title, or place
        val outputs = listOf(vm.toString(), vm.draft.toString(), vm.resolution.toString())
        for (out in outputs) {
            assertFalse(out.contains("Harbor"))
            assertFalse(out.contains("Pier 4"))
        }

        vm.clear()
        assertEquals("", vm.messageText)
        assertTrue(vm.items.isEmpty())
        assertNull(vm.selectedIndex)
        assertEquals("", vm.draft.title)
    }
}
