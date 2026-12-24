package app.parlance.feature.insights

import app.parlance.core.insights.AssetVersion
import app.parlance.core.insights.Comparison
import app.parlance.core.insights.Comparisons
import app.parlance.core.insights.Estimate
import app.parlance.core.insights.Interval
import app.parlance.core.insights.LivePeriod
import app.parlance.core.insights.Metric
import app.parlance.core.insights.Observation
import app.parlance.core.insights.Period
import app.parlance.core.insights.Proportion
import app.parlance.core.insights.Provenance
import app.parlance.core.insights.Results
import app.parlance.core.insights.Total
import app.parlance.core.insights.VersionReport
import java.time.LocalDate

/** One metric row inside a [VersionSummary], preserving total, rate per day, and sources. */
internal data class MetricSummary(
    val metric: Metric,
    val total: Total,
    val perDay: Estimate?,
) {
    override fun toString(): String =
        "MetricSummary(metric=$metric, count=${total.count}, sources=${total.sources})"
}

/** Computed report for one [StoredVersion], produced directly by `:core:insights`. */
internal data class VersionSummary(
    val version: StoredVersion,
    val report: VersionReport,
    val metricSummaries: List<MetricSummary>,
    val replyRate: Proportion?,
    val replyRateInterval: Interval?,
    val repliesExceedSent: Boolean,
    val allSources: Set<Provenance>,
    val countedEntryIds: Set<String>,
) {
    val liveDays: Double get() = report.liveDays
    val exposureInputs: Set<Provenance> get() = report.exposureInputs

    override fun toString(): String =
        "VersionSummary(kind=${version.kind}, liveDays=$liveDays, metrics=${metricSummaries.size})"
}

/** What to compare between two versions. */
internal enum class ComparisonTarget {
    REPLY_RATE,
    MATCHES_PER_DAY,
    LIKES_PER_DAY,
    CONVERSATIONS_PER_DAY,
    DATES_PER_DAY,
    REPLIES_PER_DAY,
    MESSAGES_PER_DAY,
    ;

    fun perDayMetric(): Metric? = when (this) {
        REPLY_RATE -> null
        MATCHES_PER_DAY -> Metric.MATCHES
        LIKES_PER_DAY -> Metric.LIKES
        CONVERSATIONS_PER_DAY -> Metric.CONVERSATIONS_STARTED
        DATES_PER_DAY -> Metric.DATES
        REPLIES_PER_DAY -> Metric.REPLIES
        MESSAGES_PER_DAY -> Metric.MESSAGES_SENT
    }
}

/** Result of comparing a candidate version against a baseline version with [Comparisons]. */
internal data class ComparisonSummary(
    val baselineId: String,
    val candidateId: String,
    val target: ComparisonTarget,
    val comparison: Comparison,
) {
    override fun toString(): String =
        "ComparisonSummary(target=$target, verdict=${comparison.verdict}, reason=${comparison.reason})"
}

/**
 * Pure bridge from stored X Insights records into `:core:insights`'s [Results] and [Comparisons].
 * All rate math, Wilson intervals, and verdicts come directly from `:core:insights`.
 */
internal object InsightsEngineBridge {

    private val comparisons = Comparisons()

    private val metricDisplayOrder: List<Metric> = listOf(
        Metric.LIKES,
        Metric.MATCHES,
        Metric.CONVERSATIONS_STARTED,
        Metric.DATES,
        Metric.REPLIES,
        Metric.MESSAGES_SENT,
    )

    fun summarizeVersion(
        version: StoredVersion,
        allResults: List<StoredResultEntry>,
        today: LocalDate,
    ): VersionSummary {
        val platform = InsightsPlatforms.normalize(version.platform)
        val corePeriods = version.livePeriods.mapNotNull { stored ->
            val period = InsightsDates.livePeriodToCore(stored, today) ?: return@mapNotNull null
            LivePeriod(
                versionId = version.id,
                platform = platform,
                period = period,
                source = stored.source.toCore(),
            )
        }

        val createdLocal = InsightsDates.parse(version.createdDate) ?: today
        val createdInstant = InsightsDates.startOfDayUtc(createdLocal)
        val earliestLiveFrom = corePeriods.minOfOrNull { it.period.from }
        val latestLiveUntil = corePeriods.maxOfOrNull { it.period.until }

        // Keep AssetVersion.createdAt no later than the earliest recorded live date so backdated
        // profile versions are never silently clipped by Results.report.
        val effectiveCreatedAt = if (earliestLiveFrom != null && earliestLiveFrom.isBefore(createdInstant)) {
            earliestLiveFrom
        } else {
            createdInstant
        }

        val window = if (earliestLiveFrom != null && latestLiveUntil != null) {
            Period(earliestLiveFrom, latestLiveUntil)
        } else {
            Period(
                from = InsightsDates.startOfDayUtc(today),
                until = InsightsDates.startOfDayUtc(today.plusDays(1)),
            )
        }

        val assetVersion = AssetVersion(
            id = version.id,
            kind = version.kind.toCore(),
            createdAt = effectiveCreatedAt,
            label = version.label.trim(),
            contentHash = InsightsDates.contentHashFor(version),
        )

        val versionResults = allResults.filter { it.versionId == version.id }
        val countedIds = mutableSetOf<String>()
        val observations = mutableListOf<Observation>()

        for (entry in versionResults) {
            val fromDate = InsightsDates.parse(entry.fromDate) ?: continue
            val untilDate = InsightsDates.parse(entry.untilDate) ?: continue
            val entryPeriod = InsightsDates.toPeriod(fromDate, untilDate) ?: continue

            val matchedInstant = anchorInstantInLivePeriods(entryPeriod, corePeriods)
            val observationInstant = matchedInstant ?: entryPeriod.from
            if (matchedInstant != null && entry.counts.isNotEmpty()) {
                countedIds += entry.id
            }

            val provenance = entry.source.toCore()
            for ((storedMetric, count) in entry.counts) {
                if (count < 0L) continue
                observations += Observation(
                    versionId = version.id,
                    platform = platform,
                    at = observationInstant,
                    metric = storedMetric.toCore(),
                    count = count,
                    source = provenance,
                )
            }
        }

        val report = Results.report(
            version = assetVersion,
            platform = platform,
            window = window,
            history = corePeriods,
            observations = observations,
        )

        val metricSummaries = metricDisplayOrder.mapNotNull { metric ->
            val total = report.totals[metric] ?: return@mapNotNull null
            MetricSummary(
                metric = metric,
                total = total,
                perDay = report.perDay(metric),
            )
        }

        val replyRate = report.replyRate()
        val replyInterval = replyRate?.wilson()
        val repliesTotal = report.totals[Metric.REPLIES]?.count
        val sentTotal = report.totals[Metric.MESSAGES_SENT]?.count
        val repliesExceedSent = repliesTotal != null && sentTotal != null && repliesTotal > sentTotal

        val allSources = buildSet {
            addAll(report.exposureInputs)
            for (summary in metricSummaries) {
                addAll(summary.total.sources)
            }
        }

        return VersionSummary(
            version = version,
            report = report,
            metricSummaries = metricSummaries,
            replyRate = replyRate,
            replyRateInterval = replyInterval,
            repliesExceedSent = repliesExceedSent,
            allSources = allSources,
            countedEntryIds = countedIds,
        )
    }

    fun compare(
        baseline: VersionSummary,
        candidate: VersionSummary,
        target: ComparisonTarget,
    ): ComparisonSummary {
        val result = when (val metric = target.perDayMetric()) {
            null -> comparisons.replies(baseline.report, candidate.report)
            else -> comparisons.perDay(baseline.report, candidate.report, metric)
        }
        return ComparisonSummary(
            baselineId = baseline.version.id,
            candidateId = candidate.version.id,
            target = target,
            comparison = result,
        )
    }

    /**
     * Checks whether [entryPeriod] overlaps any of [version]'s live periods on [today].
     * Used for inline validation before saving a result entry.
     */
    fun overlapsAnyLivePeriod(
        version: StoredVersion,
        entryFrom: LocalDate,
        entryUntil: LocalDate,
        today: LocalDate,
    ): Boolean {
        val entryPeriod = InsightsDates.toPeriod(entryFrom, entryUntil) ?: return false
        return version.livePeriods.any { stored ->
            val live = InsightsDates.livePeriodToCore(stored, today) ?: return@any false
            live.overlaps(entryPeriod)
        }
    }

    /**
     * Picks an instant inside both [entryPeriod] and one of [corePeriods] if they overlap,
     * so `:core:insights`'s `Results.report` counts observations for that period.
     */
    private fun anchorInstantInLivePeriods(
        entryPeriod: Period,
        corePeriods: List<LivePeriod>,
    ): java.time.Instant? {
        if (corePeriods.any { entryPeriod.from in it.period }) {
            return entryPeriod.from
        }
        for (live in corePeriods) {
            if (!live.period.overlaps(entryPeriod)) continue
            val start = maxOf(entryPeriod.from, live.period.from)
            val end = minOf(entryPeriod.until, live.period.until)
            if (start < end) return start
        }
        return null
    }
}
