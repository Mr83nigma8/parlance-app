package app.parlance.feature.keepintouch

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.parlance.core.designsystem.theme.ParlanceTheme
import androidx.sqlite.driver.AndroidSQLiteDriver
import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import app.parlance.core.security.AesGcmKeyWrapper
import app.parlance.core.vault.UnencryptedVaultForTests
import app.parlance.core.vault.unencryptedVaultForTests
import java.nio.file.Files
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA only. No personal content or live services. */
@OptIn(UnencryptedVaultForTests::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class KeepInTouchScreenTest {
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
        val dir = Files.createTempDirectory("touch-test").toFile()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = unencryptedVaultForTests(
            compose.activity.applicationContext,
            compose.activity.getDatabasePath("test-" + java.util.UUID.randomUUID() + ".db"),
            AndroidSQLiteDriver(),
        )
        try {
            val store = KeepInTouchStore({ dir }, AesGcmKeyWrapper("test", { key }, { key }))
            val model = KeepInTouchViewModel(vault, store)
            val second = runBlocking {
                val a = vault.createConnection("Nia Testwell").id
                val b = vault.createConnection("Nia Testwell").id
                val channel = Channel.forApp("test.example")
                vault.confirmLink(vault.proposeLink(a, channel, "test_one"))
                vault.confirmLink(vault.proposeLink(b, channel, "test_two"))
                b
            }
            fun settle() {
                val end = System.nanoTime() + 15_000_000_000L
                while (model.busy) {
                    check(System.nanoTime() < end)
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    Thread.sleep(5)
                }
                compose.waitForIdle()
            }
            model.refresh()
            settle()
            var opened: ConnectionId? = null
            compose.setContent { ParlanceTheme { KeepInTouchContent(model, {}, { opened = it }) } }
            compose.onNodeWithTag(if (wide) "detail" else "single").assertIsDisplayed()
            compose.onNodeWithText("test_one", substring = true).assertExists()
            compose.onNodeWithText("test_two", substring = true).performScrollTo().performClick()
            compose.onNodeWithTag("earlier_date").performScrollTo().performClick()
            compose.onNodeWithTag("picker_cancel").performClick()
            assertTrue(model.whenWritten.isEmpty())
            compose.onNodeWithTag("earlier_time").performScrollTo().performClick()
            compose.onNodeWithTag("picker_ok").performClick()
            compose.waitForIdle()
            assertTrue(model.whenWritten.isNotEmpty())
            compose.onNodeWithText("They just wrote").performScrollTo().performClick()
            settle()
            assertEquals(setOf(second.value), model.data!!.tracker.turns.keys)
            compose.onNodeWithText("An option for today").assertExists()
            compose.onAllNodesWithText("test_two", substring = true)[0].performScrollTo().performClick()
            settle()
            assertEquals(second, opened)
            runBlocking { vault.deleteConnection(second) }
            model.refresh()
            settle()
            compose.onNodeWithText("test_two", substring = true).assertDoesNotExist()
            assertTrue(runBlocking { store.load().turns.isEmpty() })
        } finally {
            vault.close()
            dir.deleteRecursively()
        }
    }
}
