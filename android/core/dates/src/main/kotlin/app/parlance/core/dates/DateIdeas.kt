package app.parlance.core.dates

import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

enum class Cost { FREE, LOW, MEDIUM, HIGH }
enum class Setting { INDOOR, OUTDOOR, EITHER }
enum class Energy { CALM, MODERATE, ACTIVE }
enum class Interest { FOOD, MUSIC, ART, OUTDOORS, SPORTS, GAMES, LEARNING, NIGHTLIFE, BOOKS, FILM, COMMUNITY, NATURE, HISTORY, DANCE }
enum class Diet { VEGETARIAN, VEGAN, GLUTEN_FREE, HALAL, KOSHER, NO_ALCOHOL }
enum class Stage { FIRST_DATE, EARLY, ESTABLISHED }
enum class Weather { RAIN, HOT, COLD }
enum class Kind { CAFE, MEAL, COOKING, EXHIBIT, WALK, TRAIL, GAME, SHOW, CLASS, FITNESS, WATER, SHOPPING, SERVICE, HOME, DRINKS, READING, DANCING }
enum class Daypart(val from: Int, val until: Int) {
    MORNING(6, 12), AFTERNOON(12, 17), EVENING(17, 22), NIGHT(22, 30)
}

/** Equal endpoints allow the full day. A window may span midnight. */
data class TimeWindow(val start: LocalTime, val end: LocalTime) {
    internal val length: Duration
        get() = Duration.between(start, end).let { if (end <= start) it.plusDays(1) else it }

    // A preferred start must leave enough time to finish before the window closes.
    internal fun fits(idea: DateIdea): Boolean {
        val first = start.toNanoOfDay()
        val last = first + length.minusMinutes(idea.minutes.toLong()).toNanos()
        return idea.bestTimes.any { part ->
            (-24..24 step 24).any { offset ->
                first < Duration.ofHours((part.until + offset).toLong()).toNanos() &&
                    last >= Duration.ofHours((part.from + offset).toLong()).toNanos()
            }
        }
    }
}

data class DateIdea(
    val title: String,
    val kind: Kind,
    val cost: Cost,
    val setting: Setting,
    val energy: Energy,
    val conversation: Int,
    val minutes: Int,
    val bestTimes: Set<Daypart>,
    val firstDateFit: Boolean,
    val weatherSensitive: Boolean,
    val interests: Set<Interest>,
    val foodCentered: Boolean = false,
    val alcoholCentered: Boolean = false,
    /** Which requirements the activity can be designed around. Actual ingredients always need checking. */
    val supportedDiets: Set<Diet> = emptySet(),
    val privateSetting: Boolean = false,
) {
    init {
        require(conversation in 1..3 && minutes in 1..1440 && bestTimes.isNotEmpty())
    }
    override fun toString() = "DateIdea($kind)"
}

data class Preferences(
    val maxCost: Cost = Cost.HIGH,
    val settings: Set<Setting> = Setting.entries.toSet(),
    val energies: Set<Energy> = Energy.entries.toSet(),
    val maxMinutes: Int = 1440,
    val window: TimeWindow? = null,
    val diets: Set<Diet> = emptySet(),
    val stage: Stage = Stage.FIRST_DATE,
    val shared: Set<Interest> = emptySet(),
    val avoid: Set<String> = emptySet(),
    val recent: Set<String> = emptySet(),
    val weather: Weather? = null,
) {
    override fun toString() = "Preferences()"
}

enum class Reason { SHARED_INTEREST, EASY_TO_TALK, FITS_BUDGET, STAGE_FIT, GOOD_TIME, WEATHER_FIT, RECENT }
data class MatchReason(val kind: Reason, val tag: Interest? = null)
enum class Check {
    MEET_IN_PUBLIC, TELL_A_FRIEND, OWN_WAY_HOME, WATCH_YOUR_DRINK, CHECK_OPENING_HOURS,
    CHECK_IF_BOOKING_NEEDED, CHECK_WEATHER, CHECK_INGREDIENTS, CONFIRM_PLAN, CHECK_SHARED_PREFERENCES,
}
data class Suggestion(
    val idea: DateIdea,
    val score: Int,
    val reasons: List<MatchReason>,
    val checklist: Set<Check>,
    val topics: List<Interest>,
)
enum class FollowUpTiming { THANK_YOU_THIS_EVENING, THANK_YOU_IN_MORNING }
data class FollowUp(val timing: FollowUpTiming, val from: ZonedDateTime, val until: ZonedDateTime)

object DateIdeas {
    fun top(preferences: Preferences, count: Int, catalog: List<DateIdea> = dateCatalog): List<Suggestion> {
        require(count >= 0)
        if (count == 0) return emptyList()
        val ranked = catalog.filter { eligible(it, preferences) }
            .map { score(it, preferences) }
            .sortedWith(compareByDescending<Suggestion> { it.score }.thenBy { it.idea.title })
        val counts = mutableMapOf<Kind, Int>()
        return ranked.filter {
            val kind = it.idea.kind
            val seen = counts.getOrDefault(kind, 0)
            counts[kind] = seen + 1
            seen < 2
        }.take(count)
    }

    private fun eligible(idea: DateIdea, p: Preferences): Boolean {
        if (idea.title in p.avoid || idea.cost > p.maxCost || idea.energy !in p.energies) return false
        if (idea.minutes > p.maxMinutes || (p.window != null && Duration.ofMinutes(idea.minutes.toLong()) > p.window.length)) return false
        if (p.stage == Stage.FIRST_DATE && idea.privateSetting) return false
        if (idea.alcoholCentered && (Diet.NO_ALCOHOL in p.diets || Diet.HALAL in p.diets)) return false
        if (idea.foodCentered && p.diets.any { it != Diet.NO_ALCOHOL && it !in idea.supportedDiets }) return false
        val outdoors = p.weather != Weather.RAIN && Setting.OUTDOOR in p.settings
        return when (idea.setting) {
            Setting.INDOOR -> Setting.INDOOR in p.settings
            Setting.OUTDOOR -> outdoors
            Setting.EITHER -> Setting.INDOOR in p.settings || outdoors || Setting.EITHER in p.settings
        }
    }

    private fun score(idea: DateIdea, p: Preferences): Suggestion {
        val reasons = mutableListOf(MatchReason(Reason.FITS_BUDGET))
        var points = 0
        fun add(kind: Reason, weight: Int, tag: Interest? = null) {
            points += weight
            reasons += MatchReason(kind, tag)
        }
        val shared = Interest.entries.filter { it in p.shared }
        val matches = shared.filter { it in idea.interests }
        matches.forEach { add(Reason.SHARED_INTEREST, 10, it) }
        if (idea.conversation >= 2) {
            val weight = if (p.stage == Stage.FIRST_DATE) 7 else 2
            add(Reason.EASY_TO_TALK, weight * (idea.conversation - 1))
        }
        val fit = when (p.stage) {
            Stage.FIRST_DATE -> idea.firstDateFit
            Stage.EARLY -> !idea.privateSetting && idea.conversation >= 2
            Stage.ESTABLISHED -> !idea.firstDateFit || idea.privateSetting
        }
        if (fit) add(Reason.STAGE_FIT, 8)
        if (p.window?.fits(idea) == true) add(Reason.GOOD_TIME, 5)
        if (p.weather != null && !idea.weatherSensitive) add(Reason.WEATHER_FIT, 6)
        if (idea.title in p.recent) add(Reason.RECENT, -20)

        val checks = buildSet {
            when (p.stage) {
                Stage.FIRST_DATE -> {
                    add(Check.MEET_IN_PUBLIC)
                    add(Check.TELL_A_FRIEND)
                    add(Check.OWN_WAY_HOME)
                    add(Check.WATCH_YOUR_DRINK)
                }
                Stage.EARLY -> add(Check.CONFIRM_PLAN)
                Stage.ESTABLISHED -> add(Check.CHECK_SHARED_PREFERENCES)
            }
            if (!idea.privateSetting) {
                add(Check.CHECK_OPENING_HOURS)
                if (idea.cost >= Cost.MEDIUM) add(Check.CHECK_IF_BOOKING_NEEDED)
            }
            if (idea.setting != Setting.INDOOR) add(Check.CHECK_WEATHER)
            if (idea.foodCentered) add(Check.CHECK_INGREDIENTS)
        }
        val topics = (matches + shared.filterNot { it in idea.interests }).take(3)
        return Suggestion(idea, points, reasons, checks, topics)
    }

    /** A suggestion only. No reminder or message is created. */
    fun followUp(ended: ZonedDateTime): FollowUp {
        if (ended.hour in 6..20) {
            val from = maxOf(ended.plusMinutes(30), ended.with(LocalTime.of(18, 0)))
            return FollowUp(FollowUpTiming.THANK_YOU_THIS_EVENING, from, ended.with(LocalTime.of(22, 0)))
        }
        val morning = if (ended.hour < 6) ended else ended.plusDays(1)
        return FollowUp(FollowUpTiming.THANK_YOU_IN_MORNING, morning.with(LocalTime.of(9, 0)), morning.with(LocalTime.of(11, 0)))
    }
}
