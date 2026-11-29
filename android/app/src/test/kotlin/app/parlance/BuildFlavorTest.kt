package app.parlance

import app.parlance.core.common.BuildEdition
import app.parlance.di.AppModule
import org.junit.Assert.assertEquals
import org.junit.Test

class BuildFlavorTest {

    @Test
    fun theBuiltFlavorIsAKnownEdition() {
        // Fails if a new flavor is added in Gradle without a matching edition.
        BuildEdition.fromFlavor(BuildConfig.FLAVOR)
    }

    @Test
    fun hiltProvidesTheEditionOfThisBuild() {
        assertEquals(BuildEdition.fromFlavor(BuildConfig.FLAVOR), AppModule.provideBuildEdition())
    }
}
