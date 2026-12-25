package app.parlance.feature.topics

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.model.ConnectionId
import app.parlance.core.topics.TopicBank
import app.parlance.core.topics.TopicPrompt
import app.parlance.core.topics.TopicSelectionRequest
import app.parlance.core.topics.TopicSelector
import app.parlance.core.topics.TopicStage
import app.parlance.core.topics.TopicTone
import app.parlance.core.vault.ConnectionVault
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Which list is shown in the results pane: fresh suggestions, saved, or used prompts. */
internal enum class TopicsTab { BROWSE, SAVED, USED }

/** Non-sensitive transient notices shown on the Things to talk about screen. */
internal enum class TopicsNotice {
    COPIED,
    SAVED,
    UNSAVED,
    MARKED_USED,
    RESTORED_USED,
    DELETED_ALL,
    SAVE_FAILED,
    DELETE_FAILED,
}

/**
 * Holds Things to talk about filters, selected person, confirmed interest matches, and current
 * prompt batch in memory across configuration changes and folding.
 * Personal text is never written to SavedStateHandle, logs, or [toString].
 */
@HiltViewModel
internal class TopicsViewModel @Inject constructor(
    private val vault: ConnectionVault,
    private val store: TopicsStore,
) : ViewModel() {

    var loaded: Boolean by mutableStateOf(false)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    var storageUnreadable: Boolean by mutableStateOf(false)
        private set

    var people: List<TopicPerson> by mutableStateOf(emptyList())
        private set

    var peopleUnavailable: Boolean by mutableStateOf(false)
        private set

    var selectedPerson: TopicPerson? by mutableStateOf(null)
        private set

    var matchedInterests: List<TopicInterestMatch> by mutableStateOf(emptyList())
        private set

    var personInterestsFailed: Boolean by mutableStateOf(false)
        private set

    var loadingPersonInterests: Boolean by mutableStateOf(false)
        private set

    var selectedTags: Set<String> by mutableStateOf(emptySet())
        private set

    var selectedStage: TopicStage? by mutableStateOf(null)
        private set

    var selectedTone: TopicTone? by mutableStateOf(null)
        private set

    var activeTab: TopicsTab by mutableStateOf(TopicsTab.BROWSE)
        private set

    var marks: StoredTopicsMarks by mutableStateOf(StoredTopicsMarks())
        private set

    var suggestions: List<TopicPrompt> by mutableStateOf(emptyList())
        private set

    var confirmDeleteAll: Boolean by mutableStateOf(false)
        private set

    var notice: TopicsNotice? by mutableStateOf(null)
        private set

    private var seed: Long = 1L
    private var personLoadJob: Job? = null

    val allTags: List<String> = TopicBank.allTags.sorted()

    val currentBucketKey: String
        get() = StoredTopicsMarks.keyFor(selectedPerson?.id)

    val savedPrompts: List<TopicPrompt>
        get() = marks.savedFor(currentBucketKey).mapNotNull(TopicBank::byId)

    val usedPrompts: List<TopicPrompt>
        get() = marks.usedFor(currentBucketKey).mapNotNull(TopicBank::byId)

    init {
        loadInitial()
    }

    private fun loadInitial() {
        viewModelScope.launch {
            busy = true
            val loadedMarks = try {
                store.load()
            } catch (_: LinkageError) {
                null
            } catch (_: Exception) {
                null
            }
            if (loadedMarks == null) {
                storageUnreadable = true
                marks = StoredTopicsMarks()
            } else {
                storageUnreadable = false
                marks = loadedMarks
            }

            try {
                people = vault.topicPeople()
                peopleUnavailable = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: LinkageError) {
                people = emptyList()
                peopleUnavailable = true
            } catch (_: Exception) {
                people = emptyList()
                peopleUnavailable = true
            }

            recomputeSuggestions()
            loaded = true
            busy = false
        }
    }

    private var gotReady = false

    /** Questions for a date, about what [person] likes. Only once, so folding the phone keeps what he chose since. */
    fun getReady(person: ConnectionId?) {
        if (gotReady || !loaded) return
        gotReady = true
        selectStage(TopicStage.DATE_PREP)
        people.firstOrNull { it.id == person }?.let(::selectPerson)
    }

    fun dismissNotice() {
        notice = null
    }

    fun onCopiedPrompt() {
        notice = TopicsNotice.COPIED
    }

    fun selectTab(tab: TopicsTab) {
        activeTab = tab
    }

    fun selectPerson(person: TopicPerson?) {
        personLoadJob?.cancel()
        selectedPerson = person
        matchedInterests = emptyList()
        personInterestsFailed = false
        loadingPersonInterests = person != null
        recomputeSuggestions()

        if (person == null) return
        val requestedId = person.id
        personLoadJob = viewModelScope.launch {
            val loaded = try {
                vault.matchedTopicInterestsFor(requestedId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: LinkageError) {
                null
            } catch (_: Exception) {
                null
            }
            ensureActive()
            if (selectedPerson?.id != requestedId) return@launch
            loadingPersonInterests = false
            if (loaded == null) {
                matchedInterests = emptyList()
                personInterestsFailed = true
            } else {
                matchedInterests = loaded
                personInterestsFailed = false
            }
            recomputeSuggestions()
        }
    }

    fun toggleTag(tag: String) {
        selectedTags = if (tag in selectedTags) selectedTags - tag else selectedTags + tag
        activeTab = TopicsTab.BROWSE
        recomputeSuggestions()
    }

    fun selectStage(stage: TopicStage?) {
        selectedStage = stage
        activeTab = TopicsTab.BROWSE
        recomputeSuggestions()
    }

    fun selectTone(tone: TopicTone?) {
        selectedTone = tone
        activeTab = TopicsTab.BROWSE
        recomputeSuggestions()
    }

    fun surpriseMe() {
        selectedTags = emptySet()
        selectedStage = null
        selectedTone = null
        seed += 17L
        activeTab = TopicsTab.BROWSE
        recomputeSuggestions()
    }

    fun showMore() {
        seed += 1L
        activeTab = TopicsTab.BROWSE
        recomputeSuggestions()
    }

    fun isSaved(promptId: String): Boolean = promptId in marks.savedFor(currentBucketKey)

    fun toggleSaved(promptId: String) {
        if (storageUnreadable || busy) return
        val key = currentBucketKey
        val existing = marks.savedFor(key)
        val adding = promptId !in existing
        val updatedSet = if (adding) existing + promptId else existing - promptId
        val nextMap = if (updatedSet.isEmpty()) {
            marks.savedByKey - key
        } else {
            marks.savedByKey + (key to updatedSet)
        }
        persistMarks(
            next = marks.copy(savedByKey = nextMap),
            successNotice = if (adding) TopicsNotice.SAVED else TopicsNotice.UNSAVED,
        )
    }

    fun markUsed(promptId: String) {
        if (storageUnreadable || busy) return
        val key = currentBucketKey
        val updatedSet = marks.usedFor(key) + promptId
        val nextMap = marks.usedByKey + (key to updatedSet)
        persistMarks(
            next = marks.copy(usedByKey = nextMap),
            successNotice = TopicsNotice.MARKED_USED,
        )
    }

    fun unmarkUsed(promptId: String) {
        if (storageUnreadable || busy) return
        val key = currentBucketKey
        val updatedSet = marks.usedFor(key) - promptId
        val nextMap = if (updatedSet.isEmpty()) {
            marks.usedByKey - key
        } else {
            marks.usedByKey + (key to updatedSet)
        }
        persistMarks(
            next = marks.copy(usedByKey = nextMap),
            successNotice = TopicsNotice.RESTORED_USED,
        )
    }

    fun requestDeleteAll() {
        confirmDeleteAll = true
    }

    fun dismissDeleteAll() {
        confirmDeleteAll = false
    }

    fun confirmDeleteAllMarks() {
        if (busy) return
        confirmDeleteAll = false
        viewModelScope.launch {
            busy = true
            val ok = try {
                store.deleteAll()
            } catch (_: LinkageError) {
                false
            } catch (_: Exception) {
                false
            }
            if (ok) {
                storageUnreadable = false
                marks = StoredTopicsMarks()
                recomputeSuggestions()
                notice = TopicsNotice.DELETED_ALL
            } else {
                notice = TopicsNotice.DELETE_FAILED
            }
            busy = false
        }
    }

    private fun persistMarks(next: StoredTopicsMarks, successNotice: TopicsNotice) {
        viewModelScope.launch {
            busy = true
            val ok = try {
                store.save(next)
            } catch (_: LinkageError) {
                false
            } catch (_: Exception) {
                false
            }
            if (ok) {
                marks = next
                recomputeSuggestions()
                notice = successNotice
            } else {
                notice = TopicsNotice.SAVE_FAILED
            }
            busy = false
        }
    }

    private fun recomputeSuggestions() {
        val personTags = matchedInterests.mapTo(mutableSetOf()) { it.tag }
        val combinedTags = selectedTags + personTags
        val usedIds = marks.usedFor(currentBucketKey)
        suggestions = TopicSelector.select(
            request = TopicSelectionRequest(
                count = BATCH_SIZE,
                sharedTags = combinedTags,
                stage = selectedStage,
                tone = selectedTone,
                usedPromptIds = usedIds,
                seed = seed,
            ),
        )
    }

    override fun toString(): String =
        "TopicsViewModel(hasPerson=${selectedPerson != null}, tags=${selectedTags.size}, stage=$selectedStage, tone=$selectedTone, unreadable=$storageUnreadable)"

    internal companion object {
        const val BATCH_SIZE = 5
    }
}
