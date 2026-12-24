package app.parlance.feature.backup

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.backupparts.StoredPart
import app.parlance.core.designsystem.theme.ParlanceTheme
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Saving and restoring on the Fold8's three layouts. TEST DATA: invented people and a stand-in for the file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class BackupScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val phone = TestPhone()
    private val documents = FakeDocuments()
    @Volatile private var section = ""
    private val part = StoredPart<String>(
        "voice", read = { section }, empty = { it.isBlank() }, encode = { it }, decode = { it },
        save = { section = it; true },
    )
    private val model by lazy { BackupViewModel(phone.vault, documents, setOf(part)) }

    @After
    fun close() = phone.close()

    private fun show() = compose.setContent {
        ParlanceTheme {
            BackupContent(model, onBack = {}, onSave = { model.onSave(TEST_FILE) }, onPick = { model.onPicked(TEST_FILE) })
        }
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        // The work runs on a real background thread, and its answer waits for the main looper.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        while (model.work != null) {
            check(System.nanoTime() < deadline) { "Still ${model.work} after a minute." }
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        compose.waitForIdle()
    }

    private fun type(tag: String, text: String) {
        compose.onNodeWithTag(tag).performScrollTo().performTextInput(text)
    }

    private fun says(text: String) {
        compose.onNodeWithTag(BackupTags.NOTICE).performScrollTo().assertIsDisplayed().assertTextContains(text, substring = true)
    }

    private fun savesAndRestores() {
        section = "TEST DATA original"
        phone.add("Orla Testwell", "orla.t", "Likes tea")
        show()
        type(BackupTags.PASSWORD, PASSWORD)
        compose.onNodeWithTag(BackupTags.SAVE).assertIsNotEnabled()
        type(BackupTags.REPEAT, PASSWORD)
        compose.onNodeWithTag(BackupTags.SAVE).assertIsEnabled()
        tap(BackupTags.SAVE)
        says("Backup saved with 1 person.")
        assertEquals("The password isn't kept", "", model.password)
        assertFalse(documents.files.getValue(TEST_FILE).toString(Charsets.ISO_8859_1).contains("Orla"))

        section = "TEST DATA local"
        phone.removeEveryone()
        phone.add("Bo Sample")
        tap(BackupTags.PICK)
        type(BackupTags.RESTORE_PASSWORD, "wrong")
        tap(BackupTags.OPEN)
        says("not the password")
        assertNull(model.plan)
        compose.runOnIdle { model.onRestorePassword(PASSWORD) }
        tap(BackupTags.OPEN)
        assertEquals(RestorePlan(inBackup = 1, alreadyHere = 0), model.plan)
        assertEquals("Nothing changes before Add is tapped", 1, phone.everyone().size)
        compose.onNodeWithTag("backup_part_voice").performScrollTo().assertIsOff()
        tap("backup_part_people")
        compose.onNodeWithTag(BackupTags.RESTORE).assertIsNotEnabled()
        tap("backup_part_people")
        tap("backup_part_voice")
        compose.onNodeWithTag("backup_part_voice").assertIsOn()
        assertEquals("TEST DATA local", section)
        tap(BackupTags.RESTORE)
        assertEquals("TEST DATA original", section)
        says("Added 1 person.")
        assertEquals(listOf("Bo Sample", "Orla Testwell"), phone.everyone().map { it.first })
        assertFalse(model.filePicked)
    }

    @Test
    @Config(qualifiers = "w475dp-h751dp")
    fun coverScreen() = savesAndRestores()

    @Test
    @Config(qualifiers = "w751dp-h475dp")
    fun coverScreenSideways() = savesAndRestores()

    @Test
    @Config(qualifiers = "w739dp-h979dp")
    fun innerScreen() = savesAndRestores()

    @Test
    fun problemsAreSaidPlainly() {
        show()
        compose.runOnIdle {
            model.onPassword(PASSWORD)
            model.onRepeated(PASSWORD)
        }
        tap(BackupTags.SAVE)
        says("nobody in People")
        assertTrue(documents.files.isEmpty())

        phone.add("Orla Testwell")
        documents.storageFull = true
        tap(BackupTags.SAVE)
        says("wasn't saved")
        assertEquals("So he can try again", PASSWORD, model.password)

        tap(BackupTags.PICK)
        says("couldn't be read")
        documents.files[TEST_FILE] = "TEST DATA: a photo".toByteArray()
        tap(BackupTags.PICK)
        says("isn't a Parlance backup")
        assertFalse(model.filePicked)
    }

    private companion object {
        const val PASSWORD = "test password 1"
    }
}
