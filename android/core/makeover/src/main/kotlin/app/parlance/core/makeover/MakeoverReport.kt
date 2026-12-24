package app.parlance.core.makeover

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ReadinessStatus { SCORED, NOT_ENOUGH_DATA }

@Serializable
data class Readiness(val score: Int?) {
    init { require(score == null || score in 0..100) }
    val status: ReadinessStatus get() =
        if (score == null) ReadinessStatus.NOT_ENOUGH_DATA else ReadinessStatus.SCORED
}

@Serializable
enum class Metric { REPLY_RATE, MATCH_RATE }

/** A descriptive change in percentage points, without a causal claim. */
@Serializable
data class RateChange(val metric: Metric, val percentagePoints: Double?) {
    init { require(percentagePoints == null || percentagePoints in -100.0..100.0) }
    val status: ReadinessStatus get() =
        if (percentagePoints == null) ReadinessStatus.NOT_ENOUGH_DATA else ReadinessStatus.SCORED
}

@Serializable
enum class PhotoGap(val tip: String) {
    WIDER_FRAMING("Try a wider camera framing to vary the composition."),
    LIFESTYLE_VARIETY("Consider a photo of a hobby, trip or outdoor activity."),
    EVERYDAY_OR_CANDID("Try a candid photo from a typical day."),
    SOCIAL("Consider adding a photo of a shared activity."),
}

enum class Section { PHOTOS, WRITING }
enum class Tier { FOUNDATION, VARIETY_AND_CLARITY, POLISH }

/** Declaration order breaks ties within a tier. */
@Serializable
enum class Action(val section: Section, val tier: Tier, val tip: String) {
    CHOOSE_SOLO_LEAD(Section.PHOTOS, Tier.FOUNDATION, "Open with a clear, well-lit solo photo."),
    ADD_BIO(Section.WRITING, Tier.FOUNDATION, "Start with a line about a favorite activity."),
    REPLACE_DUPLICATE(Section.PHOTOS, Tier.FOUNDATION, "Swap this repeat for a different moment."),
    IMPROVE_CLARITY(Section.PHOTOS, Tier.FOUNDATION, "Try a sharper photo with more even lighting."),
    REMOVE_CONTACT_DETAILS(Section.WRITING, Tier.FOUNDATION, "Consider keeping contact details private."),
    TRIM_TO_LIMIT(Section.WRITING, Tier.FOUNDATION, "Trim the entry to the platform limit."),
    ADD_VARIETY(Section.PHOTOS, Tier.VARIETY_AND_CLARITY, "Try a photo with a different setting."),
    REPLACE_CLICHE(Section.WRITING, Tier.VARIETY_AND_CLARITY, "Replace a familiar phrase with a specific example."),
    ADD_DETAIL(Section.WRITING, Tier.VARIETY_AND_CLARITY, "Name one thing you enjoyed recently."),
    ADD_OPENING(Section.WRITING, Tier.VARIETY_AND_CLARITY, "Try an easy question someone can answer."),
    DESCRIBE_INTEREST(Section.WRITING, Tier.POLISH, "Describe something you enjoy doing."),
    REPHRASE_PREFERENCE(Section.WRITING, Tier.POLISH, "Phrase a preference as an invitation."),
    MIX_CASE(Section.WRITING, Tier.POLISH, "Try sentence case to make the entry easier to read."),
    SIMPLIFY_EMOJI(Section.WRITING, Tier.POLISH, "Keep the few emoji that add the most meaning."),
    BREAK_UP_TEXT(Section.WRITING, Tier.POLISH, "Break up a long passage with a line break."),
}

@Serializable
@ConsistentCopyVisibility
data class Priority internal constructor(
    val action: Action,
    val photoId: String? = null,
    val slotIndex: Int? = null,
    val gap: PhotoGap? = null,
) {
    init {
        val perPhoto = action == Action.REPLACE_DUPLICATE || action == Action.IMPROVE_CLARITY
        require((photoId != null) == perPhoto && (slotIndex != null) == perPhoto)
        require(photoId == null || photoId.isNotBlank())
        require(slotIndex == null || slotIndex >= 0)
        require((gap != null) == (action == Action.ADD_VARIETY))
    }

    val tip: String get() = gap?.tip ?: action.tip
    override fun toString() = "Priority(action=$action, gap=$gap)"
}

/** Saved assessments contain opaque photo IDs for comparing moved slots. Keep the JSON private. */
@Serializable
class MakeoverReport internal constructor(
    val schemaVersion: Int,
    val photos: Readiness,
    val writing: Readiness,
    val overall: Readiness,
    val rateChange: RateChange?,
    private val photosSupplied: Boolean,
    private val writingSupplied: Boolean,
    private val findings: List<Priority>,
    private val limit: Int,
) {
    init {
        require(schemaVersion == VERSION && limit in 1..5)
        require(photosSupplied || photos.score == null)
        require(writingSupplied || writing.score == null)
        require(overall == combined(photos, writing))
        require(findings.all { supplied(it.action.section) })
    }

    val priorities: List<Priority> get() = findings.take(limit)

    fun toJson(): String = Json.encodeToString(this)

    private fun supplied(section: Section) = when (section) {
        Section.PHOTOS -> photosSupplied
        Section.WRITING -> writingSupplied
    }

    /** Compare all issues, including those below the display cap. A slot move preserves identity. */
    fun compareToNewer(newer: MakeoverReport): ReportDiff {
        fun identity(item: Priority) = Triple(item.action, item.photoId, item.gap)
        val before = findings.mapTo(mutableSetOf(), ::identity)
        val after = newer.findings.mapTo(mutableSetOf(), ::identity)
        val gone = findings.filter { identity(it) !in after }
        val (resolved, unassessed) = gone.partition {
            when (it.action.section) {
                Section.PHOTOS -> newer.photos.score != null
                Section.WRITING -> newer.writing.score != null
            }
        }
        return ReportDiff(
            resolved = resolved,
            remaining = newer.findings.filter { identity(it) in before },
            introduced = newer.findings.filter { identity(it) !in before },
            notReassessed = unassessed,
            photoDelta = delta(photos, newer.photos),
            writingDelta = delta(writing, newer.writing),
            overallDelta = delta(overall, newer.overall),
        )
    }

    override fun toString() =
        "MakeoverReport(photos=$photos, writing=$writing, overall=$overall, findings=${findings.size})"

    companion object {
        internal const val VERSION = 1

        /** Reject unknown versions and malformed snapshots without exposing the parser's input. */
        fun fromJson(json: String): MakeoverReport? = try {
            Json.decodeFromString<MakeoverReport>(json)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

data class ReportDiff(
    val resolved: List<Priority>,
    val remaining: List<Priority>,
    val introduced: List<Priority>,
    val notReassessed: List<Priority>,
    val photoDelta: Int?,
    val writingDelta: Int?,
    val overallDelta: Int?,
) {
    override fun toString() = "ReportDiff(resolved=${resolved.size}, remaining=${remaining.size}, " +
        "introduced=${introduced.size}, notReassessed=${notReassessed.size})"
}

internal fun combined(photos: Readiness, writing: Readiness): Readiness {
    val a = photos.score ?: return Readiness(null)
    val b = writing.score ?: return Readiness(null)
    return Readiness((a + b + 1) / 2)
}

private fun delta(before: Readiness, after: Readiness): Int? =
    if (before.score == null || after.score == null) null else after.score - before.score
