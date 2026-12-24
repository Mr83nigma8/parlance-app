package app.parlance.feature.backup

import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.parlance.core.backupparts.BackupPart
import app.parlance.core.backupparts.StoredPart
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** TEST DATA only. Regression tests for Backup password lifetime, Replace race, and mid-restore close. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class BackupBugHuntTest {
    private val phone = TestPhone()
    private val documents = FakeDocuments()

    @After
    fun close() = phone.close()

    private fun settle(model: BackupViewModel) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        while (model.work != null) {
            check(System.nanoTime() < deadline) { "Still ${model.work} after a minute." }
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun openingBackupClearsRestorePasswordAndReplaceSkipsSectionChangedAfterPreview() {
        var section = "TEST DATA backed up style"
        val part = StoredPart<String>(
            id = "voice",
            read = { section },
            empty = { it.isBlank() },
            encode = { it },
            decode = { it },
            save = { section = it; true },
        )
        phone.add("Orla Testwell", "orla.t", "Likes tea")
        val model = BackupViewModel(phone.vault, documents, setOf(part))
        model.onPassword(PASSWORD)
        model.onRepeated(PASSWORD)
        model.onSave(TEST_FILE)
        settle(model)
        assertTrue(model.notice is BackupNotice.Saved)

        // Simulate local data on phone before opening backup.
        section = "TEST DATA local before preview"
        model.onPicked(TEST_FILE)
        settle(model)
        model.onRestorePassword(PASSWORD)
        model.onOpen()
        settle(model)

        assertNotNull(model.plan)
        assertTrue(model.filePicked)
        assertEquals("Restore password must be cleared immediately after opening succeeds", "", model.restorePassword)

        // Select Replace for the occupied section, then mutate the section before Restore is tapped.
        model.choosePeople(false)
        model.choosePart("voice", true)
        section = "TEST DATA newer edit after preview"

        model.onRestore()
        settle(model)

        assertEquals(
            "Replace must not silently overwrite a section that changed after preview",
            "TEST DATA newer edit after preview",
            section,
        )
        val notice = model.notice as BackupNotice.Restored
        assertEquals(0, notice.written)
        assertEquals(1, notice.skipped)
        assertEquals(0, notice.errors)
    }

    @Test
    fun closingScreenMidRestoreDoesNotZeroPartBytesWhileRestoreIsReading() {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var observed = ""
        var savedValue = "TEST DATA intact payload"
        val slowPart = object : BackupPart {
            override val id: String = "voice"
            override val version: Int = 1
            override suspend fun export(): ByteArray? = savedValue.takeIf { it.isNotEmpty() }?.encodeToByteArray()
            override suspend fun restore(bytes: ByteArray, people: Map<String, String>, replace: Boolean): Boolean {
                started.complete(Unit)
                release.await()
                observed = bytes.decodeToString(throwOnInvalidSequence = true)
                savedValue = observed
                return true
            }
        }
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                BackupViewModel(phone.vault, documents, setOf(slowPart)) as T
        }
        val model = ViewModelProvider(store, factory)[BackupViewModel::class.java]
        model.onPassword(PASSWORD)
        model.onRepeated(PASSWORD)
        model.onSave(TEST_FILE)
        settle(model)

        savedValue = ""
        model.onPicked(TEST_FILE)
        settle(model)
        model.onRestorePassword(PASSWORD)
        model.onOpen()
        settle(model)
        model.choosePeople(false)
        model.choosePart("voice", true)
        model.onRestore()

        val waitStart = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!started.isCompleted) {
            check(System.nanoTime() < waitStart) { "Slow part restore never started" }
            Thread.sleep(5)
            shadowOf(Looper.getMainLooper()).idle()
        }

        // Simulate leaving the screen (calls onCleared -> forgetFile -> opened?.clear()) while restore is paused.
        store.clear()
        release.complete(Unit)

        val waitDone = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (observed.isEmpty()) {
            check(System.nanoTime() < waitDone) { "Slow part restore never finished" }
            Thread.sleep(5)
        }
        assertEquals("TEST DATA intact payload", observed)
        assertFalse(observed.contains('\u0000'))
    }

    private companion object {
        const val PASSWORD = "test password 1"
    }
}
