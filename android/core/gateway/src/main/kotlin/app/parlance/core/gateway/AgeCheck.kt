package app.parlance.core.gateway

private const val ADULT = 18

/** The first age written in [text], such as 34 in "34, from Austin". */
fun ageIn(text: String): Int? = Regex("[0-9]{1,3}").find(text)?.value?.toInt()

/**
 * The profile gives an age under 18. When a couple shares it, either one counts: the first number is an
 * age, and a teenager's age after it is taken for one too, but not other small numbers, such as a height.
 */
fun List<ProfileDetail>.showUnder18(): Boolean = any { detail ->
    val numbers = Regex("[0-9]{1,3}").findAll(detail.text).map { it.value.toInt() }.toList()
    detail.kind == ProfileDetailKind.AGE && numbers.isNotEmpty() && (numbers.first() < ADULT || numbers.any { it in 13 until ADULT })
}

/**
 * Whether someone says, in their own words, that they're under 18, such as "I'm 16". Worked out on the
 * phone, in English, from plain statements only: "I'm 16 minutes away" and "I was 16 then" say nothing
 * about their age now. Gemini gets the same rule, for what this misses.
 */
internal fun saysUnder18(text: String): Boolean {
    val plain = text.replace('\u2019', '\'')
    return OWN_WORDS.any { it.containsMatchIn(plain) }
}

/** The same for a line of someone's profile, where an age often stands beside a name: "Robin, 17". */
internal fun profileLineSaysUnder18(line: String): Boolean {
    val plain = line.replace('\u2019', '\'').trim()
    return saysUnder18(plain) || PROFILE_LINES.any { it.containsMatchIn(plain) }
}

private val OWN_WORDS: List<Regex> = run {
    // "I feel like I'm 16" isn't a statement of age.
    val iAm = """(?<!\blike )(?<!\bif )(?<!\bwhen )(?<!\bthink )\b(?:i'?m|i am)\s+(?:(?:only|just|still|actually)\s+)?"""
    // Nothing but the age: the message or its clause ends there.
    val end = """\s*(?:$|[!?;)\n]|[.,](?!\s*\d)|(?:and|but|so|btw|lol|haha|though|tho|rn|now)\b)"""
    listOf(
        """$iAm(?:[5-9]|1[0-7])\s*(?:(?:years?|yrs?)[ -]?old\b|y/?o\b)""",
        """${iAm}1[1-7]$end""",
        """${iAm}(?:turning|almost|nearly) 18(?:$end|\s+(?:next|in|this|on|soon)\b)""",
        """${iAm}not (?:(?:even|yet|quite) 18|18 yet)\b""",
        """$iAm(?:under ?18|under ?aged?|a minor)$end""",
        """$iAm(?:a )?(?:freshman|sophomore|junior|senior) in high ?school\b""",
        """${iAm}in (?:the )?(?:(?:[6-9]|1[0-2])th|sixth|seventh|eighth|ninth|tenth|eleventh|twelfth) grade\b""",
        """${iAm}in (?:middle|high) ?school$end""",
        // "17/f/tx"
        """^\W*(?:1[1-7]\s*/\s*[mf]|[mf]\s*/\s*1[1-7])\b""",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }
}

private val PROFILE_LINES: List<Regex> = listOf(
    // A name and an age, but not "My son, 12".
    """^(?!(?:my|our|his|her|their|son|daughter|kids?|boy|girl|ages?|since|from|at)\b)\p{L}[\p{L}'-]{0,24}(?: \p{L}[\p{L}'.-]{0,24})?, ?1[1-7]$""",
    """^age ?[:\-]? ?1[1-7]$""",
    """^1[1-7] ?(?:(?:years?|yrs?)[ -]?old|y/?o)$""",
).map { Regex(it, RegexOption.IGNORE_CASE) }
