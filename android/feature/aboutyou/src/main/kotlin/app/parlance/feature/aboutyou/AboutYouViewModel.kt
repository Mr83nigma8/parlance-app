package app.parlance.feature.aboutyou

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** What just happened, in counts only. */
internal sealed interface AboutNotice {
    /** [replaced]: these took the place of the last answer's. */
    data class Added(val count: Int, val replaced: Boolean) : AboutNotice

    data object Removed : AboutNotice

    data object AllDeleted : AboutNotice

    /** The clipboard still held the question. */
    data object ThatsTheQuestion : AboutNotice

    data object NothingToPaste : AboutNotice

    data object NotSaved : AboutNotice
}

/**
 * About you: his notes, kept as he changes them. What he's typing stays in memory, and [toString] shows
 * nothing personal.
 */
@HiltViewModel
internal class AboutYouViewModel @Inject constructor(private val store: AboutYouStore) : ViewModel() {

    /** Null until they're read. */
    var notes by mutableStateOf<StoredNotes?>(null)
        private set

    /** They're there, but the phone's key doesn't open them. Nothing is changed unless he deletes them. */
    var unreadable by mutableStateOf(false)
        private set
    var typed by mutableStateOf("")
        private set

    /** The note he's changing, and how it reads now. */
    var editing by mutableStateOf<StoredNote?>(null)
        private set
    var edited by mutableStateOf("")
        private set
    var notice by mutableStateOf<AboutNotice?>(null)
        private set
    var confirmDelete by mutableStateOf(false)
        private set

    /** The notes just before the last answer or removal, while Undo can bring them back. */
    private var before by mutableStateOf<StoredNotes?>(null)
    val canUndo: Boolean get() = before != null

    init {
        read()
    }

    private fun read() {
        viewModelScope.launch {
            val found = orNull { store.load() }
            notes = found
            unreadable = found == null
        }
    }

    fun onPasted(text: String?) {
        val had = notes ?: return
        when (val pasted = readPasted(text.orEmpty())) {
            Pasted.TheQuestion -> notice = AboutNotice.ThatsTheQuestion
            Pasted.Nothing -> notice = AboutNotice.NothingToPaste
            is Pasted.Answer -> change({ it.withAnswer(pasted.notes) }, undoTo = had) { now ->
                AboutNotice.Added(now.notes.count { it.pasted }, replaced = had.notes.any { it.pasted })
            }
        }
    }

    fun onTyped(text: String) {
        typed = text.take(NoteLimits.MAX_LENGTH)
    }

    fun onAddTyped() {
        val mine = typed
        if (mine.isBlank()) return
        change({ it.withTyped(mine) }) {
            typed = ""
            null
        }
    }

    fun onEdit(note: StoredNote) {
        editing = note
        edited = note.text
    }

    fun onEdited(text: String) {
        edited = text.take(NoteLimits.MAX_LENGTH)
    }

    fun onCancelEdit() {
        editing = null
        edited = ""
    }

    fun onSaveEdit() {
        val note = editing ?: return
        val text = edited
        change({ it.withChanged(note, text) }) {
            onCancelEdit()
            null
        }
    }

    fun onRemove(note: StoredNote) {
        if (editing == note) onCancelEdit()
        change({ it.without(note) }, undoTo = notes) { AboutNotice.Removed }
    }

    fun onUndo() {
        val back = before ?: return
        change({ back.copy(inUse = it.inUse) }) { null }
    }

    fun onUse(inUse: Boolean) = change({ it.copy(inUse = inUse) }, undoTo = before) { notice }

    fun onAskDelete() {
        confirmDelete = true
    }

    fun onKeep() {
        confirmDelete = false
    }

    fun onDeleteAll() {
        confirmDelete = false
        viewModelScope.launch {
            val gone = orNull { store.deleteAll() } != null
            if (gone) {
                notes = StoredNotes()
                unreadable = false
                before = null
                onCancelEdit()
            }
            notice = if (gone) AboutNotice.AllDeleted else AboutNotice.NotSaved
        }
    }

    /** Saves the change first, then shows it: what's on the screen is what's kept. */
    private fun change(change: (StoredNotes) -> StoredNotes, undoTo: StoredNotes? = null, done: (StoredNotes) -> AboutNotice?) {
        if (notes == null) return
        viewModelScope.launch {
            val now = orNull { store.update(change) }
            if (now == null) {
                notice = AboutNotice.NotSaved
                return@launch
            }
            notes = now
            before = undoTo?.takeIf { it.notes != now.notes }
            notice = done(now)
        }
    }

    private suspend fun <T : Any> orNull(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Deliberately not logged: a message could quote what's in the file.
        null
    }

    override fun toString(): String = "AboutYouViewModel(notes=${notes?.notes?.size}, unreadable=$unreadable)"
}
