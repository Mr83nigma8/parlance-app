package app.parlance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildEditionTest {

    @Test
    fun playSafeFlavorMapsToPlaySafeEdition() {
        assertEquals(BuildEdition.PLAY_SAFE, BuildEdition.fromFlavor("playSafe"))
    }

    @Test
    fun fullFlavorMapsToFullEdition() {
        assertEquals(BuildEdition.FULL, BuildEdition.fromFlavor("full"))
    }

    @Test
    fun onlyTheFullEditionHasTheAccessibilityReader() {
        assertFalse(BuildEdition.PLAY_SAFE.hasAccessibilityReader)
        assertTrue(BuildEdition.FULL.hasAccessibilityReader)
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownFlavorIsRejected() {
        BuildEdition.fromFlavor("beta")
    }

    @Test
    fun theBuiltFlavorIsAKnownEdition() {
        // Fails if a new flavor is added in Gradle without a matching edition.
        BuildEdition.fromFlavor(BuildConfig.FLAVOR)
    }
}
