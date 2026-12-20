package app.parlance.core.biocheck

import java.util.Locale

enum class Severity { INFO, CAUTION }

/** Zero-based UTF-16 offsets for highlighting in the original Kotlin string. */
data class Span(val start: Int, val endExclusive: Int)

enum class TipKind(val severity: Severity, val reason: String, internal val penalty: Int) {
    OVER_LIMIT(Severity.CAUTION, "Trim the highlighted part to fit the limit.", 30),
    CLICHE(Severity.INFO, "A small example from your life could make this phrase yours.", 9),
    NEGATIVITY(Severity.INFO, "Try describing what you enjoy instead.", 10),
    DEMAND(Severity.CAUTION, "A preference can sound more welcoming than a rule.", 12),
    GENERIC_LIST(Severity.INFO, "One example could show these qualities in action.", 12),
    NO_REPLY_HOOK(Severity.INFO, "A question or a favorite activity gives someone a place to start.", 18),
    CONTACT(Severity.CAUTION, "Consider leaving contact details off your public profile.", 30),
    ALL_CAPS(Severity.INFO, "Mixed case can make this easier to read.", 8),
    EMOJI_SPAM(Severity.INFO, "A few favorite emoji may be easier to follow.", 6),
    WALL_OF_TEXT(Severity.INFO, "A line break could make this easier to read.", 8),
}

data class Tip(val kind: TipKind, val spans: List<Span>) {
    val severity get() = kind.severity
    val reason get() = kind.reason
}

data class BioReport(val tips: List<Tip>, val readiness: Int, val specificity: Int) {
    val reasons get() = tips.map { it.reason }
}

object BioChecker {
    private val word = Regex("""[\p{L}\p{M}]+(?:['’][\p{L}\p{M}]+)*+|\p{N}+""")
    private val grapheme = Regex("""\X""")
    private val contact = Regex(
        """(?<![\p{L}\p{N}_.+-])[\p{L}\p{N}_.+-]+@[\p{L}\p{N}-]+(?:\.[\p{L}\p{N}-]+)+""" +
            """|(?<![\p{L}\p{N}_@])@[\p{L}\p{N}_]+(?:[.-][\p{L}\p{N}_]+)*""" +
            """|(?i)\b(?:snap(?:chat)?|insta(?:gram)?|ig|telegram|whatsapp)\s*:\s*@?[\w.-]*""" +
            """|(?<![\p{L}\p{N}])(?:\+?\(?\p{Nd}[ ()\u00a0.\-]{0,3}){6,14}\p{Nd}(?![\p{L}\p{N}])""",
    )

    private fun phrases(terms: String): Regex {
        val alternatives = terms.trimIndent().lines().flatMap { it.split('|') }.sortedByDescending { it.length }
            .joinToString("|") { phrase ->
                phrase.split(" ").joinToString("""[\s,;–—-]+""") { it.replace("'", "['’]") }
            }
        return Regex("""(?<![\p{L}\p{N}_])(?:$alternatives)(?![\p{L}\p{N}_])""", RegexOption.IGNORE_CASE)
    }

    private val cliches = phrases("""
        partner in crime|love to laugh|fluent in sarcasm|work hard play hard
        here for a good time|not a long time|live laugh love|just ask
        good vibes only|no bad vibes|looking for my other half|looking for my person
        equally comfortable|adventure awaits|go with the flow|it is what it is
        living my best life|easy going|down to earth|open book
        long walks on the beach|love to travel|my friends would say|can make me laugh
        make me laugh|catch flights not feelings|looking for something real|family oriented
        my dog is my best friend|tired of the games|new to this|giving this a try
        pineapple on pizza|tacos and margaritas|food is my love language|the way to my heart
        spontaneous adventures|looking for my better half|willing to lie about how we met|swipe right if
        life is too short|life's too short|don't take myself too seriously|sarcasm is my second language
        looking for a partner in crime|love a good adventure|glass half full|see where it goes
        hopeless romantic|old soul|living life to the fullest|better in person
    """)
    private val negative = phrases("""
        no drama|no games|no liars|no hookups|no time wasters|no cheaters
        hate this app|hate dating apps|tired of games|sick of dating|don't waste my time|no fake people
    """)
    private val demands = phrases("""
        swipe left if|don't message me if|do not message me if|you must|you better
        must be|must have|don't bother if|don't swipe right if|only message me if|need not apply
    """)
    private val generic = words("""
        nice kind funny loyal honest smart adventurous easygoing friendly caring outgoing genuine
        fun loving positive ambitious sweet happy independent passionate thoughtful spontaneous confident
        laidback chill creative active respectful trustworthy generous energetic driven humble romantic
        compassionate openminded hardworking intelligent goofy sincere curious
    """)
    private val concrete = words("""
        hikes hiking hike mountains mountain trail trails camping tent kayak kayaking lake river ocean beach
        surf surfing cycling climbing running marathon bike bikes soccer tennis basketball baseball football
        hockey golf pickleball yoga bouldering gym chess boardgames puzzles crossword trivia karaoke games
        cats cat dogs dog puppy rescue pets corgi labrador coffee espresso latte tea brunch pizza pasta
        ramen sushi tacos taco sourdough baking bread baker curry pancakes waffles dumplings pie cupcakes
        cooking cook kitchen recipes markets market garden gardening flowers plants roses orchids tomatoes
        museum museums art ceramics pottery painting drawing sketching watercolor photography camera books
        bookstore book library poetry novels comics vinyl jazz concerts concert guitar piano violin band
        salsa swing dancing dance festivals festival movies film cinema comedy theater theatre knitting
        woodworking coach teacher nurse engineer chef design coding volunteer volunteering shelter
        park parks train trains waterfall waterfalls winery neighborhood coast city beaches roadtrip
        stargazing astronomy backpacking origami crochet sunday sundays saturday saturdays
    """)

    private fun words(s: String) = s.trim().split(Regex("\\s+")).toSet()
    private fun MatchResult.span() = Span(range.first, range.last + 1)
    private fun Span.overlaps(other: Span) = start < other.endExclusive && other.start < endExclusive

    private fun emoji(value: String): Boolean {
        val first = value.codePointAt(0)
        return first in 0x1F000..0x1FAFF || first in 0x2600..0x27BF ||
            '\uFE0F' in value || '\u20E3' in value
    }

    /** [limit] counts Unicode code points. Highlight spans always refer to the original text. */
    fun check(text: String, limit: Int): BioReport {
        require(limit >= 0)
        val tips = mutableListOf<Tip>()
        val full = Span(0, text.length)
        fun note(kind: TipKind, spans: List<Span>) {
            if (spans.isNotEmpty()) tips += Tip(kind, spans)
        }
        val size = text.codePointCount(0, text.length)
        if (size > limit) note(TipKind.OVER_LIMIT, listOf(Span(text.offsetByCodePoints(0, limit), text.length)))

        val contacts = contact.findAll(text).map { it.span() }.toList()
        note(TipKind.CONTACT, contacts)
        note(TipKind.CLICHE, cliches.findAll(text).map { it.span() }.toList())
        note(TipKind.NEGATIVITY, negative.findAll(text).map { it.span() }.toList())
        note(TipKind.DEMAND, demands.findAll(text).map { it.span() }.toList())

        // A phone number, handle or email should never raise the specificity estimate.
        val descriptors = mutableListOf<Span>()
        val details = mutableSetOf<String>()
        var previous = ""
        var contactIndex = 0
        var total = 0
        for (match in word.findAll(text)) {
            val span = match.span()
            while (contactIndex < contacts.size && contacts[contactIndex].endExclusive <= span.start) contactIndex++
            if (contactIndex < contacts.size && contacts[contactIndex].overlaps(span)) continue
            val token = match.value.lowercase(Locale.ROOT)
            if (token in generic) descriptors += span
            val place = previous in placePrefixes && match.value.first().isUpperCase() && token.length > 1
            if (token in concrete || token.first().isDigit() || place) details += token
            previous = token
            total++
        }
        if (details.isEmpty()) {
            if (descriptors.size >= 3) note(TipKind.GENERIC_LIST, descriptors)
            if ('?' !in text && '？' !in text) note(TipKind.NO_REPLY_HOOK, listOf(full))
        }
        val caps = uppercase.findAll(text).filter { match ->
            val letters = match.value.count { it.isLetter() }
            letters >= 8 || (letters >= 5 && match.value.trim().contains(' '))
        }.map { it.span() }.toList()
        note(TipKind.ALL_CAPS, caps)

        val icons = mutableListOf<Span>()
        val repeated = mutableListOf<Span>()
        var run = 0
        for (cluster in grapheme.findAll(text)) {
            if (emoji(cluster.value)) {
                icons += cluster.span()
                run++
                if (run == 4) repeated += icons.takeLast(4)
                if (run > 4) repeated += cluster.span()
            } else if (cluster.value.isNotBlank()) run = 0
        }
        note(TipKind.EMOJI_SPAM, if (icons.size >= 8) icons else repeated)
        if (size >= 300 && '\n' !in text && '\r' !in text) note(TipKind.WALL_OF_TEXT, listOf(full))

        val specificity = (100 * details.size.toLong() / maxOf(3, total / 4)).coerceAtMost(100).toInt()
        val score = if (text.isBlank()) 0 else (100 - tips.sumOf { it.kind.penalty }).coerceAtLeast(0)
        return BioReport(tips, score, specificity)
    }

    private val placePrefixes = setOf("in", "at", "near", "from", "around", "visiting")
    private val uppercase = Regex("""(?<!\p{L})\p{Lu}++(?!\p{L})(?:[ \t]++\p{Lu}++(?!\p{L}))*+""")
}
