package app.parlance

import app.parlance.navigation.SeenNews
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What's new shows once after an update, and never after a first install. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SeenNewsTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun installed(first: Long, last: Long) {
        shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).run {
            firstInstallTime = first
            lastUpdateTime = last
        }
    }

    @Test
    fun itWaitsOnlyAfterAnUpdateAndOnlyUntilHeHasSeenIt() {
        installed(first = 1_000, last = 1_000)
        assertFalse("Just installed", SeenNews(app).isWaiting())

        installed(first = 1_000, last = 2_000)
        assertTrue("Updated", SeenNews(app).isWaiting())
        SeenNews(app).onSeen()
        assertFalse("Opened or put away", SeenNews(app).isWaiting())
    }
}
