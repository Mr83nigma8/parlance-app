package app.parlance.core.makeover

import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. Opaque invented slots and numeric check summaries only. */
class MakeoverEngineTest {
    private val engine = MakeoverEngine()
    private val first = PhotoSlot("test-photo-a", setOf(PhotoCategory.PRIMARY), 90, true)
    private val second = PhotoSlot("test-photo-b", setOf(PhotoCategory.HOBBIES), 70, false)
    private val lineup = PhotoLineup(listOf(first, second))
    private val writing = WritingSummary(2, 90)
    private val missingLead = lineup.copy(slots = listOf(first.copy(clearSoloFace = false), second))
    private val duplicate = lineup.copy(slots = listOf(first, second.copy(inDuplicateGroup = true)))
    private val weak = lineup.copy(slots = listOf(first, second.copy(craftScore = 22)))
    private val emptyBio = WritingSummary(0, null)
    private val clean = engine.build(lineup, writing)
    private val troubled = PhotoLineup(
        listOf(first.copy(clearSoloFace = false), second.copy(craftScore = 10, inDuplicateGroup = true)),
        setOf(PhotoGap.SOCIAL, PhotoGap.WIDER_FRAMING),
    )
    private val noisy = WritingSummary(2, 52, tips = listOf(WritingTip(TipKind.ALL_CAPS), WritingTip(TipKind.CLICHE)))
    private val MakeoverReport.actions get() = priorities.map { it.action }

    @Test fun omittedSectionsReturnNoScores() {
        val report = engine.build()
        for (section in listOf(report.photos, report.writing, report.overall)) {
            assertEquals(ReadinessStatus.NOT_ENOUGH_DATA, section.status)
            assertNull(section.score)
        }
    }

    @Test fun omittedSectionsDoNotGenerateAdvice() {
        assertTrue(engine.build().priorities.isEmpty())
    }

    @Test fun emptyLineupSupportsAdviceOnly() {
        val result = engine.build(PhotoLineup(emptyList()))
        assertNull(result.photos.score)
        assertEquals(listOf(Action.CHOOSE_SOLO_LEAD), result.actions)
    }

    @Test fun onePhotoCannotEstablishLineupReadiness() {
        assertNull(engine.build(PhotoLineup(listOf(first))).photos.score)
    }

    @Test fun repeatingOnePhotoCannotMeetMinimum() {
        val report = engine.build(PhotoLineup(listOf(first, first)))
        assertNull(report.photos.score)
        assertEquals(listOf(Action.REPLACE_DUPLICATE), report.actions)
        assertEquals(1, report.priorities.single().slotIndex)
    }

    @Test fun emptyWritingSupportsAdviceOnly() {
        val result = engine.build(writing = emptyBio)
        assertNull(result.writing.score)
        assertEquals(listOf(Action.ADD_BIO), result.actions)
    }

    @Test fun missingSpecificityYieldsNoWritingScore() {
        val report = engine.build(lineup, writing.copy(specificity = null))
        assertNull(report.writing.score)
        assertNull(report.overall.score)
    }

    @Test fun promptsWithoutABioStillSuggestABio() {
        val report = engine.build(writing = writing.copy(hasBio = false))
        assertEquals(75, report.writing.score)
        assertEquals(listOf(Action.ADD_BIO), report.actions)
    }

    @Test fun overallRequiresBothSections() {
        assertNull(engine.build(lineup).overall.score)
        assertNull(engine.build(writing = writing).overall.score)
    }

    @Test fun unflaggedScoresUseMeasuredInputs() {
        assertEquals(80, clean.photos.score)
        assertEquals(90, clean.writing.score)
        assertEquals(85, clean.overall.score)
        assertTrue(clean.priorities.isEmpty())
    }

    @Test fun overallRoundsHalfUp() {
        assertEquals(86, engine.build(lineup, writing.copy(specificity = 91)).overall.score)
    }

    @Test fun scoresCanReachOneHundred() {
        val perfect = PhotoLineup(listOf(first.copy(craftScore = 100), second.copy(craftScore = 100)))
        assertEquals(100, engine.build(perfect, WritingSummary(1, 100)).overall.score)
    }

    @Test fun zeroIsARealScore() {
        val zeros = PhotoLineup(listOf(first.copy(craftScore = 0), second.copy(craftScore = 0)))
        val report = engine.build(zeros, writing.copy(specificity = 0))
        assertEquals(0, report.overall.score)
        assertEquals(ReadinessStatus.SCORED, report.overall.status)
    }

    @Test fun manyPenaltiesNeverMakeScoresNegative() {
        val severe = WritingSummary(1, 10, tips = TipKind.entries.map { WritingTip(it, TipSeverity.CAUTION) })
        val dim = PhotoLineup(listOf(first.copy(craftScore = 1, clearSoloFace = false),
            second.copy(craftScore = 1, inDuplicateGroup = true)), PhotoGap.entries.toSet())
        assertEquals(0, engine.build(dim, severe).overall.score)
    }

    @Test fun leadIsTheFirstSlot() {
        val reversed = PhotoLineup(listOf(second, first))
        val report = engine.build(reversed)
        assertEquals(65, report.photos.score)
        assertEquals(Action.CHOOSE_SOLO_LEAD, report.actions.first())
    }

    @Test fun duplicatePointsToSpecificSlot() {
        val result = engine.build(duplicate)
        val priority = result.priorities.single()
        assertEquals(Action.REPLACE_DUPLICATE, priority.action)
        assertEquals(second.photoId, priority.photoId)
        assertEquals(1, priority.slotIndex)
        assertEquals(70, result.photos.score)
    }

    @Test fun lowCraftUsesPlannerThreshold() {
        val borderline = PhotoLineup(listOf(first, second.copy(craftScore = 35)))
        assertTrue(engine.build(borderline).actions.isEmpty())
        assertEquals(Action.IMPROVE_CLARITY, engine.build(weak).actions.single())
    }

    @Test fun noDoublePenaltyForLowCraft() {
        assertEquals(56, engine.build(weak).photos.score)
    }

    @Test fun suppliedMissingCategoryReducesPhotoReadiness() {
        val result = engine.build(lineup.copy(missing = setOf(PhotoGap.SOCIAL)))
        assertEquals(75, result.photos.score)
        assertEquals(PhotoGap.SOCIAL, result.priorities.single().gap)
        assertEquals(PhotoGap.SOCIAL.tip, result.priorities.single().tip)
    }

    @Test fun presentCategoriesOverrideStaleMissingFlags() {
        val result = engine.build(lineup.copy(missing = setOf(PhotoGap.LIFESTYLE_VARIETY)))
        assertTrue(result.actions.isEmpty())
        assertEquals(clean.photos, result.photos)
    }

    @Test fun allFoundationIssuesOutrankVarietyAndPolish() {
        val report = MakeoverEngine(5).build(troubled, noisy)
        assertEquals(listOf(Action.CHOOSE_SOLO_LEAD, Action.REPLACE_DUPLICATE, Action.IMPROVE_CLARITY),
            report.actions.take(3))
        assertTrue(report.priorities.drop(3).all { it.action.tier == Tier.VARIETY_AND_CLARITY })
    }

    @Test fun emptyBioIsAheadOfDuplicateAndBlur() {
        val report = MakeoverEngine(5).build(troubled, emptyBio)
        assertEquals(listOf(Action.CHOOSE_SOLO_LEAD, Action.ADD_BIO, Action.REPLACE_DUPLICATE,
            Action.IMPROVE_CLARITY), report.actions.take(4))
    }

    @Test fun vagueOrClicheComesBeforePolish() {
        val report = engine.build(writing = noisy.copy(tooShort = true))
        assertEquals(listOf(Action.REPLACE_CLICHE, Action.ADD_DETAIL, Action.MIX_CASE), report.actions)
    }

    @Test fun lowSpecificitySuggestsAConcreteExample() {
        assertEquals(Action.ADD_DETAIL, engine.build(writing = WritingSummary(1, 49)).actions.single())
        assertTrue(engine.build(writing = WritingSummary(1, 50)).actions.isEmpty())
    }

    @Test fun repeatedTipsAndLengthFlagsCollapse() {
        val summary = writing.copy(tooShort = true, tips = listOf(
            WritingTip(TipKind.VAGUE), WritingTip(TipKind.GENERIC_LIST), WritingTip(TipKind.VAGUE),
        ))
        val report = engine.build(writing = summary)
        assertEquals(listOf(Action.ADD_DETAIL), report.actions)
        assertEquals(85, report.writing.score)
    }

    @Test fun strongestSeverityWinsRegardlessOfOrder() {
        val tips = listOf(WritingTip(TipKind.CLICHE), WritingTip(TipKind.CLICHE, TipSeverity.CAUTION))
        val result = engine.build(writing = writing.copy(tips = tips))
        assertEquals(80, result.writing.score)
        assertEquals(result.toJson(), engine.build(writing = writing.copy(tips = tips.reversed())).toJson())
    }

    @Test fun overLimitAndTipCountOnce() {
        val result = engine.build(writing = writing.copy(overLimit = true, tips = listOf(WritingTip(TipKind.OVER_LIMIT))))
        assertEquals(listOf(Action.TRIM_TO_LIMIT), result.actions)
        assertEquals(80, result.writing.score)
    }

    @Test fun everythingIsCraftOrClarityAdvice() {
        val forbidden = Regex("""\b(attractive|ugly|worth|body|age|hotter|weight|beautiful|unattractive)\b""",
            RegexOption.IGNORE_CASE)
        for (tip in Action.entries.map { it.tip } + PhotoGap.entries.map { it.tip }) {
            assertTrue(tip.isNotBlank())
            assertFalse(forbidden.containsMatchIn(tip))
        }
    }

    @Test fun defaultCapIsThree() {
        assertEquals(3, engine.build(troubled, noisy).priorities.size)
    }

    @Test fun fiveIsSupported() {
        assertEquals(5, MakeoverEngine(5).build(troubled, noisy).priorities.size)
    }

    @Test fun onePriorityDoesNotChangeReadiness() {
        val small = MakeoverEngine(1).build(troubled, noisy)
        assertEquals(1, small.priorities.size)
        assertEquals(engine.build(troubled, noisy).overall, small.overall)
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroCapRejected() { MakeoverEngine(0) }

    @Test(expected = IllegalArgumentException::class)
    fun capAboveFiveRejected() { MakeoverEngine(6) }

    @Test(expected = IllegalArgumentException::class)
    fun outOfRangeScoreRejected() { first.copy(craftScore = 101) }

    @Test(expected = IllegalArgumentException::class)
    fun negativeSpecificityRejected() { WritingSummary(2, -1) }

    @Test(expected = IllegalArgumentException::class)
    fun negativeEntryCountRejected() { WritingSummary(-1, 40) }

    @Test(expected = IllegalArgumentException::class)
    fun invalidRateRejected() { VersionComparison(Metric.MATCH_RATE, Double.NaN, 0.2, true) }

    @Test fun insufficientEvidenceSuppressesRateChange() {
        val comparison = VersionComparison(Metric.REPLY_RATE, 0.1, 0.8, false)
        val report = engine.build(lineup, writing, comparison)
        val change = checkNotNull(report.rateChange)
        assertNull(change.percentagePoints)
        assertEquals(ReadinessStatus.NOT_ENOUGH_DATA, change.status)
        assertEquals(clean.overall, report.overall)
    }

    @Test fun measuredRateIsInPercentagePoints() {
        val comparison = VersionComparison(Metric.REPLY_RATE, 0.2, 0.3, true)
        val change = engine.build(comparison = comparison).rateChange!!
        assertEquals(Metric.REPLY_RATE, change.metric)
        assertEquals(10.0, change.percentagePoints!!, 0.001)
    }

    @Test fun lowerMatchRateDoesNotReduceCraftScoreOrGenerateTips() {
        val comparison = VersionComparison(Metric.MATCH_RATE, 0.8, 0.25, true)
        val report = engine.build(lineup, writing, comparison)
        assertEquals(-55.0, report.rateChange!!.percentagePoints!!, 0.001)
        assertEquals(clean.overall, report.overall)
        assertTrue(report.priorities.isEmpty())
    }

    @Test fun ratesAloneCannotGenerateReadiness() {
        val report = engine.build(comparison = VersionComparison(Metric.REPLY_RATE, 0.0, 1.0, true))
        assertNull(report.overall.score)
        assertTrue(report.priorities.isEmpty())
    }

    @Test fun diffReportsResolvedIntroducedAndRemaining() {
        val before = engine.build(missingLead, noisy)
        val after = engine.build(weak, noisy)
        val diff = before.compareToNewer(after)
        assertEquals(listOf(Action.CHOOSE_SOLO_LEAD), diff.resolved.map { it.action })
        assertEquals(listOf(Action.IMPROVE_CLARITY), diff.introduced.map { it.action })
        assertEquals(listOf(Action.REPLACE_CLICHE, Action.MIX_CASE), diff.remaining.map { it.action })
    }

    @Test fun changeBelowCapCannotMasqueradeAsResolution() {
        val before = MakeoverEngine(1).build(lineup, noisy)
        val after = MakeoverEngine(1).build(troubled, noisy)
        val diff = before.compareToNewer(after)
        assertTrue(diff.resolved.isEmpty())
        assertEquals(2, diff.remaining.size)
        assertTrue(diff.introduced.isNotEmpty())
    }

    @Test fun movingSamePhotoPreservesItsIssue() {
        val before = engine.build(weak)
        val after = engine.build(PhotoLineup(weak.slots.reversed()))
        val diff = before.compareToNewer(after)
        assertEquals(0, diff.remaining.single().slotIndex)
        assertTrue(diff.resolved.isEmpty())
    }

    @Test fun replacingWeakPhotoChangesIssueIdentity() {
        val replacement = weak.slots.last().copy(photoId = "test-photo-c")
        val diff = engine.build(weak).compareToNewer(engine.build(PhotoLineup(listOf(first, replacement))))
        assertEquals(1, diff.resolved.size)
        assertEquals(1, diff.introduced.size)
        assertTrue(diff.remaining.isEmpty())
    }

    @Test fun differentVarietyGapsStayDistinct() {
        val before = engine.build(lineup.copy(missing = setOf(PhotoGap.SOCIAL)))
        val after = engine.build(lineup.copy(missing = setOf(PhotoGap.WIDER_FRAMING)))
        val diff = before.compareToNewer(after)
        assertEquals(PhotoGap.SOCIAL, diff.resolved.single().gap)
        assertEquals(PhotoGap.WIDER_FRAMING, diff.introduced.single().gap)
    }

    @Test fun unavailableSectionIsNotReportedAsFixed() {
        val diff = engine.build(weak, noisy).compareToNewer(engine.build())
        assertEquals(3, diff.notReassessed.size)
        assertTrue(diff.resolved.isEmpty())
        assertNull(diff.photoDelta)
        assertNull(diff.writingDelta)
        assertNull(diff.overallDelta)
    }

    @Test fun positiveScoreDeltasUseNewMinusOld() {
        val diff = engine.build(duplicate, writing.copy(overLimit = true)).compareToNewer(clean)
        assertEquals(10, diff.photoDelta)
        assertEquals(10, diff.writingDelta)
        assertEquals(10, diff.overallDelta)
    }

    @Test fun negativeScoreDeltasArePreserved() {
        val diff = clean.compareToNewer(engine.build(weak, writing))
        assertEquals(-24, diff.photoDelta)
        assertEquals(0, diff.writingDelta)
        assertEquals(-12, diff.overallDelta)
    }

    @Test fun jsonRoundTripPreservesFullSnapshotNotJustTopThree() {
        val before = engine.build(troubled, noisy, VersionComparison(Metric.MATCH_RATE, 0.2, 0.5, true))
        val restored = MakeoverReport.fromJson(before.toJson())!!
        assertEquals(1, restored.schemaVersion)
        assertEquals(before.toJson(), restored.toJson())
        assertEquals(before.priorities, restored.priorities)
        assertEquals(before.compareToNewer(clean), restored.compareToNewer(clean))
        assertTrue(restored.compareToNewer(clean).resolved.size > 3)
    }

    @Test fun missingDataRoundTrips() {
        val blank = engine.build()
        assertEquals(blank.toJson(), MakeoverReport.fromJson(blank.toJson())!!.toJson())
    }

    @Test fun futureJsonVersionRejected() {
        assertNull(MakeoverReport.fromJson(clean.toJson().replace("\"schemaVersion\":1", "\"schemaVersion\":2")))
    }

    @Test fun missingJsonVersionRejected() {
        assertNull(MakeoverReport.fromJson(clean.toJson().replace("\"schemaVersion\":1,", "")))
    }

    @Test fun malformedJsonRejected() {
        assertNull(MakeoverReport.fromJson("not a report"))
    }

    @Test fun invalidScoreRejectedOnLoad() {
        assertNull(MakeoverReport.fromJson(clean.toJson().replace("\"score\":80", "\"score\":133")))
    }

    @Test fun inconsistentOverallRejectedOnLoad() {
        assertNull(MakeoverReport.fromJson(clean.toJson().replace("\"score\":85", "\"score\":89")))
    }

    @Test fun inputSetOrderCannotAffectOutput() {
        val reversed = troubled.copy(missing = troubled.missing.reversed().toSet())
        assertEquals(engine.build(troubled, noisy).toJson(),
            engine.build(reversed, noisy.copy(tips = noisy.tips.reversed())).toJson())
    }

    @Test fun reportDebugStringsNeverContainOpaquePhotoIds() {
        val report = engine.build(troubled, noisy)
        val items = listOf(first, troubled, report, report.priorities, noisy, report.compareToNewer(clean))
        for (item in items) assertFalse(item.toString().contains("test-photo"))
    }
}
