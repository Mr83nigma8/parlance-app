package app.parlance.core.gateway

/** The kinds of private detail that are masked. OWNER is one of the owner's own usernames (issue #61). */
private enum class PlaceholderKind { PERSON, HANDLE, EMAIL, PHONE, LINK, OWNER }

// JavaScript's \s, written out so it means the same on the JVM and on Android's regex engine.
private const val SPACE = """\s\p{Z}\uFEFF"""

private val PLACEHOLDER =
    Regex("""\[\[[$SPACE]*(PERSON|HANDLE|EMAIL|PHONE|LINK|OWNER)_([0-9]+)[$SPACE]*\]\]""", RegexOption.IGNORE_CASE)
private val ANY_PLACEHOLDER =
    Regex("""\[\[[$SPACE]*(?:PERSON|HANDLE|EMAIL|PHONE|LINK|OWNER)_[0-9]+[$SPACE]*\]\]""", RegexOption.IGNORE_CASE)

private val EMAIL = Regex("""[\p{L}\p{N}._%+-]+@[\p{L}\p{N}.-]+\.\p{L}{2,}""")
private val LINK = Regex("""(?<![A-Za-z0-9_])(?:https?://|www\.)[^$SPACE<>"]+""", RegexOption.IGNORE_CASE)
private val HANDLE = Regex("""(?<![\p{L}\p{N}_@.])@[\p{L}\p{N}_.]{2,30}""")
private val PHONE = Regex("""(?<!\p{N})(?:\+?[0-9]|\([0-9])[0-9$SPACE().-]{6,}[0-9](?!\p{N})""")
private val SPACE_RUN = Regex("""[$SPACE]+""")

// Name parts that are also everyday words are only matched with the capital letters given, so
// "I will" stays intact for someone named Will.
private val COMMON_WORDS = setOf(
    "amber", "april", "art", "august", "bill", "chance", "dawn", "eve", "faith", "frank",
    "gene", "grace", "honey", "hope", "jack", "joy", "june", "mark", "max", "may", "page",
    "pat", "ray", "rich", "rose", "ruby", "sky", "summer", "sunny", "will",
)

/**
 * Replaces names, handles, email addresses, phone numbers and links with placeholders such as
 * [[PERSON_1]] before text goes to Gemini, and puts them back in its answer. Ported with its tests
 * from the AI gateway (backend/src/privacy/masking.ts). Use one Masker per request, so the same
 * value always gets the same placeholder. [toString] shows nothing it holds.
 *
 * @param names the people in the chat, as the person entered them.
 * @param ownNames the owner's own usernames (issue #61), masked as [[OWNER_1]] and so on, so Gemini can
 *   be told which messages are his without seeing them.
 */
internal class Masker(names: List<String>, ownNames: List<String> = emptyList()) {
    private val tokensByValue = HashMap<String, String>()
    private val originalsByToken = HashMap<String, String>()
    private val counts = IntArray(PlaceholderKind.entries.size)
    private val namePatterns: List<NamePattern> = buildNamePatterns(names)
    private val ownPatterns: List<NamePattern> = buildNamePatterns(ownNames)

    fun mask(text: String): String {
        var out = neutralizeBrackets(text)
        out = EMAIL.replace(out) { placeholder(PlaceholderKind.EMAIL, it.value.lowercase(), it.value) }
        out = LINK.replace(out) { placeholder(PlaceholderKind.LINK, it.value.lowercase(), it.value) }
        // Before handles, so "@name" for one of the owner's usernames still says it's the owner.
        for (name in ownPatterns) {
            out = name.pattern.replace(out) {
                placeholder(PlaceholderKind.OWNER, name.canonical.lowercase(), name.canonical)
            }
        }
        out = HANDLE.replace(out) { placeholder(PlaceholderKind.HANDLE, it.value.lowercase(), it.value) }
        out = PHONE.replace(out) { match ->
            val digits = match.value.filter { it in '0'..'9' }
            if (digits.length in 10..15) placeholder(PlaceholderKind.PHONE, digits, match.value) else match.value
        }
        for (name in namePatterns) {
            out = name.pattern.replace(out) {
                placeholder(PlaceholderKind.PERSON, name.canonical.lowercase(), name.canonical)
            }
        }
        return out
    }

    /** Puts the real values back. Placeholders this request never issued are left as they are. */
    fun unmask(text: String): String = PLACEHOLDER.replace(text) { match ->
        val id = match.groupValues[1].uppercase() + "_" + match.groupValues[2]
        originalsByToken[id] ?: match.value
    }

    /** True if the text still contains something that looks like a placeholder. */
    fun hasUnresolvedPlaceholder(text: String): Boolean = ANY_PLACEHOLDER.containsMatchIn(text)

    override fun toString(): String = "Masker(${originalsByToken.size} values hidden)"

    private fun placeholder(kind: PlaceholderKind, key: String, original: String): String {
        val mapKey = "${kind.name}:$key"
        tokensByValue[mapKey]?.let { return it }
        counts[kind.ordinal] += 1
        val id = "${kind.name}_${counts[kind.ordinal]}"
        val token = "[[$id]]"
        tokensByValue[mapKey] = token
        originalsByToken[id] = original
        return token
    }
}

private class NamePattern(val pattern: Regex, val canonical: String)

/** Each name, and each part of it, longest first, matched as whole words only. */
private fun buildNamePatterns(names: List<String>): List<NamePattern> {
    val candidates = LinkedHashMap<String, String>()
    fun add(value: String) {
        val key = value.lowercase()
        if (value.length >= 2 && key !in candidates) candidates[key] = value
    }
    for (raw in names) {
        val name = raw.trimForGateway().removePrefix("@").replace(SPACE_RUN, " ")
        add(name)
        for (part in name.split(" ")) add(part)
    }
    return candidates.values
        .sortedByDescending { it.length }
        .map { canonical ->
            val options = if (canonical.lowercase() in COMMON_WORDS) emptySet() else setOf(RegexOption.IGNORE_CASE)
            NamePattern(
                pattern = Regex("""(?<![\p{L}\p{N}_])${Regex.escape(canonical)}(?![\p{L}\p{N}_])""", options),
                canonical = canonical,
            )
        }
}

/** Stops text that already looks like a placeholder from being mistaken for one. */
private fun neutralizeBrackets(text: String): String {
    var out = text
    while ("[[" in out) out = out.replace("[[", "[ [")
    while ("]]" in out) out = out.replace("]]", "] ]")
    return out
}
