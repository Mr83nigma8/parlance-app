package app.parlance.feature.insights

import app.parlance.core.insights.Verdict
import app.parlance.feature.insights.di.InsightsClock
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pure JVM tests for [InsightsViewModel]. TEST DATA throughout. */
@OptIn(ExperimentalCoroutinesApi::class)
class InsightsViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val fixedClock = object : InsightsClock {
        override fun today(): LocalDate = LocalDate.of(2026, 12, 20)
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeInsightsStore(
        var state: StoredInsightsState? = StoredInsightsState(),
        var saveResult: Boolean = true,
        var deleteResult: Boolean = true,
        var throwLinkageOnLoad: Boolean = false,
        var throwLinkageOnSave: Boolean = false,
        var throwLinkageOnDelete: Boolean = false,
    ) : InsightsStore {
        var saveCalls = 0
        var deleteCalls = 0

        override suspend fun load(): StoredInsightsState? {
            if (throwLinkageOnLoad) throw UnsatisfiedLinkError("simulated native failure")
            return state
        }

        override suspend fun save(state: StoredInsightsState): Boolean {
            saveCalls++
            if (throwLinkageOnSave) throw UnsatisfiedLinkError("simulated native failure")
            if (saveResult) this.state = state
            return saveResult
        }

        override suspend fun deleteAll(): Boolean {
            deleteCalls++
            if (throwLinkageOnDelete) throw UnsatisfiedLinkError("simulated native failure")
            if (deleteResult) state = StoredInsightsState()
            return deleteResult
        }
    }

    @Test
    fun addEditDeleteVersionAndResultsWithConfirmations() {
        val store = FakeInsightsStore()
        val vm = InsightsViewModel(store, fixedClock)

        assertTrue(vm.loaded)
        assertTrue(vm.versions.isEmpty())

        // Validation catches blank name
        vm.startAddVersion()
        vm.saveVersionDraft()
        assertEquals(VersionFormError.MISSING_NAME, vm.versionDraft?.error)

        // Valid version save
        vm.onVersionKindChange(StoredAssetKind.BIO)
        vm.onVersionLabelChange("Coffee and weekend hikes bio (TEST DATA)")
        vm.onVersionPlatformChange("Hinge")
        val firstPeriodId = vm.versionDraft!!.periods.single().id
        vm.onPeriodStartChange(firstPeriodId, "2026-11-01")
        vm.onPeriodEndChange(firstPeriodId, "2026-11-10")
        vm.onPeriodSourceChange(firstPeriodId, StoredProvenance.ACTUAL)
        vm.saveVersionDraft()

        assertNull(vm.versionDraft)
        assertEquals(1, vm.versions.size)
        val versionId = vm.versions.single().id
        assertEquals(10.0, vm.selectedSummary!!.liveDays, 1e-6)

        // Result validation rejects outside-live dates and empty counts
        vm.startAddResult(versionId)
        vm.onResultFromDateChange("2026-10-01")
        vm.onResultUntilDateChange("2026-10-05")
        vm.onResultCountChange(StoredMetric.MATCHES, "5")
        vm.saveResultDraft()
        assertEquals(ResultFormError.OUTSIDE_LIVE_DATES, vm.resultDraft?.error)

        vm.onResultFromDateChange("2026-11-01")
        vm.onResultUntilDateChange("2026-11-10")
        vm.onResultCountChange(StoredMetric.MATCHES, "")
        vm.saveResultDraft()
        assertEquals(ResultFormError.NO_COUNTS_ENTERED, vm.resultDraft?.error)

        // Save valid result including explicit zero
        vm.onResultSourceChange(StoredProvenance.USER_REPORTED)
        vm.onResultCountChange(StoredMetric.LIKES, "30")
        vm.onResultCountChange(StoredMetric.MATCHES, "12")
        vm.onResultCountChange(StoredMetric.DATES, "0")
        vm.onResultCountChange(StoredMetric.REPLIES, "18")
        vm.onResultCountChange(StoredMetric.MESSAGES_SENT, "36")
        vm.saveResultDraft()

        assertNull(vm.resultDraft)
        assertEquals(1, vm.results.size)
        val summary = vm.selectedSummary!!
        assertEquals(0.5, summary.replyRate!!.rate.value, 1e-6)
        assertNotNull(summary.replyRateInterval)

        // Edit result
        val resultId = vm.results.single().id
        vm.startEditResult(resultId)
        vm.onResultCountChange(StoredMetric.MATCHES, "14")
        vm.saveResultDraft()
        assertEquals(14L, vm.results.single().counts[StoredMetric.MATCHES])

        // Delete result requires confirmation
        vm.requestDeleteResult(resultId)
        assertTrue(vm.pendingDelete is PendingDelete.Result)
        vm.dismissPendingDelete()
        assertEquals(1, vm.results.size)

        vm.requestDeleteResult(resultId)
        vm.confirmPendingDelete()
        assertTrue(vm.results.isEmpty())

        // Delete version requires confirmation
        vm.requestDeleteVersion(versionId)
        assertTrue(vm.pendingDelete is PendingDelete.Version)
        vm.confirmPendingDelete()
        assertTrue(vm.versions.isEmpty())
    }

    @Test
    fun editVersionSavedPeriodRemovalRequiresConfirmation() {
        val existing = StoredVersion(
            id = "v1",
            kind = StoredAssetKind.PHOTO_SET,
            label = "Autumn coat set (TEST DATA)",
            platform = "Hinge",
            createdDate = "2026-11-01",
            livePeriods = listOf(
                StoredLivePeriod("p1", "2026-11-01", "2026-11-07"),
                StoredLivePeriod("p2", "2026-11-15", "2026-11-21"),
            ),
        )
        val store = FakeInsightsStore(state = StoredInsightsState(versions = listOf(existing)))
        val vm = InsightsViewModel(store, fixedClock)

        vm.startEditVersion("v1")
        vm.requestRemovePeriod("p2")
        assertTrue(vm.pendingDelete is PendingDelete.LivePeriod)
        assertEquals(2, vm.versions.single().livePeriods.size)

        vm.confirmPendingDelete()
        assertEquals(1, vm.versions.single().livePeriods.size)
        assertEquals("p1", vm.versions.single().livePeriods.single().id)
    }

    @Test
    fun compareTwoVersionsUpdatesWhenTargetChanges() {
        val vA = StoredVersion(
            id = "va",
            kind = StoredAssetKind.OPENER_STYLE,
            label = "Direct question opener (TEST DATA)",
            platform = "Hinge",
            createdDate = "2026-11-01",
            livePeriods = listOf(StoredLivePeriod("pa", "2026-11-01", "2026-11-10")),
        )
        val vB = StoredVersion(
            id = "vb",
            kind = StoredAssetKind.OPENER_STYLE,
            label = "Playful callback opener (TEST DATA)",
            platform = "Hinge",
            createdDate = "2026-11-11",
            livePeriods = listOf(StoredLivePeriod("pb", "2026-11-11", "2026-11-20")),
        )
        val entries = listOf(
            StoredResultEntry(
                id = "ra",
                versionId = "va",
                fromDate = "2026-11-01",
                untilDate = "2026-11-10",
                source = StoredProvenance.ACTUAL,
                counts = mapOf(
                    StoredMetric.MATCHES to 10L,
                    StoredMetric.REPLIES to 8L,
                    StoredMetric.MESSAGES_SENT to 40L,
                ),
            ),
            StoredResultEntry(
                id = "rb",
                versionId = "vb",
                fromDate = "2026-11-11",
                untilDate = "2026-11-20",
                source = StoredProvenance.ACTUAL,
                counts = mapOf(
                    StoredMetric.MATCHES to 35L,
                    StoredMetric.REPLIES to 28L,
                    StoredMetric.MESSAGES_SENT to 40L,
                ),
            ),
        )

        val vm = InsightsViewModel(FakeInsightsStore(StoredInsightsState(listOf(vA, vB), entries)), fixedClock)
        assertEquals(Verdict.BETTER, vm.comparisonSummary?.comparison?.verdict)

        vm.selectCompareTarget(ComparisonTarget.REPLY_RATE)
        assertEquals(Verdict.BETTER, vm.comparisonSummary?.comparison?.verdict)

        vm.selectCompareBaseline("vb")
        vm.selectCompareCandidate("va")
        assertEquals(Verdict.WORSE, vm.comparisonSummary?.comparison?.verdict)
    }

    @Test
    fun unreadableStoreBlocksWritesUntilDeleteAllConfirmed() {
        val store = FakeInsightsStore(state = null)
        val vm = InsightsViewModel(store, fixedClock)

        assertTrue(vm.storageUnreadable)
        vm.startAddVersion()
        assertNull(vm.versionDraft)
        assertEquals(0, store.saveCalls)

        vm.requestDeleteAll()
        assertEquals(PendingDelete.All, vm.pendingDelete)
        vm.confirmPendingDelete()

        assertFalse(vm.storageUnreadable)
        assertEquals(1, store.deleteCalls)
        assertEquals(InsightsNotice.DELETED_ALL, vm.notice)
    }

    @Test
    fun linkageErrorInStoreKeepsViewModelUsable() {
        val loadFailStore = FakeInsightsStore(throwLinkageOnLoad = true)
        val vm1 = InsightsViewModel(loadFailStore, fixedClock)
        assertTrue(vm1.loaded)
        assertTrue(vm1.storageUnreadable)

        val saveFailStore = FakeInsightsStore(throwLinkageOnSave = true)
        val vm2 = InsightsViewModel(saveFailStore, fixedClock)
        vm2.startAddVersion()
        vm2.onVersionLabelChange("Rooftop portrait (TEST DATA)")
        vm2.saveVersionDraft()
        assertEquals(InsightsNotice.SAVE_FAILED, vm2.notice)
        assertTrue(vm2.versions.isEmpty())
    }

    @Test
    fun toStringNeverLeaksPersonalVersionNamesOrApps() {
        val secretName = "Marlowe Harbor Bio Secret"
        val secretPlatform = "SecretAppName"
        val version = StoredVersion(
            id = "v-sec",
            kind = StoredAssetKind.BIO,
            label = secretName,
            platform = secretPlatform,
            createdDate = "2026-12-01",
            livePeriods = listOf(StoredLivePeriod("p1", "2026-12-01", "2026-12-10")),
        )
        val state = StoredInsightsState(versions = listOf(version))
        val vm = InsightsViewModel(FakeInsightsStore(state), fixedClock)
        vm.startEditVersion("v-sec")

        val outputs = listOf(
            version.toString(),
            state.toString(),
            vm.toString(),
            vm.versionDraft.toString(),
            vm.selectedSummary.toString(),
        )
        for (output in outputs) {
            assertFalse("Leaked version label in: $output", output.contains(secretName))
            assertFalse("Leaked platform in: $output", output.contains(secretPlatform))
        }
    }

    @Test
    fun replacingOnlySavedLivePeriodWithNewDraftPeriodWorksCleanly() {
        val original = StoredVersion(
            id = "v-one",
            kind = StoredAssetKind.BIO,
            label = "TEST DATA Original Bio",
            platform = "Hinge",
            createdDate = "2026-11-01",
            livePeriods = listOf(StoredLivePeriod("p-old", "2026-11-01", "2026-11-10")),
        )
        val store = FakeInsightsStore(state = StoredInsightsState(versions = listOf(original)))
        val vm = InsightsViewModel(store, fixedClock)

        vm.startEditVersion("v-one")
        vm.onVersionLabelChange("TEST DATA Updated Bio")
        vm.addDraftPeriod()
        assertEquals(2, vm.versionDraft!!.periods.size)
        val newPeriodId = vm.versionDraft!!.periods[1].id
        vm.onPeriodStartChange(newPeriodId, "2026-12-01")

        // Removing the single originally saved period when an unsaved replacement exists must update the draft directly.
        vm.requestRemovePeriod("p-old")
        assertNull("Should not open a doomed immediate-disk-delete dialog when only 1 saved period exists", vm.pendingDelete)
        assertEquals(listOf(newPeriodId), vm.versionDraft!!.periods.map { it.id })
        assertEquals("TEST DATA Updated Bio", vm.versionDraft!!.label)

        vm.saveVersionDraft()
        assertEquals(InsightsNotice.VERSION_SAVED, vm.notice)
        assertEquals(listOf("2026-12-01"), vm.versions.single().livePeriods.map { it.startDate })
    }
}
