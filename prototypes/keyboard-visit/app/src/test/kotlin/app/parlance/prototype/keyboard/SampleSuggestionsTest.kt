package app.parlance.prototype.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleSuggestionsTest {

    @Test
    fun thereAreThreeSamples() {
        assertEquals(3, SampleSuggestions.all.size)
    }

    @Test
    fun eachSampleIsShortAndNotBlank() {
        SampleSuggestions.all.forEach { sample ->
            assertTrue(sample.isNotBlank() && sample.length <= 60)
        }
    }

    @Test
    fun choosingASlotReturnsThatSample() {
        assertEquals(SampleSuggestions.all[1], SampleSuggestions.textFor(1))
    }

    @Test
    fun choosingAMissingSlotReturnsNothing() {
        assertNull(SampleSuggestions.textFor(3))
        assertNull(SampleSuggestions.textFor(-1))
    }
}
