package app.parlance.feature.insights

import app.parlance.core.insights.Advice
import app.parlance.core.insights.Metric
import app.parlance.core.insights.Provenance
import app.parlance.core.insights.Reason
import app.parlance.core.insights.Verdict
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [InsightsEngineBridge] verifying `:core:insights` rates, intervals, and verdicts. TEST DATA. */
class InsightsEngineBridgeTest {

    private val today = LocalDate.of(2026, 12, 20)

    private fun version(
        id: String,
        kind: StoredAssetKind = StoredAssetKind.PHOTO_SET,
        label: String = "Version $id (TEST DATA)",
        platform: String = "Hinge",
        createdDate: String = "2026-12-20",
        periods: List<StoredLivePeriod>,
    ) = StoredVersion(
        id = id,
        kind = kind,
        label = label,
        platform = platform,
        createdDate = createdDate,
        livePeriods = periods,
    )

    @Test
    fun backdatedLivePeriodCountsExactWholeDaysAndPreservesMixedSources() {
        val v = version(
            id = "v1",
            createdDate = "2026-12-20",
            periods = listOf(
                StoredLivePeriod("p1", "2026-11-01", "2026-11-10", StoredProvenance.ACTUAL),
            ),
        )
        val entries = listOf(
            StoredResultEntry(
                id = "r1",
                versionId = "v1",
                fromDate = "2026-11-01",
                untilDate = "2026-11-05",
                source = StoredProvenance.USER_REPORTED,
                counts = mapOf(
                    StoredMetric.MATCHES to 10L,
                    StoredMetric.DATES to 0L,
                ),
            ),
            StoredResultEntry(
                id = "r2",
                versionId = "v1",
                fromDate = "2026-11-06",
                untilDate = "2026-11-10",
                source = StoredProvenance.ESTIMATED,
                counts = mapOf(
                    StoredMetric.MATCHES to 5L,
                    StoredMetric.REPLIES to 20L,
                    StoredMetric.MESSAGES_SENT to 40L,
                ),
            ),
        )

        val summary = InsightsEngineBridge.summarizeVersion(v, entries, today)

        assertEquals(10.0, summary.liveDays, 1e-6)
        assertEquals(setOf(Provenance.ACTUAL), summary.exposureInputs)
        assertEquals(setOf("r1", "r2"), summary.countedEntryIds)

        val matches = summary.metricSummaries.first { it.metric == Metric.MATCHES }
        assertEquals(15L, matches.total.count)
        assertTrue(matches.total.mixed)
        assertEquals(setOf(Provenance.USER_REPORTED, Provenance.ESTIMATED), matches.total.sources)
        assertEquals(1.5, matches.perDay!!.value, 1e-6)
        assertEquals(
            setOf(Provenance.ACTUAL, Provenance.USER_REPORTED, Provenance.ESTIMATED),
            matches.perDay!!.inputs,
        )

        // Explicit zero is kept; unrecorded metrics stay absent.
        val dates = summary.metricSummaries.first { it.metric == Metric.DATES }
        assertEquals(0L, dates.total.count)
        assertEquals(0.0, dates.perDay!!.value, 1e-6)
        assertFalse(summary.metricSummaries.any { it.metric == Metric.LIKES })

        // Reply rate includes 95% Wilson interval from :core:insights.
        assertNotNull(summary.replyRate)
        assertNotNull(summary.replyRateInterval)
        assertEquals(0.5, summary.replyRate!!.rate.value, 1e-6)
        assertTrue(summary.replyRateInterval!!.lower < 0.5)
        assertTrue(summary.replyRateInterval!!.upper > 0.5)
        assertFalse(summary.repliesExceedSent)
    }

    @Test
    fun repliesHigherThanSentFlagsErrorInsteadOfCrashing() {
        val v = version(
            id = "v1",
            periods = listOf(StoredLivePeriod("p1", "2026-12-01", "2026-12-10")),
        )
        val entry = StoredResultEntry(
            id = "r1",
            versionId = "v1",
            fromDate = "2026-12-01",
            untilDate = "2026-12-10",
            counts = mapOf(StoredMetric.REPLIES to 12L, StoredMetric.MESSAGES_SENT to 10L),
        )
        val summary = InsightsEngineBridge.summarizeVersion(v, listOf(entry), today)
        assertNull(summary.replyRate)
        assertNull(summary.replyRateInterval)
        assertTrue(summary.repliesExceedSent)
    }

    @Test
    fun resultOutsideLiveDatesIsExcludedFromReport() {
        val v = version(
            id = "v1",
            periods = listOf(StoredLivePeriod("p1", "2026-12-10", "2026-12-19")),
        )
        val outside = StoredResultEntry(
            id = "r-out",
            versionId = "v1",
            fromDate = "2026-11-01",
            untilDate = "2026-11-05",
            counts = mapOf(StoredMetric.MATCHES to 8L),
        )
        val summary = InsightsEngineBridge.summarizeVersion(v, listOf(outside), today)
        assertTrue(summary.metricSummaries.isEmpty())
        assertFalse(summary.countedEntryIds.contains("r-out"))
    }

    @Test
    fun compareCoversBetterWorseNoClearDifferenceAndNotEnoughData() {
        val baseline = version(
            id = "a",
            periods = listOf(StoredLivePeriod("pa", "2026-11-01", "2026-11-10", StoredProvenance.ACTUAL)),
        )
        val candidate = version(
            id = "b",
            periods = listOf(StoredLivePeriod("pb", "2026-11-11", "2026-11-20", StoredProvenance.USER_REPORTED)),
        )

        // Better candidate (matches/day: 1.0 vs 4.0 over 10 days each, 50 total events)
        val betterResults = listOf(
            StoredResultEntry("ra", "a", "2026-11-01", "2026-11-10", StoredProvenance.USER_REPORTED, mapOf(StoredMetric.MATCHES to 10L)),
            StoredResultEntry("rb", "b", "2026-11-11", "2026-11-20", StoredProvenance.USER_REPORTED, mapOf(StoredMetric.MATCHES to 40L)),
        )
        val sumA = InsightsEngineBridge.summarizeVersion(baseline, betterResults, today)
        val sumB = InsightsEngineBridge.summarizeVersion(candidate, betterResults, today)

        val better = InsightsEngineBridge.compare(sumA, sumB, ComparisonTarget.MATCHES_PER_DAY).comparison
        assertEquals(Verdict.BETTER, better.verdict)
        assertEquals(Reason.HIGHER_RATE, better.reason)
        assertEquals(Advice.KEEP_CANDIDATE, better.advice)
        assertTrue(Provenance.ACTUAL in better.inputs)
        assertTrue(Provenance.USER_REPORTED in better.inputs)

        // Reversed order -> WORSE
        val worse = InsightsEngineBridge.compare(sumB, sumA, ComparisonTarget.MATCHES_PER_DAY).comparison
        assertEquals(Verdict.WORSE, worse.verdict)
        assertEquals(Reason.LOWER_RATE, worse.reason)
        assertEquals(Advice.KEEP_BASELINE, worse.advice)

        // Close counts -> NO_CLEAR_DIFFERENCE
        val closeResults = listOf(
            StoredResultEntry("ra2", "a", "2026-11-01", "2026-11-10", StoredProvenance.USER_REPORTED, mapOf(StoredMetric.MATCHES to 15L)),
            StoredResultEntry("rb2", "b", "2026-11-11", "2026-11-20", StoredProvenance.USER_REPORTED, mapOf(StoredMetric.MATCHES to 16L)),
        )
        val closeA = InsightsEngineBridge.summarizeVersion(baseline, closeResults, today)
        val closeB = InsightsEngineBridge.summarizeVersion(candidate, closeResults, today)
        val noClear = InsightsEngineBridge.compare(closeA, closeB, ComparisonTarget.MATCHES_PER_DAY).comparison
        assertEquals(Verdict.NO_CLEAR_DIFFERENCE, noClear.verdict)
        assertEquals(Advice.KEEP_MEASURING, noClear.advice)

        // Overlapping dates -> NOT_ENOUGH_DATA / OVERLAPPING_PERIODS
        val overlappingCandidate = candidate.copy(
            livePeriods = listOf(StoredLivePeriod("pb2", "2026-11-08", "2026-11-20")),
        )
        val overlap = InsightsEngineBridge.compare(
            sumA,
            InsightsEngineBridge.summarizeVersion(overlappingCandidate, betterResults, today),
            ComparisonTarget.MATCHES_PER_DAY,
        ).comparison
        assertEquals(Verdict.NOT_ENOUGH_DATA, overlap.verdict)
        assertEquals(Reason.OVERLAPPING_PERIODS, overlap.reason)
        assertEquals(Advice.CHECK_INPUTS, overlap.advice)

        // Different app -> NOT_ENOUGH_DATA / DIFFERENT_CONTEXTS
        val otherApp = candidate.copy(platform = "Bumble")
        val diffContext = InsightsEngineBridge.compare(
            sumA,
            InsightsEngineBridge.summarizeVersion(otherApp, betterResults, today),
            ComparisonTarget.MATCHES_PER_DAY,
        ).comparison
        assertEquals(Verdict.NOT_ENOUGH_DATA, diffContext.verdict)
        assertEquals(Reason.DIFFERENT_CONTEXTS, diffContext.reason)

        // Short exposure (< 7 days) -> NOT_ENOUGH_DATA / SHORT_EXPOSURE with additionalDays
        val shortCandidate = candidate.copy(
            livePeriods = listOf(StoredLivePeriod("pb3", "2026-11-11", "2026-11-14")),
        )
        val shortExp = InsightsEngineBridge.compare(
            sumA,
            InsightsEngineBridge.summarizeVersion(shortCandidate, betterResults, today),
            ComparisonTarget.MATCHES_PER_DAY,
        ).comparison
        assertEquals(Verdict.NOT_ENOUGH_DATA, shortExp.verdict)
        assertEquals(Reason.SHORT_EXPOSURE, shortExp.reason)
        assertEquals(3, shortExp.additionalDays)

        // Reply rate with < 30 sent -> NOT_ENOUGH_DATA / SMALL_SAMPLE with additionalTrials
        val smallReplyResults = listOf(
            StoredResultEntry("rra", "a", "2026-11-01", "2026-11-10", StoredProvenance.ACTUAL, mapOf(StoredMetric.REPLIES to 5L, StoredMetric.MESSAGES_SENT to 10L)),
            StoredResultEntry("rrb", "b", "2026-11-11", "2026-11-20", StoredProvenance.ACTUAL, mapOf(StoredMetric.REPLIES to 12L, StoredMetric.MESSAGES_SENT to 20L)),
        )
        val replyShort = InsightsEngineBridge.compare(
            InsightsEngineBridge.summarizeVersion(baseline, smallReplyResults, today),
            InsightsEngineBridge.summarizeVersion(candidate, smallReplyResults, today),
            ComparisonTarget.REPLY_RATE,
        ).comparison
        assertEquals(Verdict.NOT_ENOUGH_DATA, replyShort.verdict)
        assertEquals(Reason.SMALL_SAMPLE, replyShort.reason)
        assertEquals(20L, replyShort.additionalTrials)
    }
}
