package app.parlance.feature.topics

import app.parlance.core.model.ChannelLink
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.ListedApps
import app.parlance.core.model.Provenance
import app.parlance.core.topics.TopicBank
import app.parlance.core.vault.ConnectionNotFoundException
import app.parlance.core.vault.ConnectionScope
import app.parlance.core.vault.ConnectionVault
import kotlinx.serialization.Serializable

/**
 * Encrypted on-disk marks keyed only by opaque person ID (or [GENERAL_KEY] when no person is
 * selected). Never stores names, handles, facts, or prompt text.
 */
@Serializable
internal data class StoredTopicsMarks(
    val savedByKey: Map<String, Set<String>> = emptyMap(),
    val usedByKey: Map<String, Set<String>> = emptyMap(),
) {
    fun savedFor(key: String): Set<String> = savedByKey[key].orEmpty()
    fun usedFor(key: String): Set<String> = usedByKey[key].orEmpty()

    override fun toString(): String =
        "StoredTopicsMarks(savedBuckets=${savedByKey.size}, usedBuckets=${usedByKey.size})"

    companion object {
        const val GENERAL_KEY = "general"

        fun keyFor(connectionId: ConnectionId?): String = connectionId?.value ?: GENERAL_KEY
    }
}

/** One person from X Vault with optional disambiguating number/handle when two share a name. */
internal data class TopicPerson(
    val connection: Connection,
    val duplicateNumber: Int?,
    val confirmedLink: ChannelLink?,
) {
    val id: ConnectionId get() = connection.id

    fun displayLabel(): String {
        val name = connection.displayName
        val handle = confirmedLink?.let { "${it.handle} · ${ListedApps.shortName(it.channel)}" }
        return when {
            handle != null -> "$name ($handle)"
            duplicateNumber != null -> "$name #$duplicateNumber"
            else -> name
        }
    }

    override fun toString(): String = "TopicPerson()"
}

/** Only the matched catalog tag and its source reach the screen, never raw fact text. */
internal data class TopicInterestMatch(
    val tag: String,
    val category: FactCategory,
    val provenance: Provenance,
) {
    override fun toString(): String = "TopicInterestMatch(tag=$tag, category=$category)"
}

/**
 * Matches only confirmed [FactCategory.INTEREST], [FactCategory.HOBBY], and [FactCategory.ACTIVITY]
 * entries to exact [TopicBank] tags, rejecting negated phrases and never guessing from names or notes.
 */
internal object TopicInterestMatcher {

    private val allowedCategories: Set<FactCategory> = setOf(
        FactCategory.INTEREST,
        FactCategory.HOBBY,
        FactCategory.ACTIVITY,
    )

    private val tagAliases: Map<String, String> = buildMap {
        fun register(tag: String, vararg aliases: String) {
            check(tag in TopicBank.allTags) { "Unknown TopicBank tag: $tag" }
            put(tag, tag)
            aliases.forEach { put(it.lowercase(), tag) }
        }
        register("art", "arts", "painting", "drawing", "museums", "pottery", "ceramics", "sketching")
        register("boardgames", "board games", "chess", "tabletop", "catan", "puzzles", "trivia")
        register("books", "reading", "literature", "novels", "poetry", "bookstores")
        register("coffee", "espresso", "cafes", "latte", "tea", "matcha")
        register("comedy", "standup", "stand-up", "improv", "comedy shows")
        register("cooking", "baking", "sourdough", "recipes", "kitchen")
        register("couples", "couple", "meeting couples", "swinging", "swingers", "the lifestyle")
        register("family", "family time")
        register("fitness", "gym", "yoga", "pilates", "running", "weightlifting", "workout", "workouts")
        register("food", "foodie", "restaurants", "brunch", "tacos", "sushi", "ramen", "pizza")
        register("gaming", "video games", "games", "esports")
        register("local", "farmers market", "neighborhoods", "city walks")
        register("movies", "film", "films", "cinema", "anime", "documentaries")
        register("music", "live music", "concerts", "guitar", "piano", "jazz", "vinyl", "singing", "karaoke")
        register("outdoors", "outdoor activities", "hiking", "camping", "kayaking", "cycling", "nature", "climbing", "bouldering", "gardening")
        register("pets", "dogs", "cats", "puppies", "animals")
        register("photography", "photos", "cameras", "film photography")
        register("podcasts", "podcast", "audiobooks")
        register("sports", "sport", "soccer", "tennis", "basketball", "baseball", "football", "pickleball", "golf", "hockey", "surfing")
        register("tech", "technology", "coding", "programming", "gadgets", "science")
        register("travel", "traveling", "travelling", "road trips", "trips", "flights")
        register("weekends", "sunday brunch", "weekend markets")
        register("work", "career", "design", "entrepreneurship", "startups")
    }

    private val separator = Regex("""[,;/&\n]|\band\b""")
    private val negative = Regex("""\b(no|not|never|avoid|dislikes?|hates?|without)\b|n't|n’t""")

    fun matchFact(fact: Fact): List<TopicInterestMatch> {
        if (!fact.confirmed || fact.category !in allowedCategories) return emptyList()
        val lower = fact.text.lowercase()
        if (negative.containsMatchIn(lower)) return emptyList()
        val matchedTags = lower.split(separator).mapNotNull { part ->
            val cleaned = part.trim()
                .trimEnd('.')
                .removePrefix("likes ")
                .removePrefix("loves ")
                .removePrefix("enjoys ")
                .trim()
            tagAliases[cleaned]
        }.distinct()
        return matchedTags.map { tag ->
            TopicInterestMatch(tag = tag, category = fact.category, provenance = fact.provenance)
        }
    }
}

/** Same-name people stay separate. Show a confirmed handle when possible and keep list order. */
internal suspend fun ConnectionVault.topicPeople(): List<TopicPerson> {
    val all = connections()
    val counts = all.groupingBy { it.displayName.lowercase() }.eachCount()
    return all.mapIndexedNotNull { index, person ->
        if (counts[person.displayName.lowercase()] == 1) {
            return@mapIndexedNotNull TopicPerson(person, duplicateNumber = null, confirmedLink = null)
        }
        try {
            withConnection(person.id) { scope ->
                check(scope.connectionId == person.id)
                val link = scope.links.all().firstOrNull { it.connectionId == person.id }
                TopicPerson(person, duplicateNumber = index + 1, confirmedLink = link)
            }
        } catch (_: ConnectionNotFoundException) {
            null
        }
    }
}

private suspend fun ConnectionScope.confirmedFacts(id: ConnectionId): List<Fact> {
    check(connectionId == id && connection().id == id)
    return facts.forAssistance().also { loaded ->
        check(loaded.all { it.connectionId == id && it.confirmed })
    }
}

/** Loads only confirmed interests, hobbies, and activities inside one person's vault scope. */
internal suspend fun ConnectionVault.matchedTopicInterestsFor(id: ConnectionId): List<TopicInterestMatch> =
    withConnection(id) { scope ->
        scope.confirmedFacts(id).flatMap(TopicInterestMatcher::matchFact).distinctBy { it.tag to it.category }
    }
