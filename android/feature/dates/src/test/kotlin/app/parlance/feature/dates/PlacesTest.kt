package app.parlance.feature.dates

import android.app.Application
import android.content.Intent
import app.parlance.core.dates.dateCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class PlacesTest {
    @Test
    fun everyIdeaOutsideTheHomeCanBeFoundOnAMap() {
        for (idea in dateCatalog) {
            if (idea.privateSetting) assertNull(idea.title, idea.placeSearch()) else assertTrue(idea.title, !idea.placeSearch().isNullOrBlank())
        }
        assertEquals("roller skating rink", dateCatalog.first { it.title == "Roller skating" }.placeSearch())
    }

    @Test
    fun mapsGetsOnlyTheKindOfPlace() {
        val app: Application = RuntimeEnvironment.getApplication()
        assertTrue(app.findPlaces("coffee & tea"))
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://www.google.com/maps/search/?api=1&query=coffee%20%26%20tea%20near%20me", opened.dataString)
        assertNull(opened.extras)
    }
}
