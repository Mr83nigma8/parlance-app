package app.parlance.core.designsystem.inputs

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.parlance.core.designsystem.theme.ParlanceTheme
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA. No calendar, alarm, clock setting or contact is changed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DateTimeFieldsTest {
    @get:Rule val compose = createComposeRule()

    @Test @Config(qualifiers = "w475dp-h751dp") fun cover() = exercise()
    @Test @Config(qualifiers = "w751dp-h475dp") fun sideways() = exercise()
    @Test @Config(qualifiers = "w739dp-h979dp") fun inner() = exercise()

    private fun exercise() {
        val leapDay = LocalDate.of(2028, 2, 29)
        var day by mutableStateOf<LocalDate?>(leapDay)
        var clock by mutableStateOf(LocalTime.of(19, 5))
        var pane by mutableStateOf(0)
        var displayed = ""
        compose.setContent {
            ParlanceTheme {
                key(pane) {
                    Column {
                        DateField(day, { day = it }, Modifier.testTag("day"), onClear = { day = null })
                        TimeField(clock, { clock = it }, Modifier.testTag("clock"))
                    }
                    val time = timeLabel(clock)
                    SideEffect { displayed = time }
                }
            }
        }
        fun click(tag: String) { compose.onNodeWithTag(tag).assertIsDisplayed().performClick() }
        click("day")
        click("picker_ok")
        assertEquals(leapDay, day)
        click("clock")
        click("picker_ok")
        compose.waitForIdle()
        assertEquals(LocalTime.of(19, 5), clock)
        compose.onNodeWithTag("clock").assertTextContains(displayed, substring = true)
        click("clock")
        // The enclosing pane is disposed and recreated, as when AdaptivePanes changes layout.
        compose.runOnIdle { pane++ }
        compose.onNodeWithTag("picker_ok").assertDoesNotExist()
        assertEquals(LocalTime.of(19, 5), clock)
        click("day")
        click("picker_clear")
        compose.runOnIdle { assertNull(day) }
    }

    @Test fun calendarNumbersUseUtcEvenAtDaylightSavingBoundaries() {
        for (iso in listOf("2026-03-08", "2026-11-01", "2028-02-29")) {
            val day = LocalDate.parse(iso)
            assertEquals(day.toEpochDay() * 86_400_000L, day.calendarMillis())
            assertEquals(day, calendarDay(day.calendarMillis()))
        }
    }
}
