package app.parlance.feature.backup

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vaultexport.BackupException
import app.parlance.core.backupparts.BackupPart
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class PartChoice(val id: String, val existing: Boolean, val available: Boolean, val selected: Boolean)

internal enum class BackupWork { SAVING, OPENING, RESTORING }

/** What the screen says after something was done. */
internal sealed interface BackupNotice {
    data class Saved(val people: Int) : BackupNotice
    data object NobodyYet : BackupNotice
    data object SaveFailed : BackupNotice
    data object PeopleUnreadable : BackupNotice
    data object TooBig : BackupNotice
    data object NotABackup : BackupNotice
    data object FileUnreadable : BackupNotice
    data object WrongPassword : BackupNotice
    data class Restored(val result: RestoreResult, val written: Int, val skipped: Int, val errors: Int) : BackupNotice
}

/**
 * Saves the people in X Vault to a file, and brings them back. Passwords and an opened backup are in
 * memory only, are never put in saved state or logged, and are gone when the screen closes.
 */
@HiltViewModel
internal class BackupViewModel @Inject constructor(
    vault: ConnectionVault,
    private val documents: BackupDocuments,
    parts: Set<@JvmSuppressWildcards BackupPart> = emptySet(),
) : ViewModel() {
    private val people = PeopleBackup(vault)
    private val codec = BackupArchiveCodec(parts)
    var choices by mutableStateOf<List<PartChoice>>(emptyList())
        private set
    var includePeople by mutableStateOf(true)
        private set

    val canRestore: Boolean get() = work == null && plan != null &&
        ((includePeople && (plan?.toAdd ?: 0) > 0) || choices.any { it.selected })

    fun choosePeople(enabled: Boolean) {
        if (work == null) includePeople = enabled
    }

    fun choosePart(id: String, enabled: Boolean) {
        if (work == null) choices = choices.map {
            if (it.id == id && it.available) it.copy(selected = enabled) else it
        }
    }

    var password by mutableStateOf("")
        private set
    var repeated by mutableStateOf("")
        private set
    var restorePassword by mutableStateOf("")
        private set

    /** A backup file was picked and is waiting for its password. */
    var filePicked by mutableStateOf(false)
        private set

    /** What restoring the opened backup would do. */
    var plan by mutableStateOf<RestorePlan?>(null)
        private set
    var work by mutableStateOf<BackupWork?>(null)
        private set
    var restored by mutableStateOf(0 to 0)
        private set
    var notice by mutableStateOf<BackupNotice?>(null)
        private set

    private var file: ByteArray? = null
    private var opened: BackupArchive? = null
    private var pendingPlan: RestorePlan? = null
    private var previewDigests: Map<String, ByteArray?> = emptyMap()

    val passwordsMatch: Boolean get() = password == repeated
    val canSave: Boolean get() = work == null && password.length >= BackupFile.MIN_PASSWORD_LENGTH && passwordsMatch
    val canOpen: Boolean get() = work == null && filePicked && restorePassword.isNotEmpty()

    fun onPassword(text: String) {
        password = text
    }

    fun onRepeated(text: String) {
        repeated = text
    }

    fun onRestorePassword(text: String) {
        restorePassword = text
    }

    /** Writes everyone to [document], then reads it back, so a backup that says it's saved is whole. */
    fun onSave(document: Uri) {
        if (!canSave) return
        val secret = password
        run(BackupWork.SAVING, BackupNotice.SaveFailed) {
            val records = attempt { people.read() }
            if (records == null) {
                BackupNotice.PeopleUnreadable
            } else {
                val sealed = codec.save(records, secret) ?: return@run BackupNotice.NobodyYet
                documents.write(document, sealed)
                val whole = documents.read(document, BackupFile.MAX_FILE_BYTES).contentEquals(sealed)
                if (whole) BackupNotice.Saved(records.people.size) else BackupNotice.SaveFailed
            }
        }
    }

    fun onPicked(document: Uri) {
        if (work != null) return
        forgetFile()
        run(BackupWork.OPENING, BackupNotice.FileUnreadable) {
            val bytes = documents.read(document, BackupFile.MAX_FILE_BYTES)
            if (BackupFile.looksRight(bytes)) {
                file = bytes
                null
            } else {
                BackupNotice.NotABackup
            }
        }
    }

    fun onOpen() {
        val bytes = file ?: return
        if (!canOpen) return
        val secret = restorePassword
        run(BackupWork.OPENING, BackupNotice.NotABackup) {
            try {
                val archive = codec.open(bytes, secret)
                try {
                    val found = attempt { people.plan(archive.records) } ?: return@run BackupNotice.PeopleUnreadable
                    val digests = HashMap<String, ByteArray?>()
                    choices = archive.parts.map { section ->
                        val state = attempt { digestOf(section.part) }
                        if (state != null) digests[section.part.id] = state.digest
                        val occupied = state?.digest != null
                        PartChoice(section.part.id, occupied, state != null, selected = state != null && !occupied)
                    }
                    previewDigests = digests
                    opened = archive
                    pendingPlan = found
                    // Archive is decrypted in memory; drop the ciphertext buffer now.
                    file?.fill(0)
                    file = null
                    null
                } finally {
                    if (opened !== archive) archive.clear()
                }
            } catch (wrong: WrongPasswordException) {
                BackupNotice.WrongPassword
            }
        }
    }

    fun onRestore() {
        val archive = opened ?: return
        if (!canRestore) return
        val selected = choices.filter { it.selected }.associateBy { it.id }
        val expectedDigests = previewDigests
        val addPeople = includePeople
        restored = 0 to 0
        run(BackupWork.RESTORING, BackupNotice.PeopleUnreadable) {
            val ids = mutableMapOf<String, String>()
            val result = if (addPeople) {
                people.restore(archive.records, onAdded = { old, fresh -> ids[old] = fresh }) { done, all ->
                    restored = done to all
                }
            } else RestoreResult(0, 0, 0, 0)
            val freshIds = ids.toMap()
            var written = 0
            var errors = 0
            for (section in archive.parts) {
                val choice = selected[section.part.id] ?: continue
                if (choice.existing) {
                    val current = attempt { digestOf(section.part) }
                    if (current == null) {
                        errors++
                        continue
                    }
                    val previewed = expectedDigests[section.part.id]
                    if (previewed == null || current.digest == null || !current.digest.contentEquals(previewed)) {
                        // Section changed on this phone after preview: never silently overwrite newer data.
                        continue
                    }
                }
                val copy = archive.copyBytes(section) ?: continue
                val outcome = try {
                    attempt { section.part.restore(copy, freshIds, replace = choice.existing) }
                } finally {
                    copy.fill(0)
                }
                when (outcome) {
                    true -> written++
                    false -> Unit
                    null -> errors++
                }
            }
            BackupNotice.Restored(result, written, archive.parts.size - written - errors, errors)
        }
    }

    /** Puts away a picked file, opened or not. Nothing in it was changed. */
    fun onPutAway() {
        if (work == null) forgetFile()
    }

    private fun forgetFile() {
        file?.fill(0)
        file = null
        opened?.clear()
        opened = null
        previewDigests = emptyMap()
        includePeople = true
        choices = emptyList()
        pendingPlan = null
        plan = null
        filePicked = false
        restorePassword = ""
    }

    private fun run(kind: BackupWork, onFailure: BackupNotice, task: suspend () -> BackupNotice?) {
        work = kind
        notice = null
        viewModelScope.launch {
            // Errors never reach a log from here: a parser's message could quote a person's details.
            val said = try {
                withContext(Dispatchers.IO) { task() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (tooBig: BackupTooLarge) {
                BackupNotice.TooBig
            } catch (tooBig: BackupException) {
                if (kind == BackupWork.SAVING) BackupNotice.TooBig else BackupNotice.NotABackup
            } catch (failed: Exception) {
                onFailure
            } catch (missing: LinkageError) {
                // SQLCipher's native library couldn't load.
                BackupNotice.PeopleUnreadable
            }
            filePicked = file != null || pendingPlan != null
            plan = pendingPlan
            if (kind == BackupWork.OPENING && pendingPlan != null && said == null) {
                restorePassword = ""
            }
            if (said is BackupNotice.Saved) {
                password = ""
                repeated = ""
            }
            if (said is BackupNotice.Restored) forgetFile()
            notice = said
            work = null
        }
    }

    private class SectionDigest(val digest: ByteArray?)

    private suspend fun digestOf(part: BackupPart): SectionDigest {
        val current = part.export() ?: return SectionDigest(null)
        return try {
            SectionDigest(java.security.MessageDigest.getInstance("SHA-256").digest(current))
        } finally {
            current.fill(0)
        }
    }

    private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (locked: Exception) {
        null
    } catch (missing: LinkageError) {
        null
    }

    override fun onCleared() {
        password = ""
        repeated = ""
        forgetFile()
    }
}
