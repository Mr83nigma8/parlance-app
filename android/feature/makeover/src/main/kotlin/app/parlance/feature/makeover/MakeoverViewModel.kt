package app.parlance.feature.makeover

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.ProfileSuggestionOption
import app.parlance.core.gateway.ProfileTextKind
import app.parlance.core.gateway.ProfileWriter
import app.parlance.core.gateway.ProfileWritingOutcome
import app.parlance.core.gateway.ProfileWritingRequest
import app.parlance.core.makeover.ReportDiff
import app.parlance.feature.makeover.di.MakeoverClock
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Optional
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Non-sensitive transient notices shown on the X Makeover screen. */
internal enum class MakeoverNotice {
    REPORT_SAVED,
    REPORT_DELETED,
    DELETED_ALL,
    SAVE_FAILED,
    DELETE_FAILED,
}

/** Pending destructive action awaiting explicit user confirmation. */
internal sealed interface PendingMakeoverDelete {
    data class Snapshot(val snapshotId: String) : PendingMakeoverDelete {
        override fun toString(): String = "PendingMakeoverDelete.Snapshot"
    }

    data object All : PendingMakeoverDelete {
        override fun toString(): String = "PendingMakeoverDelete.All"
    }
}

/** Which field the owner asked Gemini to suggest better wording for (issue #190). */
internal sealed interface WordingTarget {
    data object Bio : WordingTarget
    data class Prompt(val promptId: String) : WordingTarget
}

/** Exact disclosure shown before the first request leaves the phone (issue #190). [toString] redacts text. */
internal data class PendingWordingPreview(
    val target: WordingTarget,
    val appName: String,
    val characterLimit: Int,
    val promptQuestion: String?,
    val draftText: String,
) {
    override fun toString(): String =
        "PendingWordingPreview(target=$target, limit=$characterLimit)"
}

/** In-memory Gemini wording state per bio or prompt answer. Never persisted or logged. */
internal sealed interface WordingSuggestionState {
    data object Loading : WordingSuggestionState

    data class Ready(
        val options: List<ProfileSuggestionOption>,
        val questions: List<String>,
    ) : WordingSuggestionState {
        override fun toString(): String =
            "WordingSuggestionState.Ready(options=${options.size}, questions=${questions.size})"
    }

    data class Failed(val problem: GeminiProblem) : WordingSuggestionState
}

/**
 * Holds X Makeover draft, live `:core:biocheck` / `:core:makeover` evaluation, optional connected
 * [ProfilePhotos] lineup summary, in-memory Gemini wording suggestions, saved report snapshots, and
 * comparison diff across configuration changes and folding.
 * Personal text never enters SavedStateHandle, logs, or [toString].
 */
@HiltViewModel
internal class MakeoverViewModel @Inject constructor(
    private val store: MakeoverStore,
    private val clock: MakeoverClock,
    private val writer: ProfileWriter,
    private val profilePhotos: Optional<ProfilePhotos>,
) : ViewModel() {

    var loaded: Boolean by mutableStateOf(false)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    var storageUnreadable: Boolean by mutableStateOf(false)
        private set

    var draft: StoredMakeoverDraft by mutableStateOf(StoredMakeoverDraft())
        private set

    var bioLimitText: String by mutableStateOf(MakeoverAppPreset.HINGE.approxBioLimit.toString())
        private set

    var promptLimitText: String by mutableStateOf(MakeoverAppPreset.HINGE.approxPromptLimit.toString())
        private set

    var snapshots: List<SavedMakeoverSnapshot> by mutableStateOf(emptyList())
        private set

    var snapshotLabelInput: String by mutableStateOf("")
        private set

    var selectedCompareSnapshotId: String? by mutableStateOf(null)
        private set

    /** Non-image lineup summary from [ProfilePhotos] when bound by the coordinator; null keeps the manual form. */
    var connectedLineup: ProfilePhotoLineup? by mutableStateOf(null)
        private set

    var hasConfirmedGeminiSend: Boolean by mutableStateOf(false)
        private set

    var pendingPreview: PendingWordingPreview? by mutableStateOf(null)
        private set

    var wordingStates: Map<WordingTarget, WordingSuggestionState> by mutableStateOf(emptyMap())
        private set

    var evaluation: MakeoverEvaluation by mutableStateOf(MakeoverEngineBridge.evaluate(StoredMakeoverDraft()))
        private set

    var comparisonDiff: ReportDiff? by mutableStateOf(null)
        private set

    var pendingDelete: PendingMakeoverDelete? by mutableStateOf(null)
        private set

    var notice: MakeoverNotice? by mutableStateOf(null)
        private set

    private val wordingJobs = LinkedHashMap<WordingTarget, Job>()

    val selectedCompareSnapshot: SavedMakeoverSnapshot?
        get() = snapshots.firstOrNull { it.id == selectedCompareSnapshotId }

    init {
        loadInitial()
    }

    private fun loadInitial() {
        viewModelScope.launch {
            busy = true
            val stored = try {
                store.load()
            } catch (_: LinkageError) {
                null
            } catch (_: Exception) {
                null
            }
            connectedLineup = readConnectedLineup()
            if (stored == null) {
                storageUnreadable = true
                applyLoadedState(StoredMakeoverState())
            } else {
                storageUnreadable = false
                applyLoadedState(stored)
            }
            loaded = true
            busy = false
        }
    }

    fun refreshConnectedPhotos() {
        if (!profilePhotos.isPresent) return
        viewModelScope.launch {
            connectedLineup = readConnectedLineup()
            evaluation = MakeoverEngineBridge.evaluate(draft, connectedLineup)
            recomputeComparison()
        }
    }

    private suspend fun readConnectedLineup(): ProfilePhotoLineup? {
        if (!profilePhotos.isPresent) return null
        return try {
            profilePhotos.get().currentLineup()?.takeIf { it.slots.isNotEmpty() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: LinkageError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun dismissNotice() {
        notice = null
    }

    // --- App & character limits ---

    fun selectAppPreset(preset: MakeoverAppPreset) {
        bioLimitText = preset.approxBioLimit.toString()
        promptLimitText = preset.approxPromptLimit.toString()
        updateDraft {
            it.copy(
                appPreset = preset,
                bioLimit = preset.approxBioLimit,
                promptLimit = preset.approxPromptLimit,
            )
        }
    }

    fun onCustomAppNameChange(value: String) {
        updateDraft { it.copy(customAppName = value) }
    }

    fun onBioLimitChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(4)
        bioLimitText = digits
        val parsed = digits.toIntOrNull()?.coerceIn(1, MAX_LIMIT) ?: return
        updateDraft { it.copy(bioLimit = parsed) }
    }

    fun onPromptLimitChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(4)
        promptLimitText = digits
        val parsed = digits.toIntOrNull()?.coerceIn(1, MAX_LIMIT) ?: return
        updateDraft { it.copy(promptLimit = parsed) }
    }

    // --- Bio & prompts ---

    fun onBioTextChange(value: String) {
        updateDraft { it.copy(bioText = value) }
    }

    fun addPrompt() {
        if (draft.prompts.size >= MAX_PROMPTS) return
        updateDraft { current ->
            current.copy(prompts = current.prompts + StoredPromptEntry(id = newId()))
        }
    }

    fun onPromptQuestionChange(promptId: String, value: String) {
        updateDraft { current ->
            current.copy(
                prompts = current.prompts.map {
                    if (it.id == promptId) it.copy(question = value) else it
                },
            )
        }
    }

    fun onPromptAnswerChange(promptId: String, value: String) {
        updateDraft { current ->
            current.copy(
                prompts = current.prompts.map {
                    if (it.id == promptId) it.copy(answer = value) else it
                },
            )
        }
    }

    fun removePrompt(promptId: String) {
        val target = WordingTarget.Prompt(promptId)
        wordingJobs.remove(target)?.cancel()
        wordingStates = wordingStates - target
        if (pendingPreview?.target == target) pendingPreview = null
        updateDraft { current ->
            current.copy(prompts = current.prompts.filterNot { it.id == promptId })
        }
    }

    // --- Gemini wording suggestions (issue #190) ---

    fun requestBetterWording(target: WordingTarget) {
        val preview = buildPreview(target) ?: return
        if (!hasConfirmedGeminiSend) {
            pendingPreview = preview
            return
        }
        sendWordingRequest(preview)
    }

    fun cancelWordingPreview() {
        pendingPreview = null
    }

    fun confirmWordingPreview() {
        val preview = pendingPreview ?: return
        pendingPreview = null
        hasConfirmedGeminiSend = true
        sendWordingRequest(preview)
    }

    fun applySuggestedWording(target: WordingTarget, text: String) {
        when (target) {
            WordingTarget.Bio -> onBioTextChange(text)
            is WordingTarget.Prompt -> onPromptAnswerChange(target.promptId, text)
        }
    }

    fun dismissWordingResult(target: WordingTarget) {
        wordingJobs.remove(target)?.cancel()
        wordingStates = wordingStates - target
    }

    private fun buildPreview(target: WordingTarget): PendingWordingPreview? = when (target) {
        WordingTarget.Bio -> {
            val clean = draft.bioText.trim()
            if (clean.isEmpty()) {
                null
            } else {
                PendingWordingPreview(
                    target = target,
                    appName = draft.effectiveAppName,
                    characterLimit = draft.bioLimit.coerceAtLeast(1),
                    promptQuestion = null,
                    draftText = clean,
                )
            }
        }

        is WordingTarget.Prompt -> {
            val entry = draft.prompts.firstOrNull { it.id == target.promptId } ?: return null
            val clean = entry.answer.trim()
            if (clean.isEmpty()) {
                null
            } else {
                PendingWordingPreview(
                    target = target,
                    appName = draft.effectiveAppName,
                    characterLimit = draft.promptLimit.coerceAtLeast(1),
                    promptQuestion = entry.question.trim().takeIf { it.isNotEmpty() },
                    draftText = clean,
                )
            }
        }
    }

    private fun sendWordingRequest(preview: PendingWordingPreview) {
        val target = preview.target
        val request = ProfileWritingRequest.of(
            kind = if (target is WordingTarget.Bio) ProfileTextKind.BIO else ProfileTextKind.PROMPT,
            draft = preview.draftText,
            promptQuestion = preview.promptQuestion,
            appName = preview.appName,
            characterLimit = preview.characterLimit,
        ) ?: run {
            wordingStates = wordingStates + (target to WordingSuggestionState.Failed(GeminiProblem.Unavailable))
            return
        }

        wordingJobs.remove(target)?.cancel()
        wordingStates = wordingStates + (target to WordingSuggestionState.Loading)
        wordingJobs[target] = viewModelScope.launch {
            val outcome = try {
                writer.suggestProfileWording(request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: LinkageError) {
                ProfileWritingOutcome.Failed(GeminiProblem.Unavailable)
            } catch (_: Exception) {
                ProfileWritingOutcome.Failed(GeminiProblem.Unavailable)
            }
            val next = when (outcome) {
                is ProfileWritingOutcome.Suggested -> WordingSuggestionState.Ready(
                    options = outcome.options,
                    questions = outcome.questions,
                )

                is ProfileWritingOutcome.Failed -> WordingSuggestionState.Failed(outcome.problem)
            }
            wordingStates = wordingStates + (target to next)
            wordingJobs.remove(target)
        }
    }

    // --- Optional lineup summary ---

    fun addPhotoSlot() {
        if (draft.photoSlots.size >= MAX_PHOTOS) return
        updateDraft { current ->
            val isFirst = current.photoSlots.isEmpty()
            current.copy(
                photoSlots = current.photoSlots + StoredPhotoSlot(
                    id = newId(),
                    clearSoloFace = isFirst,
                    categories = if (isFirst) setOf(StoredPhotoCategory.PRIMARY) else emptySet(),
                ),
            )
        }
    }

    fun togglePhotoSoloFace(slotId: String) {
        updatePhotoSlot(slotId) { it.copy(clearSoloFace = !it.clearSoloFace) }
    }

    fun togglePhotoCategory(slotId: String, category: StoredPhotoCategory) {
        updatePhotoSlot(slotId) { slot ->
            val next = if (category in slot.categories) {
                slot.categories - category
            } else {
                slot.categories + category
            }
            slot.copy(categories = next)
        }
    }

    fun selectPhotoClarity(slotId: String, clarity: PhotoClarityLevel) {
        updatePhotoSlot(slotId) { it.copy(clarity = clarity) }
    }

    fun togglePhotoDuplicate(slotId: String) {
        updatePhotoSlot(slotId) { it.copy(duplicateOfAnother = !it.duplicateOfAnother) }
    }

    fun removePhotoSlot(slotId: String) {
        updateDraft { current ->
            current.copy(photoSlots = current.photoSlots.filterNot { it.id == slotId })
        }
    }

    // --- Saved snapshots & comparison ---

    fun onSnapshotLabelChange(value: String) {
        snapshotLabelInput = value
    }

    fun saveSnapshot() {
        if (storageUnreadable || busy || !evaluation.hasAnyInput) return
        val savedDate = clock.today().toString()
        val label = snapshotLabelInput.trim().ifEmpty {
            "${draft.effectiveAppName} · $savedDate"
        }
        val snapshot = SavedMakeoverSnapshot(
            id = newId(),
            label = label,
            savedDate = savedDate,
            appName = draft.effectiveAppName,
            reportJson = evaluation.report.toJson(),
        )
        val nextSnapshots = listOf(snapshot) + snapshots
        val nextState = StoredMakeoverState(draft = draft, snapshots = nextSnapshots)
        persist(nextState, MakeoverNotice.REPORT_SAVED) {
            snapshots = nextSnapshots
            snapshotLabelInput = ""
            if (selectedCompareSnapshotId == null) {
                selectedCompareSnapshotId = snapshot.id
            }
            recomputeComparison()
        }
    }

    fun selectCompareSnapshot(snapshotId: String) {
        if (snapshots.none { it.id == snapshotId }) return
        selectedCompareSnapshotId = snapshotId
        recomputeComparison()
    }

    // --- Delete with confirmation ---

    fun requestDeleteSnapshot(snapshotId: String) {
        if (snapshots.any { it.id == snapshotId }) {
            pendingDelete = PendingMakeoverDelete.Snapshot(snapshotId)
        }
    }

    fun requestDeleteAll() {
        pendingDelete = PendingMakeoverDelete.All
    }

    fun dismissPendingDelete() {
        pendingDelete = null
    }

    fun confirmPendingDelete() {
        if (busy) return
        val action = pendingDelete ?: return
        pendingDelete = null

        when (action) {
            is PendingMakeoverDelete.Snapshot -> {
                if (storageUnreadable) return
                val nextSnapshots = snapshots.filterNot { it.id == action.snapshotId }
                val nextState = StoredMakeoverState(draft = draft, snapshots = nextSnapshots)
                persist(nextState, MakeoverNotice.REPORT_DELETED) {
                    snapshots = nextSnapshots
                    if (selectedCompareSnapshotId == action.snapshotId) {
                        selectedCompareSnapshotId = nextSnapshots.firstOrNull()?.id
                    }
                    recomputeComparison()
                }
            }

            PendingMakeoverDelete.All -> {
                viewModelScope.launch {
                    busy = true
                    wordingJobs.values.forEach { it.cancel() }
                    wordingJobs.clear()
                    wordingStates = emptyMap()
                    pendingPreview = null
                    val removed = try {
                        store.deleteAll()
                    } catch (_: LinkageError) {
                        false
                    } catch (_: Exception) {
                        false
                    }
                    if (removed) {
                        storageUnreadable = false
                        snapshotLabelInput = ""
                        applyLoadedState(StoredMakeoverState())
                        notice = MakeoverNotice.DELETED_ALL
                    } else {
                        notice = MakeoverNotice.DELETE_FAILED
                    }
                    busy = false
                }
            }
        }
    }

    private fun updateDraft(transform: (StoredMakeoverDraft) -> StoredMakeoverDraft) {
        draft = transform(draft)
        evaluation = MakeoverEngineBridge.evaluate(draft, connectedLineup)
        recomputeComparison()
    }

    private fun updatePhotoSlot(
        slotId: String,
        transform: (StoredPhotoSlot) -> StoredPhotoSlot,
    ) {
        updateDraft { current ->
            current.copy(
                photoSlots = current.photoSlots.map { if (it.id == slotId) transform(it) else it },
            )
        }
    }

    private fun applyLoadedState(state: StoredMakeoverState) {
        draft = state.draft
        bioLimitText = state.draft.bioLimit.toString()
        promptLimitText = state.draft.promptLimit.toString()
        snapshots = state.snapshots
        selectedCompareSnapshotId = state.snapshots.firstOrNull()?.id
        evaluation = MakeoverEngineBridge.evaluate(state.draft, connectedLineup)
        recomputeComparison()
    }

    private fun recomputeComparison() {
        val earlier = selectedCompareSnapshot
        comparisonDiff = if (earlier != null && evaluation.hasAnyInput) {
            MakeoverEngineBridge.compareSnapshotToCurrent(earlier, evaluation.report)
        } else {
            null
        }
    }

    private fun persist(
        nextState: StoredMakeoverState,
        successNotice: MakeoverNotice,
        onSaved: () -> Unit,
    ) {
        viewModelScope.launch {
            busy = true
            val ok = try {
                store.save(nextState)
            } catch (_: LinkageError) {
                false
            } catch (_: Exception) {
                false
            }
            if (ok) {
                onSaved()
                notice = successNotice
            } else {
                notice = MakeoverNotice.SAVE_FAILED
            }
            busy = false
        }
    }

    private fun newId(): String = UUID.randomUUID().toString()

    override fun toString(): String =
        "MakeoverViewModel(snapshots=${snapshots.size}, photos=${draft.photoSlots.size}, unreadable=$storageUnreadable)"

    internal companion object {
        const val MAX_LIMIT = 2000
        const val MAX_PROMPTS = 6
        const val MAX_PHOTOS = 9
    }
}
