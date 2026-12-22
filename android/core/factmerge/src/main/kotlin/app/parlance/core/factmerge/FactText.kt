package app.parlance.core.factmerge

import java.text.Normalizer
import java.util.Locale

enum class DetailKind {
    NICKNAME, BIRTHDAY, FAVORITE_COLOR, FAVORITE_FOOD, FAVORITE, INTEREST, HOBBY,
    ACTIVITY, DATE_IDEA, EVENT, PREFERENCE, GOAL, NOTE, OTHER;

    val key: String get() = name.lowercase(Locale.ROOT)

    companion object {
        fun fromKey(raw: String): DetailKind {
            val key = words(raw).replace(' ', '_')
            return when (key) {
                "nick_name", "alias", "pet_name" -> NICKNAME
                "birth_date", "date_of_birth", "dob", "bday" -> BIRTHDAY
                "color", "colour", "favorite_colour", "favourite_color", "favourite_colour", "fav_color" ->
                    FAVORITE_COLOR
                "food", "favorite_foods", "favourite_food", "fav_food" -> FAVORITE_FOOD
                "favorites", "favourite", "favourites" -> FAVORITE
                "likes", "interests" -> INTEREST
                "hobbies" -> HOBBY
                "activities" -> ACTIVITY
                "date_ideas" -> DATE_IDEA
                "events" -> EVENT
                "preferences" -> PREFERENCE
                "goals" -> GOAL
                "bio", "notes", "about_me" -> NOTE
                else -> entries.firstOrNull { it.key == key } ?: OTHER
            }
        }
    }
}

private val camel = Regex("""(?<=[\p{Ll}\d])(?=\p{Lu})""")
private val decorations = Regex("""[\p{M}\p{Cf}]""")
private val separators = Regex("""[^\p{L}\p{N}]+""")

private fun words(raw: String) = Normalizer.normalize(raw, Normalizer.Form.NFKD)
    .replace(decorations, "").replace(camel, " ").lowercase(Locale.ROOT).replace(separators, " ").trim()

// Screen the supplied metadata before mapping unknown keys to OTHER. Never infer a trait from a value.
private val sensitiveWords = Regex(
    """race|racial|ethni\w*|ancestry|religio\w*|faith|denomination|creed|""" +
        """politic\w*|partisan|ideology|voting|democrat\w*|republican|""" +
        """medic\w*|health\w*|diagnos\w*|disabilit\w*|illness\w*|disease\w*|prescription\w*|""" +
        """sexual\w*|orientation|lgbt\w*|straight|gay|lesbian|bisexual|""" +
        """income|salary|earnings|financ\w*|bank\w*|credit|debt\w*|wages?|wealth|""" +
        """ssn|passport\w*|taxpayer|identification|aadhar|aadhaar""",
)
private val sensitivePhrases = listOf(
    "ethnic", "skincolor", "skincolour", "nationalorigin", "political", "religion", "medical", "sexualorientation", "mentalhealth", "healthcondition",
    "partyregistration", "partyaffiliation", "votingrecord", "networth", "sexualpreference", "healthstatus", "annualpay", "paygrade", "annualincome",
    "socialsecurity", "governmentissuedid", "governmentid", "govtid", "govid", "nationalid", "stateid", "identitycard",
    "idnumber", "taxid", "driverlicense", "driverslicense", "drivinglicence", "driverslicence",
)

internal fun sensitive(raw: String): Boolean {
    val key = words(raw)
    val compact = key.replace(" ", "")
    return key.split(' ').any(sensitiveWords::matches) || compact in setOf("ssn", "race", "incomerange", "ssnnumber", "salaryrange") ||
        sensitivePhrases.any { it in compact }
}

private val whitespace = Regex("""[\s\p{Z}]+""")
private val leaders = Regex("""^[\s\p{Pd}•‣▪●◦*"'“”‘’«»]+""")
private val quotes = Regex("""["'“”‘’«»]+$""")
private val ellipsis = Regex("""(?:\.{2,}|…+)$""")
private val punctuation = Regex("""[\s\p{Z}\p{P}]+""")
private const val MAX_LENGTH = 300

internal class Wording(raw: String, cutOff: Boolean) {
    private val cleaned = raw.replace(whitespace, " ").trim().replace(leaders, "").replace(quotes, "").trim()
    val capped = cleaned.length > MAX_LENGTH
    val value = cleaned.take(MAX_LENGTH).dropLastWhile { it.isHighSurrogate() }.trimEnd()
    val partial = cutOff || capped || ellipsis.containsMatchIn(value)
    private val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    val key = normalized.replace(punctuation, "")
    private val lastWord = normalized.trimEnd { !it.isLetterOrDigit() }.split(punctuation).last()
    private val singular = when {
        lastWord.length <= 3 || !lastWord.all { it.isLetter() } -> key
        lastWord.endsWith("ies") -> key.dropLast(3) + "y"
        listOf("ches", "shes", "xes", "sses", "zes").any(lastWord::endsWith) -> key.dropLast(2)
        lastWord.endsWith("s") && !listOf("ss", "us", "is", "ous").any(lastWord::endsWith) -> key.dropLast(1)
        else -> key
    }

    fun matches(other: Wording, kind: DetailKind): Boolean {
        if (kind == DetailKind.BIRTHDAY) {
            // Preserve date boundaries so 1/12 and 11/2 never collapse into the same digits.
            return normalized.split(punctuation).filter(String::isNotEmpty) ==
                other.normalized.split(punctuation).filter(String::isNotEmpty)
        }
        if (key == other.key) return true
        if (kind == DetailKind.NICKNAME) return false
        if (singular == other.singular) return true
        val (short, long) = if (key.length < other.key.length) this to other else other to this
        if (!long.key.startsWith(short.key) || short.key.length < 4 || short.key.last().isDigit()) return false
        if (short.partial) return true
        // Allow a substantial mid-word cut, not a complete phrase followed by a different qualifier.
        return short.key.length >= 6 && short.key.length * 3 >= long.key.length * 2 &&
            long.lastWord.length > long.key.length - short.key.length
    }
}
