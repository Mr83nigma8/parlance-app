package app.parlance.core.dates

import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. Synthetic choices and plans only. */
class DateIdeasTest {
    private val base = dateCatalog.first()
    private val initial = Preferences()
    private val brunch = dateCatalog.single { it.title == "Plant-based brunch" }
    private fun all(p: Preferences = initial) = DateIdeas.top(p, 100)
    private fun pick(p: Preferences, idea: DateIdea = base) = DateIdeas.top(p, 1, listOf(idea)).singleOrNull()
    private fun window(a: String, b: String) = TimeWindow(LocalTime.parse(a), LocalTime.parse(b))
    private fun score(p: Preferences, idea: DateIdea = base) = pick(p, idea)!!.score
    private fun diet(d: Diet) = initial.copy(diets = setOf(d))
    private fun follow(hour: Int) = DateIdeas.followUp(ZonedDateTime.parse("2026-04-04T10:00Z").withHour(hour))

    @Test fun catalogHasSixtyDistinctTypes() = assertTrue(dateCatalog.map { it.title }.toSet().size >= 60)
    @Test fun noDuplicateTitles() = assertEquals(dateCatalog.size, dateCatalog.distinctBy { it.title }.size)
    @Test fun catalogCoverage() = assertTrue(dateCatalog.all { it.interests.isNotEmpty() && it.title.isNotBlank() })
    @Test fun freeIsStrict() = assertTrue(all(initial.copy(maxCost = Cost.FREE)).all { it.idea.cost == Cost.FREE })
    @Test fun exactBudgetFits() = assertNotNull(pick(initial.copy(maxCost = Cost.LOW)))
    @Test fun budgetOverridesInterest() = assertNull(pick(initial.copy(maxCost = Cost.FREE, shared = base.interests)))
    @Test fun indoorOnly() = assertNull(pick(initial.copy(settings = setOf(Setting.INDOOR))))
    @Test fun outdoorOnly() = assertNull(pick(initial.copy(settings = setOf(Setting.OUTDOOR)), brunch))
    @Test fun noSettings() = assertTrue(all(initial.copy(settings = emptySet())).isEmpty())
    @Test fun flexibleIndoors() = assertNotNull(pick(initial.copy(settings = setOf(Setting.INDOOR)), base.copy(setting = Setting.EITHER)))
    @Test fun activeOnly() = assertTrue(all(initial.copy(energies = setOf(Energy.ACTIVE))).all { it.idea.energy == Energy.ACTIVE })
    @Test fun exactDuration() = assertNotNull(pick(initial.copy(maxMinutes = 45)))
    @Test fun tooLong() = assertNull(pick(initial.copy(maxMinutes = 44)))
    @Test fun midnightWindow() = assertNotNull(pick(initial.copy(window = window("23:30", "00:15"))))
    @Test fun midnightTooShort() = assertNull(pick(initial.copy(window = window("23:30", "00:14"))))
    @Test fun exactStartBonus() = assertTrue(score(initial.copy(window = window("06:00","06:45"))) > score(initial))
    @Test fun cannotStartInTime() = assertEquals(score(initial), score(initial.copy(window = window("05:30","06:15"))))
    @Test fun lateNightFits() {
        val idea = base.copy(bestTimes = setOf(Daypart.NIGHT))
        assertTrue(score(initial.copy(window = window("01:00","02:00")), idea) > score(initial, idea))
    }
    @Test fun vegetarian() = assertNotNull(pick(diet(Diet.VEGETARIAN), brunch))
    @Test fun vegan() = assertNull(pick(diet(Diet.VEGAN), dateCatalog.single { it.title == "Ice cream tasting" }))
    @Test fun glutenFree() = assertNull(pick(diet(Diet.GLUTEN_FREE), brunch))
    @Test fun halal() = assertNull(pick(diet(Diet.HALAL), brunch))
    @Test fun kosher() = assertNull(pick(diet(Diet.KOSHER), brunch))
    @Test fun mixedDiets() = assertNull(pick(initial.copy(diets = setOf(Diet.VEGAN, Diet.KOSHER)), brunch))
    @Test fun adaptableMeal() = assertNotNull(pick(initial.copy(diets = Diet.entries.toSet()), dateCatalog.single { it.kind == Kind.MEAL && it.setting == Setting.OUTDOOR }))
    @Test fun noAlcohol() = assertTrue(all(diet(Diet.NO_ALCOHOL)).none { it.idea.alcoholCentered })
    @Test fun noAlcoholKeepsMocktails() = assertTrue(all(diet(Diet.NO_ALCOHOL)).any { it.idea.title == "Mocktail meetup" })
    @Test fun rainyDay() = assertNull(pick(initial.copy(weather = Weather.RAIN)))
    @Test fun rainyDayFallback() = assertNotNull(pick(initial.copy(weather = Weather.RAIN), base.copy(setting = Setting.EITHER)))
    @Test fun noRainExposureWhenOnlyOutdoorsAllowed() = assertTrue(all(initial.copy(weather = Weather.RAIN, settings = setOf(Setting.OUTDOOR))).isEmpty())
    @Test fun heatFavorsShelter() = assertTrue(score(initial.copy(weather = Weather.HOT), brunch) > score(initial, brunch))
    @Test fun coldFavorsShelter() = assertTrue(score(initial.copy(weather = Weather.COLD), brunch) > score(initial, brunch))
    @Test fun avoidIsAbsolute() = assertNull(pick(initial.copy(avoid = setOf(base.title))))
    @Test fun repeatRanksLower() = assertTrue(score(initial.copy(recent = setOf(base.title))) < score(initial))
    @Test fun sharedTagIsExplained() = assertTrue(MatchReason(Reason.SHARED_INTEREST, Interest.FOOD) in pick(initial.copy(shared = base.interests))!!.reasons)
    @Test fun sharedInterestWins() {
        val second = base.copy(title = "TEST DATA", interests = setOf(Interest.DANCE))
        val ranked = DateIdeas.top(initial.copy(shared = second.interests), 2, listOf(base, second))
        assertEquals(second, ranked.first().idea)
    }
    @Test fun firstDateFavorsTalking() = assertTrue(score(initial) > score(initial, base.copy(conversation = 1)))
    @Test fun earlyPrefersTalking() = assertTrue(score(initial.copy(stage = Stage.EARLY)) > score(initial.copy(stage = Stage.EARLY), base.copy(conversation = 1)))
    @Test fun stageFit() = assertTrue(score(initial) > score(initial, base.copy(firstDateFit = false)))
    @Test fun establishedCanStayHome() = assertNotNull(pick(initial.copy(stage = Stage.ESTABLISHED), dateCatalog.first { it.privateSetting }))
    @Test fun firstDateIsPublic() = assertTrue(all().none { it.idea.privateSetting })
    @Test fun firstDateChecklist() {
        val safety = setOf(Check.MEET_IN_PUBLIC, Check.TELL_A_FRIEND, Check.OWN_WAY_HOME, Check.WATCH_YOUR_DRINK)
        assertTrue(all().all { it.checklist.containsAll(safety) })
    }
    @Test fun ingredientCheck() = assertTrue(Check.CHECK_INGREDIENTS in pick(initial, brunch)!!.checklist)
    @Test fun weatherCheck() = assertTrue(Check.CHECK_WEATHER in pick(initial)!!.checklist)
    @Test fun topicsAreShared() = assertTrue(pick(initial.copy(shared = setOf(Interest.ART)))!!.topics == listOf(Interest.ART))
    @Test fun threeTopicsMax() = assertEquals(3, pick(initial.copy(shared = Interest.entries.toSet()))!!.topics.size)
    @Test fun capPerKind() = assertTrue(all().groupingBy { it.idea.kind }.eachCount().values.all { it <= 2 })
    @Test fun scoreOrder() = assertTrue(all().zipWithNext().all { (a, b) -> a.score >= b.score })
    @Test fun requestedCount() = assertEquals(7, DateIdeas.top(initial, 7).size)
    @Test fun noneRequested() = assertTrue(DateIdeas.top(initial, 0).isEmpty())
    @Test fun stableTies() = assertEquals(all(), DateIdeas.top(initial, 100, dateCatalog.reversed()))
    @Test fun eveningThanks() = assertEquals(FollowUpTiming.THANK_YOU_THIS_EVENING, follow(18).timing)
    @Test fun lateNightThanks() = assertEquals(5, follow(23).from.dayOfMonth)
    @Test fun earlyMorningThanks() = assertEquals(4, follow(1).from.dayOfMonth)
    @Test fun usableIntervals() = assertTrue((0..23).all { follow(it).from < follow(it).until })
    @Test fun privateHistory() = assertFalse(initial.copy(recent = setOf("TEST DATA")).toString().contains("TEST DATA"))
}
