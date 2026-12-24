package app.parlance.feature.insights

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.feature.insights.di.InsightsClock
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.launch

/** One editable live-period row inside [VersionDraft]. */
internal data class LivePeriodDraft(
    val id: String,
    val startDate: String,
    val endDate: String,
    val source: StoredProvenance,
    val saved: Boolean,
) {
    override fun toString(): String = "LivePeriodDraft(source=$source, saved=$saved)"
}

/** In-memory draft for adding or editing a profile version. Never saved to SavedStateHandle. */
internal data class VersionDraft(
    val editingVersionId: String?,
    val kind: StoredAssetKind,
    val label: String,
    val platform: String,
    val periods: List<LivePeriodDraft>,
    val error: VersionFormError? = null,
) {
    override fun toString(): String =
        "VersionDraft(editing=${editingVersionId != null}, kind=$kind, periods=${periods.size})"
}

internal enum class VersionFormError {
    MISSING_NAME,
    MISSING_APP,
    MISSING_PERIOD,
    INVALID_DATE,
    END_BEFORE_START,
}

/** In-memory draft for adding or editing typed result counts. Never saved to SavedStateHandle. */
internal data class ResultDraft(
    val editingResultId: String?,
    val versionId: String,
    val fromDate: String,
    val untilDate: String,
    val source: StoredProvenance,
    val likesText: String = "",
    val matchesText: String = "",
    val conversationsText: String = "",
    val datesText: String = "",
    val repliesText: String = "",
    val messagesSentText: String = "",
    val error: ResultFormError? = null,
) {
    override fun toString(): String =
        "ResultDraft(editing=${editingResultId != null}, source=$source)"
}

internal enum class ResultFormError {
    INVALID_DATE,
    END_BEFORE_START,
    OUTSIDE_LIVE_DATES,
    INVALID_NUMBER,
    NO_COUNTS_ENTERED,
}

/** Non-sensitive transient feedback shown at the top of X Insights. */
internal enum class InsightsNotice {
    VERSION_SAVED,
    VERSION_DELETED,
    PERIOD_DELETED,
    RESULT_SAVED,
    RESULT_DELETED,
    DELETED_ALL,
    SAVE_FAILED,
    DELETE_FAILED,
}

/** Pending destructive action awaiting explicit user confirmation. */
internal sealed interface PendingDelete {
    data class Version(val versionId: String) : PendingDelete {
        override fun toString(): String = "PendingDelete.Version"
    }

    data class LivePeriod(val versionId: String, val periodId: String) : PendingDelete {
        override fun toString(): String = "PendingDelete.LivePeriod"
    }

    data class Result(val resultId: String) : PendingDelete {
        override fun toString(): String = "PendingDelete.Result"
    }

    data object All : PendingDelete {
        override fun toString(): String = "PendingDelete.All"
    }
}

/**
 * Holds X Insights state in memory across configuration changes and folding, persisting encrypted
 * records via [InsightsStore] and computing all reports and comparisons through [InsightsEngineBridge].
 * Personal text is never placed in SavedStateHandle, logs, or [toString].
 */
@HiltViewModel
internal class InsightsViewModel @Inject constructor(
    private val store: InsightsStore,
    private val clock: InsightsClock,
) : ViewModel() {

    var loaded: Boolean by mutableStateOf(false)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    var storageUnreadable: Boolean by mutableStateOf(false)
        private set

    var versions: List<StoredVersion> by mutableStateOf(emptyList())
        private set

    var results: List<StoredResultEntry> by mutableStateOf(emptyList())
        private set

    var summariesByVersionId: Map<String, VersionSummary> by mutableStateOf(emptyMap())
        private set

    var selectedVersionId: String? by mutableStateOf(null)
        private set

    var versionDraft: VersionDraft? by mutableStateOf(null)
        private set

    var resultDraft: ResultDraft? by mutableStateOf(null)
        private set

    var compareBaselineId: String? by mutableStateOf(null)
        private set

    var compareCandidateId: String? by mutableStateOf(null)
        private set

    var compareTarget: ComparisonTarget by mutableStateOf(ComparisonTarget.MATCHES_PER_DAY)
        private set

    var comparisonSummary: ComparisonSummary? by mutableStateOf(null)
        private set

    var pendingDelete: PendingDelete? by mutableStateOf(null)
        private set

    var notice: InsightsNotice? by mutableStateOf(null)
        private set

    val selectedVersion: StoredVersion?
        get() = versions.firstOrNull { it.id == selectedVersionId }

    val selectedSummary: VersionSummary?
        get() = selectedVersionId?.let { summariesByVersionId[it] }

    val selectedVersionResults: List<StoredResultEntry>
        get() = selectedVersionId?.let { id ->
            results.filter { it.versionId == id }.sortedByDescending { it.fromDate }
        }.orEmpty()

    init {
        loadInitialState()
    }

    private fun loadInitialState() {
        viewModelScope.launch {
            busy = true
            val stored = try {
                store.load()
            } catch (_: LinkageError) {
                null
            } catch (_: Exception) {
                null
            }
            if (stored == null) {
                storageUnreadable = true
                applyState(StoredInsightsState())
            } else {
                storageUnreadable = false
                applyState(stored)
            }
            loaded = true
            busy = false
        }
    }

    fun selectVersion(versionId: String) {
        if (versions.none { it.id == versionId }) return
        selectedVersionId = versionId
        resultDraft = null
    }

    fun dismissNotice() {
        notice = null
    }

    // --- Version editor ---

    fun startAddVersion() {
        if (storageUnreadable) return
        val today = InsightsDates.format(clock.today())
        resultDraft = null
        versionDraft = VersionDraft(
            editingVersionId = null,
            kind = StoredAssetKind.PHOTO_SET,
            label = "",
            platform = InsightsPlatforms.presets.first(),
            periods = listOf(
                LivePeriodDraft(
                    id = newId(),
                    startDate = today,
                    endDate = "",
                    source = StoredProvenance.USER_REPORTED,
                    saved = false,
                ),
            ),
        )
    }

    fun startEditVersion(versionId: String) {
        if (storageUnreadable) return
        val existing = versions.firstOrNull { it.id == versionId } ?: return
        resultDraft = null
        selectedVersionId = versionId
        val periodDrafts = existing.livePeriods.map { period ->
            LivePeriodDraft(
                id = period.id,
                startDate = period.startDate,
                endDate = period.endDate.orEmpty(),
                source = period.source,
                saved = true,
            )
        }.ifEmpty {
            listOf(
                LivePeriodDraft(
                    id = newId(),
                    startDate = InsightsDates.format(clock.today()),
                    endDate = "",
                    source = StoredProvenance.USER_REPORTED,
                    saved = false,
                ),
            )
        }
        versionDraft = VersionDraft(
            editingVersionId = existing.id,
            kind = existing.kind,
            label = existing.label,
            platform = existing.platform,
            periods = periodDrafts,
        )
    }

    fun cancelVersionDraft() {
        versionDraft = null
    }

    fun onVersionKindChange(kind: StoredAssetKind) {
        versionDraft = versionDraft?.copy(kind = kind, error = null)
    }

    fun onVersionLabelChange(label: String) {
        versionDraft = versionDraft?.copy(label = label, error = null)
    }

    fun onVersionPlatformChange(platform: String) {
        versionDraft = versionDraft?.copy(platform = platform, error = null)
    }

    fun onPeriodStartChange(periodId: String, value: String) {
        updateDraftPeriod(periodId) { it.copy(startDate = value) }
    }

    fun onPeriodEndChange(periodId: String, value: String) {
        updateDraftPeriod(periodId) { it.copy(endDate = value) }
    }

    fun onPeriodSourceChange(periodId: String, source: StoredProvenance) {
        updateDraftPeriod(periodId) { it.copy(source = source) }
    }

    fun addDraftPeriod() {
        val current = versionDraft ?: return
        val today = InsightsDates.format(clock.today())
        versionDraft = current.copy(
            periods = current.periods + LivePeriodDraft(
                id = newId(),
                startDate = today,
                endDate = "",
                source = StoredProvenance.USER_REPORTED,
                saved = false,
            ),
            error = null,
        )
    }

    fun requestRemovePeriod(periodId: String) {
        val current = versionDraft ?: return
        if (current.periods.size <= 1) return
        val target = current.periods.firstOrNull { it.id == periodId } ?: return
        val storedVersion = current.editingVersionId?.let { id -> versions.firstOrNull { it.id == id } }
        val canDeleteImmediatelyFromDisk = target.saved &&
            storedVersion != null &&
            storedVersion.livePeriods.count { it.id != periodId } >= 1
        if (canDeleteImmediatelyFromDisk) {
            pendingDelete = PendingDelete.LivePeriod(
                versionId = storedVersion.id,
                periodId = periodId,
            )
        } else {
            versionDraft = current.copy(
                periods = current.periods.filterNot { it.id == periodId },
                error = null,
            )
        }
    }

    fun saveVersionDraft() {
        if (storageUnreadable || busy) return
        val draft = versionDraft ?: return
        val cleanLabel = draft.label.trim()
        if (cleanLabel.isEmpty()) {
            versionDraft = draft.copy(error = VersionFormError.MISSING_NAME)
            return
        }
        val cleanPlatform = InsightsPlatforms.normalize(draft.platform)
        if (cleanPlatform.isEmpty()) {
            versionDraft = draft.copy(error = VersionFormError.MISSING_APP)
            return
        }
        if (draft.periods.isEmpty()) {
            versionDraft = draft.copy(error = VersionFormError.MISSING_PERIOD)
            return
        }

        val parsedPeriods = mutableListOf<StoredLivePeriod>()
        for (periodDraft in draft.periods) {
            val start = InsightsDates.parse(periodDraft.startDate)
            if (start == null) {
                versionDraft = draft.copy(error = VersionFormError.INVALID_DATE)
                return
            }
            val endRaw = periodDraft.endDate.trim()
            val end = if (endRaw.isEmpty()) {
                null
            } else {
                val parsedEnd = InsightsDates.parse(endRaw)
                if (parsedEnd == null) {
                    versionDraft = draft.copy(error = VersionFormError.INVALID_DATE)
                    return
                }
                if (parsedEnd.isBefore(start)) {
                    versionDraft = draft.copy(error = VersionFormError.END_BEFORE_START)
                    return
                }
                parsedEnd
            }
            parsedPeriods += StoredLivePeriod(
                id = periodDraft.id,
                startDate = InsightsDates.format(start),
                endDate = end?.let(InsightsDates::format),
                source = periodDraft.source,
            )
        }

        val existing = draft.editingVersionId?.let { id -> versions.firstOrNull { it.id == id } }
        val versionId = existing?.id ?: newId()
        val createdDate = existing?.createdDate ?: InsightsDates.format(clock.today())
        val updatedVersion = StoredVersion(
            id = versionId,
            kind = draft.kind,
            label = cleanLabel,
            platform = cleanPlatform,
            createdDate = createdDate,
            livePeriods = parsedPeriods.sortedBy { it.startDate },
        )

        val nextVersions = if (existing == null) {
            versions + updatedVersion
        } else {
            versions.map { if (it.id == versionId) updatedVersion else it }
        }
        val nextState = StoredInsightsState(versions = nextVersions, results = results)

        persist(nextState, InsightsNotice.VERSION_SAVED) {
            selectedVersionId = versionId
            versionDraft = null
        }
    }

    // --- Result editor ---

    fun startAddResult(versionId: String) {
        if (storageUnreadable) return
        val version = versions.firstOrNull { it.id == versionId } ?: return
        selectedVersionId = versionId
        versionDraft = null
        val latestPeriod = version.livePeriods.maxByOrNull { it.startDate }
        val today = InsightsDates.format(clock.today())
        val defaultFrom = latestPeriod?.startDate ?: today
        val defaultUntil = latestPeriod?.endDate?.takeIf { it.isNotBlank() } ?: today
        resultDraft = ResultDraft(
            editingResultId = null,
            versionId = versionId,
            fromDate = defaultFrom,
            untilDate = defaultUntil,
            source = StoredProvenance.USER_REPORTED,
        )
    }

    fun startEditResult(resultId: String) {
        if (storageUnreadable) return
        val existing = results.firstOrNull { it.id == resultId } ?: return
        selectedVersionId = existing.versionId
        versionDraft = null
        resultDraft = ResultDraft(
            editingResultId = existing.id,
            versionId = existing.versionId,
            fromDate = existing.fromDate,
            untilDate = existing.untilDate,
            source = existing.source,
            likesText = existing.counts[StoredMetric.LIKES]?.toString().orEmpty(),
            matchesText = existing.counts[StoredMetric.MATCHES]?.toString().orEmpty(),
            conversationsText = existing.counts[StoredMetric.CONVERSATIONS_STARTED]?.toString().orEmpty(),
            datesText = existing.counts[StoredMetric.DATES]?.toString().orEmpty(),
            repliesText = existing.counts[StoredMetric.REPLIES]?.toString().orEmpty(),
            messagesSentText = existing.counts[StoredMetric.MESSAGES_SENT]?.toString().orEmpty(),
        )
    }

    fun cancelResultDraft() {
        resultDraft = null
    }

    fun onResultFromDateChange(value: String) {
        resultDraft = resultDraft?.copy(fromDate = value, error = null)
    }

    fun onResultUntilDateChange(value: String) {
        resultDraft = resultDraft?.copy(untilDate = value, error = null)
    }

    fun onResultSourceChange(source: StoredProvenance) {
        resultDraft = resultDraft?.copy(source = source, error = null)
    }

    fun onResultCountChange(metric: StoredMetric, value: String) {
        val current = resultDraft ?: return
        resultDraft = when (metric) {
            StoredMetric.LIKES -> current.copy(likesText = value, error = null)
            StoredMetric.MATCHES -> current.copy(matchesText = value, error = null)
            StoredMetric.CONVERSATIONS_STARTED -> current.copy(conversationsText = value, error = null)
            StoredMetric.DATES -> current.copy(datesText = value, error = null)
            StoredMetric.REPLIES -> current.copy(repliesText = value, error = null)
            StoredMetric.MESSAGES_SENT -> current.copy(messagesSentText = value, error = null)
        }
    }

    fun saveResultDraft() {
        if (storageUnreadable || busy) return
        val draft = resultDraft ?: return
        val version = versions.firstOrNull { it.id == draft.versionId } ?: return

        val fromDate = InsightsDates.parse(draft.fromDate)
        val untilDate = InsightsDates.parse(draft.untilDate)
        if (fromDate == null || untilDate == null) {
            resultDraft = draft.copy(error = ResultFormError.INVALID_DATE)
            return
        }
        if (untilDate.isBefore(fromDate)) {
            resultDraft = draft.copy(error = ResultFormError.END_BEFORE_START)
            return
        }
        if (!InsightsEngineBridge.overlapsAnyLivePeriod(version, fromDate, untilDate, clock.today())) {
            resultDraft = draft.copy(error = ResultFormError.OUTSIDE_LIVE_DATES)
            return
        }

        val rawFields = listOf(
            StoredMetric.LIKES to draft.likesText,
            StoredMetric.MATCHES to draft.matchesText,
            StoredMetric.CONVERSATIONS_STARTED to draft.conversationsText,
            StoredMetric.DATES to draft.datesText,
            StoredMetric.REPLIES to draft.repliesText,
            StoredMetric.MESSAGES_SENT to draft.messagesSentText,
        )
        val parsedCounts = linkedMapOf<StoredMetric, Long>()
        for ((metric, raw) in rawFields) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val parsed = trimmed.toLongOrNull()
            if (parsed == null || parsed < 0L) {
                resultDraft = draft.copy(error = ResultFormError.INVALID_NUMBER)
                return
            }
            parsedCounts[metric] = parsed
        }
        if (parsedCounts.isEmpty()) {
            resultDraft = draft.copy(error = ResultFormError.NO_COUNTS_ENTERED)
            return
        }

        val existing = draft.editingResultId?.let { id -> results.firstOrNull { it.id == id } }
        val entryId = existing?.id ?: newId()
        val updatedEntry = StoredResultEntry(
            id = entryId,
            versionId = version.id,
            fromDate = InsightsDates.format(fromDate),
            untilDate = InsightsDates.format(untilDate),
            source = draft.source,
            counts = parsedCounts,
        )

        val nextResults = if (existing == null) {
            results + updatedEntry
        } else {
            results.map { if (it.id == entryId) updatedEntry else it }
        }
        val nextState = StoredInsightsState(versions = versions, results = nextResults)

        persist(nextState, InsightsNotice.RESULT_SAVED) {
            resultDraft = null
        }
    }

    // --- Compare two versions ---

    fun selectCompareBaseline(versionId: String) {
        if (versions.none { it.id == versionId }) return
        compareBaselineId = versionId
        recomputeComparison()
    }

    fun selectCompareCandidate(versionId: String) {
        if (versions.none { it.id == versionId }) return
        compareCandidateId = versionId
        recomputeComparison()
    }

    fun selectCompareTarget(target: ComparisonTarget) {
        compareTarget = target
        recomputeComparison()
    }

    // --- Destructive actions with confirmation ---

    fun requestDeleteVersion(versionId: String) {
        if (versions.any { it.id == versionId }) {
            pendingDelete = PendingDelete.Version(versionId)
        }
    }

    fun requestDeleteResult(resultId: String) {
        if (results.any { it.id == resultId }) {
            pendingDelete = PendingDelete.Result(resultId)
        }
    }

    fun requestDeleteAll() {
        pendingDelete = PendingDelete.All
    }

    fun dismissPendingDelete() {
        pendingDelete = null
    }

    fun confirmPendingDelete() {
        if (busy) return
        val action = pendingDelete ?: return
        pendingDelete = null

        when (action) {
            is PendingDelete.Version -> {
                if (storageUnreadable) return
                val nextVersions = versions.filterNot { it.id == action.versionId }
                val nextResults = results.filterNot { it.versionId == action.versionId }
                persist(
                    StoredInsightsState(versions = nextVersions, results = nextResults),
                    InsightsNotice.VERSION_DELETED,
                ) {
                    if (versionDraft?.editingVersionId == action.versionId) versionDraft = null
                    if (resultDraft?.versionId == action.versionId) resultDraft = null
                }
            }

            is PendingDelete.LivePeriod -> {
                if (storageUnreadable) return
                val targetVersion = versions.firstOrNull { it.id == action.versionId } ?: return
                val remainingPeriods = targetVersion.livePeriods.filterNot { it.id == action.periodId }
                if (remainingPeriods.isEmpty()) return
                val updatedVersion = targetVersion.copy(livePeriods = remainingPeriods)
                val nextVersions = versions.map { if (it.id == action.versionId) updatedVersion else it }
                persist(
                    StoredInsightsState(versions = nextVersions, results = results),
                    InsightsNotice.PERIOD_DELETED,
                ) {
                    val draft = versionDraft
                    if (draft != null && draft.editingVersionId == action.versionId) {
                        versionDraft = draft.copy(
                            periods = draft.periods.filterNot { it.id == action.periodId },
                            error = null,
                        )
                    }
                }
            }

            is PendingDelete.Result -> {
                if (storageUnreadable) return
                val nextResults = results.filterNot { it.id == action.resultId }
                persist(
                    StoredInsightsState(versions = versions, results = nextResults),
                    InsightsNotice.RESULT_DELETED,
                ) {
                    if (resultDraft?.editingResultId == action.resultId) resultDraft = null
                }
            }

            PendingDelete.All -> {
                viewModelScope.launch {
                    busy = true
                    val removed = try {
                        store.deleteAll()
                    } catch (_: LinkageError) {
                        false
                    } catch (_: Exception) {
                        false
                    }
                    if (removed) {
                        storageUnreadable = false
                        versionDraft = null
                        resultDraft = null
                        applyState(StoredInsightsState())
                        notice = InsightsNotice.DELETED_ALL
                    } else {
                        notice = InsightsNotice.DELETE_FAILED
                    }
                    busy = false
                }
            }
        }
    }

    private fun updateDraftPeriod(
        periodId: String,
        transform: (LivePeriodDraft) -> LivePeriodDraft,
    ) {
        val current = versionDraft ?: return
        versionDraft = current.copy(
            periods = current.periods.map { if (it.id == periodId) transform(it) else it },
            error = null,
        )
    }

    private fun persist(
        nextState: StoredInsightsState,
        successNotice: InsightsNotice,
        onSaved: () -> Unit = {},
    ) {
        viewModelScope.launch {
            busy = true
            val saved = try {
                store.save(nextState)
            } catch (_: LinkageError) {
                false
            } catch (_: Exception) {
                false
            }
            if (saved) {
                applyState(nextState)
                onSaved()
                notice = successNotice
            } else {
                notice = InsightsNotice.SAVE_FAILED
            }
            busy = false
        }
    }

    private fun applyState(state: StoredInsightsState) {
        versions = state.versions
        results = state.results
        val today = clock.today()
        summariesByVersionId = state.versions.associate { version ->
            version.id to InsightsEngineBridge.summarizeVersion(version, state.results, today)
        }

        val currentSelected = selectedVersionId
        selectedVersionId = if (currentSelected != null && state.versions.any { it.id == currentSelected }) {
            currentSelected
        } else {
            state.versions.firstOrNull()?.id
        }

        reconcileCompareSelections(state.versions)
        recomputeComparison()
    }

    private fun reconcileCompareSelections(available: List<StoredVersion>) {
        if (available.size < 2) {
            compareBaselineId = available.firstOrNull()?.id
            compareCandidateId = null
            return
        }
        val validBaseline = compareBaselineId?.takeIf { id -> available.any { it.id == id } }
            ?: available.first().id
        val baselineVersion = available.first { it.id == validBaseline }

        val validCandidate = compareCandidateId
            ?.takeIf { id -> id != validBaseline && available.any { it.id == id } }
            ?: available.firstOrNull {
                it.id != validBaseline &&
                    it.kind == baselineVersion.kind &&
                    InsightsPlatforms.normalize(it.platform) == InsightsPlatforms.normalize(baselineVersion.platform)
            }?.id
            ?: available.first { it.id != validBaseline }.id

        compareBaselineId = validBaseline
        compareCandidateId = validCandidate
    }

    private fun recomputeComparison() {
        val baselineId = compareBaselineId
        val candidateId = compareCandidateId
        if (baselineId == null || candidateId == null || baselineId == candidateId) {
            comparisonSummary = null
            return
        }
        val baseline = summariesByVersionId[baselineId]
        val candidate = summariesByVersionId[candidateId]
        if (baseline == null || candidate == null) {
            comparisonSummary = null
            return
        }
        comparisonSummary = InsightsEngineBridge.compare(baseline, candidate, compareTarget)
    }

    private fun newId(): String = UUID.randomUUID().toString()

    override fun toString(): String =
        "InsightsViewModel(versions=${versions.size}, results=${results.size}, unreadable=$storageUnreadable)"
}
