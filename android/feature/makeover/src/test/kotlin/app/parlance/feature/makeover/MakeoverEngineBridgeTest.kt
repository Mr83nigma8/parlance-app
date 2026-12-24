package app.parlance.feature.makeover

import app.parlance.core.biocheck.TipKind
import app.parlance.core.makeover.Action
import app.parlance.core.makeover.ReadinessStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [MakeoverEngineBridge] checking `:core:biocheck` + `:core:makeover` mapping. TEST DATA. */
class MakeoverEngineBridgeTest {

    @Test
    fun emptyDraftProducesNotEnoughDataAcrossAllSections() {
        val eval = MakeoverEngineBridge.evaluate(StoredMakeoverDraft())
        assertFalse(eval.hasAnyInput)
        assertEquals(ReadinessStatus.NOT_ENOUGH_DATA, eval.report.photos.status)
        assertEquals(ReadinessStatus.NOT_ENOUGH_DATA, eval.report.writing.status)
        assertEquals(ReadinessStatus.NOT_ENOUGH_DATA, eval.report.overall.status)
        assertTrue(eval.report.priorities.isEmpty())
    }

    @Test
    fun bioOnlyScoresWritingWhileKeepingPhotosNotEnoughData() {
        val draft = StoredMakeoverDraft(
            bioText = "Looking for my partner in crime. No drama. Reach me at demo@example.com",
            bioLimit = 300,
        )
        val eval = MakeoverEngineBridge.evaluate(draft)
        assertTrue(eval.hasAnyInput)
        assertNotNull(eval.bioReport)
        val kinds = eval.bioReport!!.tips.map { it.kind }.toSet()
        assertTrue(TipKind.CLICHE in kinds)
        assertTrue(TipKind.NEGATIVITY in kinds)
        assertTrue(TipKind.CONTACT in kinds)

        assertEquals(ReadinessStatus.NOT_ENOUGH_DATA, eval.report.photos.status)
        assertEquals(ReadinessStatus.SCORED, eval.report.writing.status)
        assertEquals(ReadinessStatus.NOT_ENOUGH_DATA, eval.report.overall.status)
        assertEquals(Action.REMOVE_CONTACT_DETAILS, eval.report.priorities.first().action)
    }

    @Test
    fun photosAndWritingScoreOverallAndCompareDiffDetectsFixes() {
        val beforeDraft = StoredMakeoverDraft(
            bioText = "Looking for my partner in crime. No drama.",
            photoSlots = listOf(
                StoredPhotoSlot("p1", clearSoloFace = false, categories = setOf(StoredPhotoCategory.PRIMARY)),
                StoredPhotoSlot("p2", clearSoloFace = false, categories = setOf(StoredPhotoCategory.TRAVEL)),
            ),
        )
        val beforeEval = MakeoverEngineBridge.evaluate(beforeDraft)
        assertEquals(ReadinessStatus.SCORED, beforeEval.report.photos.status)
        assertEquals(ReadinessStatus.SCORED, beforeEval.report.writing.status)
        assertEquals(ReadinessStatus.SCORED, beforeEval.report.overall.status)

        val snapshot = SavedMakeoverSnapshot(
            id = "s1",
            label = "Earlier (TEST DATA)",
            savedDate = "2026-12-20",
            appName = "Hinge",
            reportJson = beforeEval.report.toJson(),
        )

        val afterDraft = StoredMakeoverDraft(
            bioText = "Saturday morning trail hikes, sourdough baking, and jazz concerts. What is your go-to coffee spot?",
            photoSlots = listOf(
                StoredPhotoSlot("p1", clearSoloFace = true, categories = setOf(StoredPhotoCategory.PRIMARY, StoredPhotoCategory.EVERYDAY)),
                StoredPhotoSlot("p2", clearSoloFace = true, categories = setOf(StoredPhotoCategory.FULL_BODY, StoredPhotoCategory.OUTDOORS, StoredPhotoCategory.SOCIAL)),
            ),
        )
        val afterEval = MakeoverEngineBridge.evaluate(afterDraft)
        val diff = MakeoverEngineBridge.compareSnapshotToCurrent(snapshot, afterEval.report)
        assertNotNull(diff)
        assertTrue(diff!!.resolved.any { it.action == Action.CHOOSE_SOLO_LEAD })
        assertTrue(diff.resolved.any { it.action == Action.REPLACE_CLICHE })
        assertTrue((diff.overallDelta ?: 0) > 0)
    }

    @Test
    fun malformedSnapshotJsonReturnsNullDiffSafely() {
        val bad = SavedMakeoverSnapshot("bad", "Bad", "2026-12-20", "Hinge", "{not valid json}")
        val current = MakeoverEngineBridge.evaluate(StoredMakeoverDraft(bioText = "Hiking and coffee.")).report
        assertNull(MakeoverEngineBridge.compareSnapshotToCurrent(bad, current))
    }
}
