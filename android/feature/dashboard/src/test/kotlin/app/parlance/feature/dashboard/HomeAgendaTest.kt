package app.parlance.feature.dashboard

import app.parlance.core.occasions.OccasionKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The home screen's short list. Everyone and everything in it is invented; it's noon on December 23, 2026. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class HomeAgendaTest {
    private val world = DashboardTestWorld()
    private val agenda = HomeAgenda(world.center, RuntimeEnvironment.getApplication())

    @After
    fun close() = world.close()

    private fun items() = runBlocking { agenda.items() }

    private fun plan(title: String, at: String, personId: String? = null) =
        testReminder(title, "2026-12-23T08:00", personId).copy(done = true, plan = StoredPlan(title, world.instant(at).toEpochMilli()))

    @Test
    fun theNextDayTheNextWeeksBirthdaysAndChosenHolidaysShowInOrder() {
        val robin = world.person("TEST Robin Vale", birthday = "December 29", event = "TEST Dinner at the harbor on December 24")
        world.person("TEST Far Birthday", birthday = "January 20", event = "TEST Trip on January 9")
        world.save {
            it.copy(
                reminders = listOf(testReminder("soon", "2026-12-23T18:00"), testReminder("later", "2026-12-26T18:00")),
                holidays = setOf(OccasionKind.CHRISTMAS_DAY.name, OccasionKind.VALENTINES_DAY.name),
            )
        }

        val shown = items()

        // Three at most: the birthday on the 29th has to wait.
        assertEquals(listOf("TEST bring the kite", "TEST Dinner at the harbor on December 24", "Christmas Day"), shown.map { it.title })
        assertEquals(listOf(AgendaStep.OPEN, AgendaStep.GET_READY, AgendaStep.OPEN), shown.map { it.step })
        assertTrue(shown[0].whenText, shown[0].whenText.startsWith("Today, "))
        assertEquals("TEST Robin Vale · Tomorrow", shown[1].whenText)
        assertEquals(robin.value, shown[1].personId)

        world.save { it.copy(reminders = emptyList(), holidays = emptySet()) }
        assertEquals(listOf("TEST Dinner at the harbor on December 24", "TEST Robin Vale's birthday"), items().map { it.title })
    }

    @Test
    fun aPlanIsAskedAboutAfterwardOnceAndForTwoDays() {
        val robin = world.person("TEST Robin Vale")
        world.save { it.copy(reminders = listOf(plan("TEST Tacos", "2026-12-23T19:00", robin.value))) }
        assertEquals(AgendaStep.GET_READY, items().single().step)

        world.now = java.time.LocalDateTime.parse("2026-12-24T10:00")
        val after = items().single()
        assertEquals("How did it go?", after.title)
        assertEquals("TEST Tacos · TEST Robin Vale", after.whenText)
        assertEquals("“TEST Tacos”, now that it's happened", after.topic)
        assertEquals(robin.value, after.personId)
        assertFalse("It's personal", "Tacos" in after.toString())

        runBlocking { agenda.close(after.key) }
        assertTrue(items().isEmpty())

        world.save { it.copy(closedFollowUps = emptyList()) }
        assertEquals(1, items().size)
        world.now = java.time.LocalDateTime.parse("2026-12-26T10:00")
        assertTrue("Two days later it's too late to ask", items().isEmpty())
    }

    @Test
    fun aBirthdayTodayOffersToWriteToThem() {
        world.person("TEST Robin Vale", birthday = "December 23")

        val today = items().single()

        assertEquals(AgendaStep.WISH, today.step)
        assertEquals("their birthday, which is today", today.topic)
    }

    @Test
    fun lookingShowsNoNotificationAndSetsNoAlarmAndHeCanTurnTheListOff() {
        world.save { it.copy(notificationsOn = true, reminders = listOf(testReminder("due", "2026-12-23T11:00"), testReminder("soon", "2026-12-23T18:00"))) }

        assertEquals(1, items().size)
        assertTrue(world.notifier.shown.isEmpty())
        assertNull(world.alarm.at)

        runBlocking { world.center.update { state, _ -> state.copy(showOnHome = false) } }
        assertTrue(items().isEmpty())
    }
}
