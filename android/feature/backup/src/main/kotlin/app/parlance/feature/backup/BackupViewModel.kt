package app.parlance.feature.backup

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vaultexport.BackupException
import app.parlance.core.vaultexport.VaultExportCodec
import app.parlance.core.vaultexport.VaultRecords
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    data class Restored(val result: RestoreResult) : BackupNotice
}

/**
 * Saves the people in X Vault to a file, and brings them back. Passwords and an opened backup are in
 * memory only, are never put in saved state or logged, and are gone when the screen closes.
 */
@HiltViewModel
internal class BackupViewModel @Inject constructor(
    vault: ConnectionVault,
    private val documents: BackupDocuments,
) : ViewModel() {
    private val people = PeopleBackup(vault)
    private val codec = VaultExportCodec()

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
    private var opened: VaultRecords? = null
    private var pendingPlan: RestorePlan? = null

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
            } else if (records.people.isEmpty()) {
                BackupNotice.NobodyYet
            } else {
                val sealed = BackupFile.seal(codec.encode(records, System.currentTimeMillis()), secret)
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
                val records = codec.decode(BackupFile.open(bytes, secret)).records
                val found = attempt { people.plan(records) }
                if (found == null) {
                    BackupNotice.PeopleUnreadable
                } else {
                    opened = records
                    pendingPlan = found
                    null
                }
            } catch (wrong: WrongPasswordException) {
                BackupNotice.WrongPassword
            }
        }
    }

    fun onRestore() {
        val records = opened ?: return
        if (work != null) return
        restored = 0 to 0
        run(BackupWork.RESTORING, BackupNotice.PeopleUnreadable) {
            BackupNotice.Restored(people.restore(records) { done, all -> restored = done to all })
        }
    }

    /** Puts away a picked file, opened or not. Nothing in it was changed. */
    fun onPutAway() {
        if (work == null) forgetFile()
    }

    private fun forgetFile() {
        file = null
        opened = null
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
            } catch (tooBig: BackupException) {
                if (kind == BackupWork.SAVING) BackupNotice.TooBig else BackupNotice.NotABackup
            } catch (failed: Exception) {
                onFailure
            } catch (missing: LinkageError) {
                // SQLCipher's native library couldn't load.
                BackupNotice.PeopleUnreadable
            }
            filePicked = file != null
            plan = pendingPlan
            if (said is BackupNotice.Saved) {
                password = ""
                repeated = ""
            }
            if (said is BackupNotice.Restored) forgetFile()
            notice = said
            work = null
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
