package app.parlance.feature.dates

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.parlance.core.dates.DateIdea

/** What to look for on a map, where the idea's own title isn't a kind of place. */
private val searches = mapOf(
    "Coffee and a walk" to "coffee shop near a park",
    "Tea and sketching" to "tea house",
    "Coffee tasting" to "coffee roaster tasting",
    "Ice cream tasting" to "ice cream shop",
    "Plant-based brunch" to "vegan brunch",
    "Cooking class with a menu you choose" to "cooking class",
    "Bring-your-own picnic in a park" to "park with picnic area",
    "Flea market treasure hunt" to "flea market",
    "Browse a record shop" to "record store",
    "Museum visit" to "museum",
    "Gallery stroll" to "art gallery",
    "Science exhibit" to "science museum",
    "Street art walk" to "street art murals",
    "Historic neighborhood tour" to "historic district",
    "Public park loop" to "park with walking path",
    "Hike" to "hiking trail",
    "Birdwatching" to "nature preserve",
    "Bike ride" to "bike trail",
    "Public stargazing meetup" to "observatory",
    "Trivia night" to "trivia night bar",
    "Arcade challenge" to "arcade",
    "Chess in a public square" to "park with chess tables",
    "Live music" to "live music venue",
    "Matinee film" to "movie theater",
    "Play reading" to "community theater",
    "Language exchange" to "language exchange meetup",
    "Origami meetup" to "craft workshop",
    "Partner yoga" to "yoga studio",
    "Indoor climbing" to "climbing gym",
    "Table tennis" to "ping pong",
    "Roller skating" to "roller skating rink",
    "Pickleball" to "pickleball courts",
    "Kayaking" to "kayak rental",
    "Paddle boats" to "paddle boat rental",
    "Volunteer at a food bank" to "food bank",
    "Community garden volunteering" to "community garden",
    "Park cleanup" to "park volunteer group",
    "Mocktail meetup" to "mocktail bar",
    "Craft beer tasting" to "craft brewery",
    "Bookstore browsing" to "bookstore",
    "Library book swap" to "library",
    "Poetry reading" to "poetry reading bookstore cafe",
    "Introductory salsa lesson" to "salsa dance lessons",
    "Swing dance social" to "swing dancing",
)

/** The words for a map search, or null for something they'd do at home. */
internal fun DateIdea.placeSearch(): String? = if (privateSetting) null else searches[title] ?: title

/**
 * Opens the search in Google Maps, or the browser without it. Maps gets only these words and uses its
 * own location, so places, hours and ratings are Google's and current. False if nothing can open it.
 */
internal fun Context.findPlaces(search: String): Boolean {
    val link = Uri.parse("https://www.google.com/maps/search/").buildUpon()
        .appendQueryParameter("api", "1").appendQueryParameter("query", "$search near me").build()
    return try {
        startActivity(Intent(Intent.ACTION_VIEW, link).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
