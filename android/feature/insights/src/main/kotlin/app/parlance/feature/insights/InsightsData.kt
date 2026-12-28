package app.parlance.feature.insights

import app.parlance.core.insights.AssetKind
import app.parlance.core.insights.Metric
import app.parlance.core.insights.Period
import app.parlance.core.insights.Provenance
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import kotlinx.serialization.Serializable

/** Serializable mirror of [AssetKind] for encrypted on-device storage. */
@Serializable
internal enum class StoredAssetKind {
    PHOTO_SET,
    BIO,
    PROMPT_ANSWERS,
    OPENER_STYLE,
    ;

    fun toCore(): AssetKind = when (this) {
        PHOTO_SET -> AssetKind.PHOTO_SET
        BIO -> AssetKind.BIO
        PROMPT_ANSWERS -> AssetKind.PROMPT_ANSWERS
        OPENER_STYLE -> AssetKind.OPENER_STYLE
    }

    companion object {
        fun fromCore(kind: AssetKind): StoredAssetKind = when (kind) {
            AssetKind.PHOTO_SET -> PHOTO_SET
            AssetKind.BIO -> BIO
            AssetKind.PROMPT_ANSWERS -> PROMPT_ANSWERS
            AssetKind.OPENER_STYLE -> OPENER_STYLE
        }
    }
}

/** Serializable mirror of [Provenance] for encrypted on-device storage. */
@Serializable
internal enum class StoredProvenance {
    ACTUAL,
    USER_REPORTED,
    ESTIMATED,
    ;

    fun toCore(): Provenance = when (this) {
        ACTUAL -> Provenance.ACTUAL
        USER_REPORTED -> Provenance.USER_REPORTED
        ESTIMATED -> Provenance.ESTIMATED
    }

    companion object {
        fun fromCore(provenance: Provenance): StoredProvenance = when (provenance) {
            Provenance.ACTUAL -> ACTUAL
            Provenance.USER_REPORTED -> USER_REPORTED
            Provenance.ESTIMATED -> ESTIMATED
        }
    }
}

/** Serializable mirror of [Metric] for encrypted on-device storage. */
@Serializable
internal enum class StoredMetric {
    LIKES,
    MATCHES,
    CONVERSATIONS_STARTED,
    DATES,
    REPLIES,
    MESSAGES_SENT,
    ;

    fun toCore(): Metric = when (this) {
        LIKES -> Metric.LIKES
        MATCHES -> Metric.MATCHES
        CONVERSATIONS_STARTED -> Metric.CONVERSATIONS_STARTED
        DATES -> Metric.DATES
        REPLIES -> Metric.REPLIES
        MESSAGES_SENT -> Metric.MESSAGES_SENT
    }

    companion object {
        fun fromCore(metric: Metric): StoredMetric = when (metric) {
            Metric.LIKES -> LIKES
            Metric.MATCHES -> MATCHES
            Metric.CONVERSATIONS_STARTED -> CONVERSATIONS_STARTED
            Metric.DATES -> DATES
            Metric.REPLIES -> REPLIES
            Metric.MESSAGES_SENT -> MESSAGES_SENT
        }
    }
}

/**
 * One inclusive date span during which a version was live on its app.
 * [endDate] is null when the version is still live (measured through today).
 */
@Serializable
internal data class StoredLivePeriod(
    val id: String,
    val startDate: String,
    val endDate: String? = null,
    val source: StoredProvenance = StoredProvenance.USER_REPORTED,
) {
    override fun toString(): String = "StoredLivePeriod(source=$source, ongoing=${endDate == null})"
}

/**
 * A named version of a profile element (photo set, bio, prompt answers, or opener style)
 * on one dating app. [toString] omits the owner's label and platform name.
 */
@Serializable
internal data class StoredVersion(
    val id: String,
    val kind: StoredAssetKind,
    val label: String,
    val platform: String,
    val createdDate: String,
    val livePeriods: List<StoredLivePeriod> = emptyList(),
) {
    override fun toString(): String = "StoredVersion(kind=$kind, periods=${livePeriods.size})"
}

/**
 * A set of counts the owner typed in for one version over an inclusive date span.
 * Missing keys in [counts] mean "not recorded"; an explicit 0 is kept as 0L.
 */
@Serializable
internal data class StoredResultEntry(
    val id: String,
    val versionId: String,
    val fromDate: String,
    val untilDate: String,
    val source: StoredProvenance = StoredProvenance.USER_REPORTED,
    val counts: Map<StoredMetric, Long> = emptyMap(),
) {
    override fun toString(): String = "StoredResultEntry(source=$source, metrics=${counts.size})"
}

/** Root encrypted document persisted by [InsightsStore]. */
@Serializable
internal data class StoredInsightsState(
    val versions: List<StoredVersion> = emptyList(),
    val results: List<StoredResultEntry> = emptyList(),
) {
    override fun toString(): String =
        "StoredInsightsState(versions=${versions.size}, results=${results.size})"
}

/** Preset app chips shown in the version form; the owner can also type any other app name. */
internal object InsightsPlatforms {
    val presets: List<String> = listOf("SDC", "BLK", "Hinge", "Tinder", "Bumble")

    fun normalize(raw: String): String = raw.trim().replace(Regex("\\s+"), " ")
}

/** Date parsing and UTC whole-day [Period] helpers so each live day is exactly 24 hours. */
internal object InsightsDates {
    fun parse(raw: String): LocalDate? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            LocalDate.parse(trimmed)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun format(date: LocalDate): String = date.toString()

    fun startOfDayUtc(date: LocalDate): Instant =
        date.atStartOfDay(ZoneOffset.UTC).toInstant()

    /** Converts an inclusive date span [startDate]..[endDate] into a half-open UTC [Period]. */
    fun toPeriod(startDate: LocalDate, endDate: LocalDate): Period? {
        if (endDate.isBefore(startDate)) return null
        return Period(
            from = startOfDayUtc(startDate),
            until = startOfDayUtc(endDate.plusDays(1)),
        )
    }

    fun livePeriodToCore(stored: StoredLivePeriod, today: LocalDate): Period? {
        val start = parse(stored.startDate) ?: return null
        val end = if (stored.endDate.isNullOrBlank()) {
            if (today.isBefore(start)) start else today
        } else {
            parse(stored.endDate) ?: return null
        }
        return toPeriod(start, end)
    }

    /** Deterministic non-blank SHA-256 digest used for [app.parlance.core.insights.AssetVersion.contentHash]. */
    fun contentHashFor(version: StoredVersion): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${version.id}|${version.kind.name}|${version.platform}|${version.label}".encodeToByteArray())
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
    }
}
