package app.parlance.feature.backup

import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.parlance.core.backupparts.BackupPart
import app.parlance.core.backupparts.StoredPart
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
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
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val observed = AtomicReference("")
        var savedValue = "TEST DATA intact payload"
        val slowPart = object : BackupPart {
            override val id: String = "voice"
            override val version: Int = 1
            override suspend fun export(): ByteArray? = savedValue.takeIf { it.isNotEmpty() }?.encodeToByteArray()
            override suspend fun restore(bytes: ByteArray, people: Map<String, String>, replace: Boolean): Boolean {
                started.countDown()
                // Simulate blocking disk/decode work on Dispatchers.IO while onCleared() runs on main.
                release.await(10, TimeUnit.SECONDS)
                val decoded = bytes.decodeToString(throwOnInvalidSequence = true)
                observed.set(decoded)
                savedValue = decoded
                finished.countDown()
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

        assertTrue("Slow part restore never started", started.await(10, TimeUnit.SECONDS))

        // Simulate leaving the screen (calls onCleared -> forgetFile -> opened?.clear()) while IO thread holds bytes.
        store.clear()
        release.countDown()

        assertTrue("Slow part restore never finished", finished.await(10, TimeUnit.SECONDS))
        assertEquals("TEST DATA intact payload", observed.get())
        assertFalse(observed.get().contains('\u0000'))
    }

    private companion object {
        const val PASSWORD = "test password 1"
    }
}
