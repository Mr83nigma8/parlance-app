package app.parlance.feature.makeover

import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.ProfileWriter
import app.parlance.core.gateway.ProfileWritingOutcome
import app.parlance.core.gateway.ProfileWritingRequest
import app.parlance.core.makeover.ReadinessStatus
import app.parlance.feature.makeover.di.MakeoverClock
import java.time.LocalDate
import java.util.Optional
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pure JVM tests for [MakeoverViewModel]. TEST DATA throughout. */
@OptIn(ExperimentalCoroutinesApi::class)
class MakeoverViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val clock = object : MakeoverClock {
        override fun today(): LocalDate = LocalDate.of(2026, 12, 24)
    }
    private val idleWriter = object : ProfileWriter {
        override suspend fun suggestProfileWording(request: ProfileWritingRequest): ProfileWritingOutcome =
            ProfileWritingOutcome.Failed(GeminiProblem.NoKey)
    }

    private fun makeVm(
        store: MakeoverStore = FakeMakeoverStore(),
        writer: ProfileWriter = idleWriter,
        photos: Optional<ProfilePhotos> = Optional.empty(),
    ) = MakeoverViewModel(store, clock, writer, photos)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeMakeoverStore(
        var state: StoredMakeoverState? = StoredMakeoverState(),
        var saveOk: Boolean = true,
        var throwLinkageOnLoad: Boolean = false,
        var throwLinkageOnSave: Boolean = false,
    ) : MakeoverStore {
        var saveCalls = 0
        var deleteAllCalls = 0

        override suspend fun load(): StoredMakeoverState? {
            if (throwLinkageOnLoad) throw UnsatisfiedLinkError("simulated native error")
            return state
        }

        override suspend fun save(state: StoredMakeoverState): Boolean {
            saveCalls++
            if (throwLinkageOnSave) throw UnsatisfiedLinkError("simulated native error")
            if (saveOk) this.state = state
            return saveOk
        }

        override suspend fun deleteAll(): Boolean {
            deleteAllCalls++
            state = StoredMakeoverState()
            return true
        }
    }

    /** SDC is where he meets most people (owner, 2026-12-28). */
    @Test
    fun aNewProfileIsForSdcAndOneHeStartedStaysAsItWas() {
        val fresh = makeVm(FakeMakeoverStore())
        assertEquals(MakeoverAppPreset.SDC, fresh.draft.appPreset)
        assertEquals("1000", fresh.bioLimitText)

        val started = StoredMakeoverDraft(bioText = "TEST Bakes on Sundays")
        val kept = makeVm(FakeMakeoverStore(StoredMakeoverState(draft = started)))
        assertEquals(MakeoverAppPreset.HINGE, kept.draft.appPreset)
        assertEquals("300", kept.bioLimitText)
    }

    @Test
    fun switchingAppsEditingLimitsSavingComparingAndDeletingSnapshotsWorks() {
        val store = FakeMakeoverStore()
        val vm = makeVm(store)
        assertTrue(vm.loaded)

        vm.selectAppPreset(MakeoverAppPreset.TINDER)
        assertEquals(500, vm.draft.bioLimit)
        vm.onBioLimitChange("250")
        assertEquals(250, vm.draft.bioLimit)

        vm.onBioTextChange("Looking for my partner in crime. No drama.")
        vm.addPrompt()
        val promptId = vm.draft.prompts.single().id
        vm.onPromptQuestionChange(promptId, "Simple pleasures")
        vm.onPromptAnswerChange(promptId, "Baking sourdough and Sunday hiking.")

        vm.onSnapshotLabelChange("Before edit (TEST DATA)")
        vm.saveSnapshot()
        assertEquals(1, vm.snapshots.size)
        val snapId = vm.snapshots.single().id
        assertEquals(MakeoverNotice.REPORT_SAVED, vm.notice)

        // Improve bio -> diff detects fixed cliché / negativity
        vm.onBioTextChange("Weekend trail hikes, espresso bars, and live jazz. Favorite coffee spot?")
        assertNotNull(vm.comparisonDiff)
        assertTrue(vm.comparisonDiff!!.resolved.isNotEmpty())

        // Delete one snapshot requires confirmation
        vm.requestDeleteSnapshot(snapId)
        assertTrue(vm.pendingDelete is PendingMakeoverDelete.Snapshot)
        vm.dismissPendingDelete()
        assertEquals(1, vm.snapshots.size)

        vm.requestDeleteSnapshot(snapId)
        vm.confirmPendingDelete()
        assertTrue(vm.snapshots.isEmpty())
    }

    @Test
    fun lineupSummaryScoresPhotosOnlyAfterTwoSlots() {
        val vm = makeVm()
        vm.addPhotoSlot()
        assertEquals(ReadinessStatus.NOT_ENOUGH_DATA, vm.evaluation.report.photos.status)

        vm.addPhotoSlot()
        assertEquals(ReadinessStatus.SCORED, vm.evaluation.report.photos.status)
    }

    @Test
    fun unreadableStoreAndLinkageErrorStayUsable() {
        val unreadable = FakeMakeoverStore(state = null)
        val vm1 = makeVm(unreadable)
        assertTrue(vm1.storageUnreadable)
        vm1.onBioTextChange("Hiking and coffee.")
        vm1.saveSnapshot()
        assertEquals(0, unreadable.saveCalls)

        vm1.requestDeleteAll()
        vm1.confirmPendingDelete()
        assertFalse(vm1.storageUnreadable)
        assertEquals(1, unreadable.deleteAllCalls)

        val brokenLoad = FakeMakeoverStore(throwLinkageOnLoad = true)
        val vm2 = makeVm(brokenLoad)
        assertTrue(vm2.loaded)
        assertTrue(vm2.storageUnreadable)

        val brokenSave = FakeMakeoverStore(throwLinkageOnSave = true)
        val vm3 = makeVm(brokenSave)
        vm3.onBioTextChange("Hiking and coffee.")
        vm3.saveSnapshot()
        assertEquals(MakeoverNotice.SAVE_FAILED, vm3.notice)
    }

    @Test
    fun toStringNeverLeaksPersonalBioPromptOrSnapshotLabels() {
        val secretBio = "SecretBioTextHarbor123"
        val secretPrompt = "SecretPromptAnswer456"
        val vm = makeVm()
        vm.onBioTextChange(secretBio)
        vm.addPrompt()
        vm.onPromptAnswerChange(vm.draft.prompts.single().id, secretPrompt)

        val strings = listOf(
            vm.toString(),
            vm.draft.toString(),
            vm.draft.prompts.single().toString(),
            vm.evaluation.toString(),
        )
        for (s in strings) {
            assertFalse("Leaked bio in: $s", s.contains(secretBio))
            assertFalse("Leaked prompt in: $s", s.contains(secretPrompt))
        }
    }
}
