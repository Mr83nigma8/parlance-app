package app.parlance.feature.safedate

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.parlance.core.designsystem.theme.ParlanceTheme
import java.time.Instant
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. No personal content or live services. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SafeDateScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun cover() = exercise(false)

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun sideways() = exercise(true)

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun unfolded() = exercise(true)

    private fun exercise(wide: Boolean) {
        val session = Session(0, 7200000, 30, "PUBLIC", false, "TEST DATA", "0000000")
        val now = Instant.ofEpochSecond(46 * 60L)
        var contacted = false
        var pressed: Action? = null
        compose.setContent {
            ParlanceTheme {
                SafeDateContent(
                    Draft(), {}, TimerSnapshot(session, now, true), null, true,
                    {}, {}, { pressed = it }, { contacted = true },
                )
            }
        }
        compose.onNodeWithTag(if (wide) "detail" else "single").assertIsDisplayed()
        compose.onNodeWithText("Check-in overdue").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("I’m OK").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(Action.OK, pressed)
        assertFalse(contacted)
        compose.onNodeWithText("Open draft for TEST DATA").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(contacted)
        val message = draftIntent(session.phone, "TEST DATA")
        assertEquals(android.content.Intent.ACTION_SENDTO, message.action)
        assertEquals("smsto", message.data?.scheme)
    }

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun cancellingAndConfirmingLeaveTheOtherEndpointAlone() {
        val initial = Draft("2026-12-24 17:15", "2026-12-24 19:00")
        var draft = initial
        compose.setContent {
            ParlanceTheme {
                SafeDateContent(
                    initial, { draft = it }, TimerSnapshot(null, Instant.EPOCH, true), null, true,
                    {}, {}, {}, {},
                )
            }
        }
        compose.onNodeWithTag("safe_start_date").performScrollTo().performClick()
        compose.onNodeWithTag("picker_cancel").performClick()
        compose.onNodeWithTag("safe_end_time").performScrollTo().performClick()
        compose.onNodeWithTag("picker_ok").performClick()
        compose.runOnIdle { assertEquals(initial, draft) }
    }

    @Test
    fun staleActionDoesNotAnswerReplacementAndPublicNoticeIsGeneric() = kotlinx.coroutines.runBlocking {
        val context = compose.activity.applicationContext
        val dir = java.nio.file.Files.createTempDirectory("test-data").toFile()
        val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val store = SafeDateStore({ dir }, app.parlance.core.security.AesGcmKeyWrapper("test", { key }, { key }))
        val timer = TimerService(context, store)
        try {
            val now = Instant.now()
            val begin = now.minusSeconds(1900).toEpochMilli()
            val plan = Session(begin, begin + 7200000, 30, "PUBLIC", true, "TEST DATA", "0000000")
            timer.sync(start = plan)
            val state = timer.sync(action = Action.OK, token = "expired")
            assertEquals(plan, state.session)
            val notice = timer.notification(plan, now)
            assertEquals("Parlance check-in", checkNotNull(notice.publicVersion).extras.getCharSequence(android.app.Notification.EXTRA_TITLE))
            assertTrue(checkNotNull(notice.publicVersion).actions.isNullOrEmpty())
            assertEquals(2, checkNotNull(notice.actions).size)
            assertTrue(checkNotNull(notice.actions).all { checkNotNull(it.actionIntent).isImmutable })
            timer.sync(action = Action.END, token = plan.token)
            assertNull(store.load().active)
        } finally {
            dir.deleteRecursively()
        }
    }
}
