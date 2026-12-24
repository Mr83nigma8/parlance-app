package app.parlance.core.designsystem.inputs

import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import app.parlance.core.designsystem.theme.ParlanceTheme
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** TEST DATA only. Covers inverted DateField bounds, 24-hour clock formatting, and DateTimeFields latest clamping across Fold8 sizes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DateTimeFieldsBugHuntTest {

    @get:Rule
    val compose = createComposeRule()

    @Test @Config(qualifiers = "w475dp-h751dp") fun invertedBoundsAnd24HourCover() = exercise()
    @Test @Config(qualifiers = "w751dp-h475dp") fun invertedBoundsAnd24HourSideways() = exercise()
    @Test @Config(qualifiers = "w739dp-h979dp") fun invertedBoundsAnd24HourInner() = exercise()

    private fun exercise() {
        val context = RuntimeEnvironment.getApplication()
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        val pastCap = LocalDate.of(2025, 6, 15)
        var pickedDateTime by mutableStateOf<LocalDateTime?>(null)
        var dateValue by mutableStateOf<LocalDate?>(LocalDate.of(2026, 5, 10))
        compose.setContent {
            ParlanceTheme {
                Column {
                    // Inverted earliest > latest must never throw IllegalArgumentException.
                    DateField(
                        value = dateValue,
                        onChoose = { dateValue = it },
                        modifier = Modifier.testTag("inverted_date"),
                        earliest = LocalDate.of(2026, 6, 1),
                        latest = LocalDate.of(2026, 5, 1),
                    )
                    TimeField(
                        value = LocalTime.of(19, 30),
                        onChoose = {},
                        modifier = Modifier.testTag("clock_24h"),
                    )
                    DateTimeFields(
                        value = pickedDateTime,
                        onChoose = { pickedDateTime = it },
                        tag = "capped",
                        latest = pastCap,
                    )
                }
            }
        }

        // 24-hour clock displays 19:30 (not 7:30 PM).
        compose.onNodeWithTag("clock_24h").assertIsDisplayed().assertTextContains("19:30", substring = true)

        // Opening DateField with inverted bounds must not crash; Cancel dismisses cleanly.
        compose.onNodeWithTag("inverted_date").performClick()
        compose.onNodeWithTag("picker_cancel").assertIsDisplayed().performClick()

        // Tapping Time first when DateTimeFields has value == null and latest in the past clamps date to latest.
        compose.onNodeWithTag("capped_time").performClick()
        compose.onNodeWithTag("picker_ok").performClick()
        compose.waitForIdle()
        assertEquals(pastCap, pickedDateTime?.toLocalDate())
    }

    @Test
    fun clampedToHandlesInvertedBoundsGracefully() {
        val day = LocalDate.of(2026, 5, 10)
        assertEquals(day, day.clampedTo(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 5, 1)))
        assertEquals(LocalDate.of(2026, 5, 1), day.clampedTo(null, LocalDate.of(2026, 5, 1)))
        assertEquals(LocalDate.of(2026, 6, 1), day.clampedTo(LocalDate.of(2026, 6, 1), null))
        assertFalse(LocalDate.of(2026, 5, 1) > LocalDate.of(2026, 6, 1))
        assertTrue(LocalDate.of(2026, 6, 1) > LocalDate.of(2026, 5, 1))
    }
}
