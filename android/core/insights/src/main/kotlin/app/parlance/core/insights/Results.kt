package app.parlance.core.insights

import java.time.Duration
import java.time.Instant

enum class AssetKind { PHOTO_SET, BIO, PROMPT_ANSWERS, OPENER_STYLE }
enum class Provenance { ACTUAL, USER_REPORTED, ESTIMATED }
enum class Metric { LIKES, MATCHES, CONVERSATIONS_STARTED, DATES, REPLIES, MESSAGES_SENT }

class AssetVersion(
    val id: String,
    val kind: AssetKind,
    val createdAt: Instant,
    val label: String,
    val contentHash: String,
) {
    init {
        require(id.isNotBlank() && contentHash.isNotBlank())
    }

    override fun toString() = "AssetVersion($kind)"
}

/** Half-open interval of instants. A day of exposure is exactly 24 elapsed hours. */
data class Period(val from: Instant, val until: Instant) {
    init { require(from < until) }
    operator fun contains(time: Instant) = time >= from && time < until
    fun overlaps(other: Period) = from < other.until && other.from < until
}

class LivePeriod(val versionId: String, val platform: String, val period: Period, val source: Provenance)

class Observation(
    val versionId: String,
    val platform: String,
    val at: Instant,
    val metric: Metric,
    val count: Long,
    val source: Provenance,
) {
    init { require(count >= 0) }
}

/** A sum keeps every input source, even for an explicitly reported zero. */
data class Total(val count: Long, val sources: Set<Provenance>) {
    val mixed get() = sources.size > 1
    init { require(count >= 0 && sources.isNotEmpty()) }
}

/** Derived values are estimates. Their inputs may themselves be estimates. */
data class Estimate(val value: Double, val inputs: Set<Provenance>) {
    val source: Provenance = Provenance.ESTIMATED
}

class VersionReport internal constructor(
    val version: AssetVersion,
    val platform: String,
    val live: List<Period>,
    val totals: Map<Metric, Total>,
    val exposureInputs: Set<Provenance>,
) {
    val liveDays: Double = live.sumOf {
        val span = Duration.between(it.from, it.until)
        (span.seconds + span.nano / 1e9) / 86_400.0
    }

    val exposure = Estimate(liveDays, exposureInputs)

    /** A missing observation is unknown. Record an explicit zero when zero was measured. */
    fun perDay(metric: Metric): Estimate? {
        val total = totals[metric] ?: return null
        if (liveDays <= 0) return null
        return Estimate(total.count / liveDays, total.sources + exposureInputs)
    }

    /** Both counts must refer to the same cohort. */
    fun replyRate(): Proportion? {
        val replies = totals[Metric.REPLIES] ?: return null
        val sent = totals[Metric.MESSAGES_SENT] ?: return null
        if (sent.count == 0L || replies.count > sent.count) return null
        return Proportion(replies.count, sent.count, replies.sources + sent.sources)
    }
}

object Results {
    /** Supply one record per non-overlapping count or increment, never repeated cumulative snapshots. */
    fun report(
        version: AssetVersion,
        platform: String,
        window: Period,
        history: List<LivePeriod>,
        observations: List<Observation>,
    ): VersionReport {
        val live = mutableListOf<Period>()
        val periods = history.filter { it.versionId == version.id && it.platform == platform }
            .sortedBy { it.period.from }
        val exposureInputs = mutableSetOf<Provenance>()
        for (record in periods) {
            val period = record.period
            val start = maxOf(window.from, version.createdAt, period.from)
            val end = minOf(window.until, period.until)
            if (end <= start) continue
            exposureInputs += record.source
            val last = live.lastOrNull()
            if (last != null && start <= last.until) {
                live[live.lastIndex] = Period(last.from, maxOf(last.until, end))
            } else live += Period(start, end)
        }
        val totals = mutableMapOf<Metric, Total>()
        for (result in observations) {
            if (result.versionId != version.id || result.platform != platform) continue
            if (live.none { result.at in it }) continue
            val old = totals[result.metric]
            val count = Math.addExact(old?.count ?: 0L, result.count)
            totals[result.metric] = Total(count, old?.sources.orEmpty() + result.source)
        }
        return VersionReport(version, platform, live, totals, exposureInputs)
    }
}

enum class ReplyOutcome { WITHIN_24H, WITHIN_72H, NO_REPLY_WITHIN_72H, PENDING }
enum class Horizon(val hours: Long) { HOURS_24(24), HOURS_72(72) }

class MessageUse(
    val id: String,
    val styleId: String,
    val sentAt: Instant,
    val repliedAt: Instant?,
    val source: Provenance,
) {
    init {
        require(id.isNotBlank() && styleId.isNotBlank())
        require(repliedAt == null || repliedAt >= sentAt)
    }

    internal fun within(horizon: Horizon) =
        repliedAt != null && Duration.between(sentAt, repliedAt) <= Duration.ofHours(horizon.hours)

    fun outcome(asOf: Instant): ReplyOutcome {
        if (repliedAt != null && repliedAt <= asOf) {
            if (within(Horizon.HOURS_24)) return ReplyOutcome.WITHIN_24H
            if (within(Horizon.HOURS_72)) return ReplyOutcome.WITHIN_72H
        }
        return if (Duration.between(sentAt, asOf) >= Duration.ofHours(72)) ReplyOutcome.NO_REPLY_WITHIN_72H
        else ReplyOutcome.PENDING
    }
}

class StyleReport internal constructor(
    val styleId: String,
    val horizon: Horizon,
    val rate: Proportion?,
    val pending: Total,
)

object MessageResults {
    /** Wait for a complete observation window even for quick replies, to avoid selection bias. */
    fun byStyle(uses: List<MessageUse>, horizon: Horizon, asOf: Instant): List<StyleReport> {
        require(uses.distinctBy { it.id }.size == uses.size)
        return uses.filter { it.sentAt <= asOf }.groupBy { it.styleId }.map { (style, records) ->
            val observed = records.filter { Duration.between(it.sentAt, asOf) >= Duration.ofHours(horizon.hours) }
            val rate = if (observed.isEmpty()) null else Proportion(
                observed.count { it.within(horizon) }.toLong(),
                observed.size.toLong(),
                observed.map { it.source }.toSet(),
            )
            StyleReport(style, horizon, rate, Total((records.size - observed.size).toLong(), records.map { it.source }.toSet()))
        }
    }
}
