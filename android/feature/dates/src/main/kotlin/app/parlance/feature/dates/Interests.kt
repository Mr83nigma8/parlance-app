package app.parlance.feature.dates

import app.parlance.core.dates.Interest
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance

/** Only a catalog tag and its source reach the screen, never the person's original text. */
internal data class InterestSource(val tag: Interest, val category: FactCategory, val provenance: Provenance) {
    override fun toString() = "InterestSource()"
}

private val tags = buildMap<String, Interest> {
    fun tag(interest: Interest, vararg aliases: String) {
        put(interest.name.lowercase(), interest)
        aliases.forEach { put(it, interest) }
    }
    tag(Interest.FOOD, "cooking", "baking", "foodie", "coffee", "brunch", "restaurants")
    tag(Interest.MUSIC, "live music", "concerts", "singing", "karaoke", "guitar", "jazz", "piano")
    tag(Interest.ART, "arts", "painting", "drawing", "photography", "museums", "pottery")
    tag(Interest.OUTDOORS, "outdoor activities", "hiking", "camping", "cycling", "fishing", "kayaking")
    tag(Interest.SPORTS, "sport", "basketball", "football", "soccer", "tennis", "baseball", "fitness", "running")
    tag(Interest.GAMES, "gaming", "video games", "board games", "chess", "trivia")
    tag(Interest.LEARNING, "classes", "science", "languages", "workshops")
    tag(Interest.NIGHTLIFE, "night life", "comedy shows", "clubbing")
    tag(Interest.BOOKS, "reading", "literature", "poetry")
    tag(Interest.FILM, "films", "movies", "cinema", "anime")
    tag(Interest.COMMUNITY, "volunteering", "community service")
    tag(Interest.NATURE, "gardening", "birdwatching", "plants")
    tag(Interest.HISTORY, "historic sites", "historical tours")
    tag(Interest.DANCE, "dancing", "salsa dancing", "swing dancing")
}

private val separator = Regex("""[,;/&\n]|\band\b""")
private val negative = Regex("""\b(no|not|never|avoid|dislikes?|hates?|without)\b|n't|n’t""")

/** Match complete, positive list items. No substring guesses from names, notes or other free text. */
internal fun interestSources(fact: Fact): List<InterestSource> {
    if (!fact.confirmed) return emptyList()
    val text = fact.text.lowercase()
    if (negative.containsMatchIn(text)) return emptyList()
    val interests = when (fact.category) {
        FactCategory.FAVORITE_FOOD -> listOf(Interest.FOOD)
        FactCategory.INTEREST, FactCategory.HOBBY, FactCategory.ACTIVITY, FactCategory.FAVORITE, FactCategory.PREFERENCE ->
            text.split(separator).mapNotNull {
                val item = it.trim().trimEnd('.').removePrefix("likes ").removePrefix("loves ").removePrefix("enjoys ")
                tags[item]
            }
        else -> emptyList()
    }
    return interests.distinct().map { InterestSource(it, fact.category, fact.provenance) }
}
