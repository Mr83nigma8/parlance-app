package app.parlance.core.dates

import app.parlance.core.dates.Cost.*
import app.parlance.core.dates.Daypart.*
import app.parlance.core.dates.Energy.*
import app.parlance.core.dates.Interest.*
import app.parlance.core.dates.Kind.*
import app.parlance.core.dates.Setting.*

private val day = setOf(MORNING, AFTERNOON)
private val late = setOf(EVENING, NIGHT)
private val social = setOf(AFTERNOON, EVENING)
private val anytime = Daypart.entries.toSet()
private val adaptable = Diet.entries.toSet() - Diet.NO_ALCOHOL
private val plant = setOf(Diet.VEGAN, Diet.VEGETARIAN)

private fun idea(
    title: String, kind: Kind, cost: Cost, setting: Setting, energy: Energy,
    talk: Int, minutes: Int, times: Set<Daypart>, first: Boolean, vararg tags: Interest,
    diets: Set<Diet>? = null, alcohol: Boolean = false, atHome: Boolean = false,
) = DateIdea(
    title, kind, cost, setting, energy, talk, minutes, times, first, setting == OUTDOOR,
    tags.toSet(), diets != null, alcohol, diets.orEmpty(), atHome,
)

// Durations are planning estimates. A diet tag describes the proposed activity, never a venue.
val dateCatalog: List<DateIdea> = listOf(
    idea("Coffee and a walk", CAFE, LOW, OUTDOOR, CALM, 3, 45, day, true, FOOD, OUTDOORS),
    idea("Tea and sketching", CAFE, LOW, EITHER, CALM, 3, 60, social, true, ART, FOOD),
    idea("Board-game café", GAME, LOW, INDOOR, CALM, 3, 90, social, true, GAMES),
    idea("Coffee tasting", CAFE, MEDIUM, INDOOR, CALM, 2, 60, day, true, FOOD, LEARNING, diets = adaptable),
    idea("Ice cream tasting", MEAL, LOW, EITHER, CALM, 3, 30, social, true, FOOD, diets = setOf(Diet.VEGETARIAN)),
    idea("Plant-based brunch", MEAL, MEDIUM, INDOOR, CALM, 3, 75, day, true, FOOD, diets = plant),
    idea("Pasta making class", COOKING, HIGH, INDOOR, MODERATE, 2, 120, social, false, FOOD, LEARNING, diets = emptySet()),
    idea("Cooking class with a menu you choose", COOKING, HIGH, INDOOR, MODERATE, 2, 120, social, false, FOOD, LEARNING, diets = adaptable),
    idea("Bake bread together", COOKING, LOW, INDOOR, MODERATE, 3, 150, day, false, FOOD, atHome = true, diets = plant),
    idea("Cooking at home", HOME, LOW, INDOOR, MODERATE, 3, 90, social, false, FOOD, diets = adaptable, atHome = true),
    idea("Bring-your-own picnic in a park", MEAL, LOW, OUTDOOR, CALM, 3, 60, day, true, FOOD, NATURE, diets = adaptable),
    idea("Farmers market", SHOPPING, FREE, OUTDOOR, CALM, 3, 60, day, true, FOOD, OUTDOORS),
    idea("Flea market treasure hunt", SHOPPING, FREE, EITHER, MODERATE, 3, 60, day, true, HISTORY, GAMES),
    idea("Browse a record shop", SHOPPING, FREE, INDOOR, CALM, 3, 45, day, true, MUSIC),
    idea("Museum visit", EXHIBIT, MEDIUM, INDOOR, CALM, 2, 90, day, true, ART, HISTORY, LEARNING),
    idea("Gallery stroll", EXHIBIT, FREE, INDOOR, CALM, 2, 45, social, true, ART),
    idea("Science exhibit", EXHIBIT, MEDIUM, INDOOR, MODERATE, 2, 90, day, true, LEARNING),
    idea("Botanical garden", WALK, MEDIUM, OUTDOOR, CALM, 3, 90, day, true, NATURE, OUTDOORS),
    idea("Street art walk", WALK, FREE, OUTDOOR, CALM, 3, 45, day, true, ART, OUTDOORS),
    idea("Historic neighborhood tour", WALK, FREE, OUTDOOR, MODERATE, 3, 60, day, true, HISTORY, LEARNING),
    idea("Public park loop", WALK, FREE, OUTDOOR, CALM, 3, 30, day, true, NATURE),
    idea("Hike", TRAIL, FREE, OUTDOOR, ACTIVE, 2, 120, day, false, SPORTS, OUTDOORS, NATURE),
    idea("Birdwatching", TRAIL, FREE, OUTDOOR, CALM, 1, 60, day, false, OUTDOORS, NATURE),
    idea("Bike ride", TRAIL, LOW, OUTDOOR, ACTIVE, 1, 90, day, false, OUTDOORS, SPORTS),
    idea("Public stargazing meetup", EXHIBIT, FREE, OUTDOOR, CALM, 2, 60, late, false, NATURE, LEARNING),
    idea("Trivia night", GAME, LOW, INDOOR, MODERATE, 2, 90, late, true, GAMES, LEARNING, NIGHTLIFE),
    idea("Escape room", GAME, HIGH, INDOOR, MODERATE, 2, 75, social, false, GAMES),
    idea("Bowling", GAME, MEDIUM, INDOOR, MODERATE, 2, 75, social, true, SPORTS, GAMES),
    idea("Mini golf", GAME, LOW, EITHER, MODERATE, 3, 60, social, true, SPORTS, GAMES),
    idea("Arcade challenge", GAME, MEDIUM, INDOOR, MODERATE, 1, 60, social, true, GAMES),
    idea("Chess in a public square", GAME, FREE, OUTDOOR, CALM, 2, 45, day, true, GAMES),
    idea("Karaoke", SHOW, MEDIUM, INDOOR, MODERATE, 1, 90, late, false, MUSIC, NIGHTLIFE),
    idea("Live music", SHOW, MEDIUM, EITHER, CALM, 1, 100, late, false, MUSIC, NIGHTLIFE),
    idea("Comedy show", SHOW, MEDIUM, INDOOR, CALM, 1, 90, late, false, NIGHTLIFE),
    idea("Outdoor movie", SHOW, LOW, OUTDOOR, CALM, 1, 130, late, false, FILM, OUTDOORS),
    idea("Matinee film", SHOW, LOW, INDOOR, CALM, 1, 120, setOf(AFTERNOON), false, FILM),
    idea("Open mic night", SHOW, LOW, INDOOR, CALM, 1, 75, late, false, MUSIC, ART),
    idea("Play reading", SHOW, LOW, INDOOR, CALM, 1, 90, social, false, ART, BOOKS),
    idea("Pottery workshop", CLASS, HIGH, INDOOR, MODERATE, 2, 120, social, false, ART, LEARNING),
    idea("Watercolor class", CLASS, MEDIUM, EITHER, CALM, 2, 90, day, true, ART, LEARNING),
    idea("Photography workshop", CLASS, MEDIUM, EITHER, MODERATE, 2, 90, day, true, ART, LEARNING),
    idea("Language exchange", CLASS, FREE, INDOOR, CALM, 3, 60, social, true, LEARNING),
    idea("Origami meetup", CLASS, LOW, INDOOR, CALM, 3, 60, social, true, ART, LEARNING),
    idea("Partner yoga", FITNESS, MEDIUM, EITHER, ACTIVE, 1, 60, day, false, SPORTS),
    idea("Indoor climbing", FITNESS, HIGH, INDOOR, ACTIVE, 2, 90, social, false, SPORTS),
    idea("Table tennis", FITNESS, LOW, INDOOR, ACTIVE, 2, 45, anytime, true, SPORTS, GAMES),
    idea("Roller skating", FITNESS, MEDIUM, INDOOR, ACTIVE, 2, 90, social, false, SPORTS, MUSIC),
    idea("Pickleball", FITNESS, LOW, EITHER, ACTIVE, 2, 60, day, true, SPORTS),
    idea("Kayaking", WATER, HIGH, OUTDOOR, ACTIVE, 2, 100, day, false, OUTDOORS, SPORTS),
    idea("Paddle boats", WATER, MEDIUM, OUTDOOR, MODERATE, 3, 60, day, false, NATURE, OUTDOORS),
    idea("Harbor ferry ride", WATER, LOW, OUTDOOR, CALM, 3, 45, day, true, OUTDOORS),
    idea("Volunteer at a food bank", SERVICE, FREE, INDOOR, MODERATE, 2, 120, day, false, COMMUNITY),
    idea("Community garden volunteering", SERVICE, FREE, OUTDOOR, MODERATE, 2, 90, day, false, COMMUNITY, NATURE),
    idea("Park cleanup", SERVICE, FREE, OUTDOOR, ACTIVE, 2, 90, day, false, COMMUNITY, OUTDOORS),
    idea("Make a playlist together", HOME, FREE, INDOOR, CALM, 3, 45, anytime, false, MUSIC, atHome = true),
    idea("Movie marathon at home", HOME, LOW, INDOOR, CALM, 1, 240, late, false, FILM, atHome = true),
    idea("Put together a puzzle", HOME, LOW, INDOOR, CALM, 3, 90, anytime, false, GAMES, atHome = true),
    idea("Mocktail meetup", DRINKS, MEDIUM, INDOOR, CALM, 3, 60, late, true, NIGHTLIFE),
    idea("Wine tasting", DRINKS, HIGH, INDOOR, CALM, 3, 75, social, false, NIGHTLIFE, alcohol = true),
    idea("Craft beer tasting", DRINKS, MEDIUM, INDOOR, CALM, 3, 60, late, false, NIGHTLIFE, alcohol = true),
    idea("Bookstore browsing", READING, FREE, INDOOR, CALM, 3, 45, day, true, BOOKS),
    idea("Library book swap", READING, FREE, INDOOR, CALM, 2, 45, day, true, COMMUNITY, BOOKS),
    idea("Poetry reading", READING, FREE, INDOOR, CALM, 1, 60, late, false, BOOKS, ART),
    idea("Introductory salsa lesson", DANCING, MEDIUM, INDOOR, ACTIVE, 2, 60, late, false, DANCE, MUSIC),
    idea("Swing dance social", DANCING, LOW, INDOOR, ACTIVE, 1, 90, late, false, DANCE, NIGHTLIFE),
    idea("Dance fitness class", DANCING, MEDIUM, EITHER, ACTIVE, 1, 60, day, false, SPORTS, DANCE),
)
