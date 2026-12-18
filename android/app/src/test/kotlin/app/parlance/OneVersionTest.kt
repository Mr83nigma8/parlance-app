package app.parlance

import app.parlance.core.common.BuildEdition
import app.parlance.di.AppModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Parlance is one app with every feature (issue #39): no Play-safe and Full versions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class OneVersionTest {

    @Test
    fun theAppHasEveryFeatureOfTheFullVersion() {
        val edition = AppModule.provideBuildEdition()
        assertEquals(BuildEdition.FULL, edition)
        assertTrue(edition.hasAccessibilityReader)
    }

    @Test
    fun theAppUsesTheParlancePackageAndTestBuildsAddDebug() {
        val expected = if (BuildConfig.BUILD_TYPE == "debug") "app.parlance.debug" else "app.parlance"
        assertEquals(expected, BuildConfig.APPLICATION_ID)
    }

    @Test
    fun theAppIsCalledParlance() {
        assertEquals("Parlance", RuntimeEnvironment.getApplication().getString(R.string.app_name))
    }
}
