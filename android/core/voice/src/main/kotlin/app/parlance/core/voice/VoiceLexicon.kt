package app.parlance.core.voice

/**
 * Pure-JVM text analysis utilities and closed lexicons for X Voice.
 * Every lexicon token is at most [StyleProfile.MAX_TOKEN_LENGTH] (12) characters so private text
 * from messages cannot enter a [StyleProfile].
 */
internal object VoiceLexicon {
    private const val ZWJ = 0x200D
    private const val VARIATION_EMOJI = 0xFE0F
    private const val VARIATION_TEXT = 0xFE0E
    private const val KEYCAP_COMBINING = 0x20E3

    // Checked longest-first at the start of a message. Every entry is <= 12 chars.
    val MULTI_WORD_GREETINGS: List<String> = listOf(
        "good morning",
        "good evening",
        "hey there",
        "hi there",
        "what's up",
        "whats up",
        "how's it",
        "hows it",
    )

    val SINGLE_WORD_GREETINGS: Set<String> = setOf(
        "hey",
        "heyy",
        "hi",
        "hii",
        "hiya",
        "hello",
        "yo",
        "sup",
        "howdy",
        "morning",
        "evening",
        "gm",
        "hola",
        "aloha",
        "greetings",
    )

    // Checked longest-first at the end of a message. Every entry is <= 12 chars.
    val MULTI_WORD_SIGN_OFFS: List<String> = listOf(
        "sweet dreams",
        "night night",
        "good night",
        "talk later",
        "talk soon",
        "take care",
        "thank you",
        "catch ya",
        "have fun",
        "miss you",
        "love you",
        "love ya",
        "see you",
        "see ya",
        "my best",
    )

    val SINGLE_WORD_SIGN_OFFS: Set<String> = setOf(
        "bye",
        "byee",
        "later",
        "laters",
        "cya",
        "ttyl",
        "ttys",
        "gn",
        "goodnight",
        "night",
        "nite",
        "cheers",
        "thanks",
        "thx",
        "best",
        "xoxo",
        "xo",
        "peace",
        "ciao",
        "adios",
    )

    // Curated texting abbreviations and slang (every entry is <= 12 chars).
    val SLANG_AND_ABBREVIATIONS: Set<String> = setOf(
        "lol", "lmao", "lmfao", "rofl", "haha", "hahaha", "hehe", "hihi",
        "u", "ur", "r", "ya", "yea", "yeah", "yep", "yup", "nah", "nope",
        "k", "kk", "ok", "omg", "omfg", "wtf", "wth", "af", "asf",
        "ngl", "tbh", "imo", "imho", "idk", "idc", "ikr", "irl", "btw", "fyi",
        "smh", "fomo", "goat", "rn", "fr", "frfr", "brb", "gtg", "g2g", "ttyl",
        "ttys", "omw", "otw", "wyd", "wbu", "hbu", "hmu", "lmk", "nvm", "np",
        "yw", "ty", "tysm", "thx", "pls", "plz", "sry", "srry", "jk", "bc",
        "cuz", "cos", "tho", "thru", "abt", "msg", "txt", "pic", "pics", "def",
        "prob", "probs", "totes", "srsly", "obvs", "bday", "wknd", "tmrw",
        "wdym", "wym", "iykyk", "mb", "myb", "gg", "w/",
        "gonna", "wanna", "gotta", "kinda", "sorta", "dunno", "lemme", "gimme",
        "ain't", "aint", "y'all", "yall", "lowkey", "highkey", "vibe", "vibes",
        "chill", "dope", "legit", "bet", "lit", "sus", "salty", "bro", "dude",
        "fam", "babe", "bestie", "homie",
    )

    val LAUGH_SLANG_TOKENS: Set<String> = setOf("lol", "lmao", "lmfao", "rofl", "haha", "hahaha", "hehe", "hihi")

    private val LAUGH_EMOJIS: Set<String> = setOf("😂", "🤣", "😆", "😹")

    private val HAHA_REGEX = Regex("^(?:a?ha){2,}h?$")
    private val HEHE_REGEX = Regex("^(?:he){2,}h?$|^(?:hi){2,}$")
    private val LOL_REGEX = Regex("^lo+l+z?$")
    private val LMAO_REGEX = Regex("^(?:lmf?ao+|rofl+)$")

    private val WORD_REGEX = Regex("[\\p{L}\\p{N}]+(?:['’\\-][\\p{L}\\p{N}]+)*|w/(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    private val ELLIPSIS_REGEX = Regex("\\.{3,}|…")
    private val ABBREV_DOT_REGEX = Regex("\\b(?:mr|mrs|ms|dr|prof|sr|jr|st|vs|etc|e\\.g|i\\.e|u\\.s)\\.", RegexOption.IGNORE_CASE)
    private val DECIMAL_REGEX = Regex("\\d\\.\\d")
    private val TERMINAL_RUN_REGEX = Regex("[.!?…]+")

    private val QUESTION_SHORTHAND = setOf("wyd", "wbu", "hbu", "wdym", "wym")
    private val QUESTION_START_AUX = Regex(
        "^(?:are|were|do|did|does|can|could|would|will|have|has|is|should)\\s+(?:you|u|we|they|he|she|it|there)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val QUESTION_START_WH = Regex(
        "^(?:(?:what|where|when|why|how)\\s+(?:are|is|was|were|do|did|does|can|could|would|will|time|about|r|u)\\b|(?:what's|whats|how's|hows|where's|wheres|when's|whens)\\b)",
        RegexOption.IGNORE_CASE,
    )

    fun normalizeApostrophes(text: String): String = text.replace('’', '\'').replace('‘', '\'')

    fun extractWords(text: String): List<String> =
        WORD_REGEX.findAll(text).map { it.value }.toList()

    fun normalizeGreetingToken(word: String): String {
        val lower = normalizeApostrophes(word.lowercase())
        return when {
            lower.matches(Regex("^heyy{2,}$")) -> "heyy"
            lower.matches(Regex("^hii{2,}$")) -> "hii"
            else -> lower
        }
    }

    fun normalizeSignOffToken(word: String): String {
        val lower = normalizeApostrophes(word.lowercase())
        return when {
            lower.matches(Regex("^byee{2,}$")) -> "byee"
            else -> lower
        }
    }

    fun normalizeSlangToken(word: String): String? {
        val lower = normalizeApostrophes(word.lowercase())
        return when {
            lower in SLANG_AND_ABBREVIATIONS -> lower
            HAHA_REGEX.matches(lower) -> if (lower.length <= 5) "haha" else "hahaha"
            HEHE_REGEX.matches(lower) -> "hehe"
            LOL_REGEX.matches(lower) -> "lol"
            LMAO_REGEX.matches(lower) -> if (lower.startsWith("rofl")) "rofl" else "lmao"
            else -> null
        }
    }

    fun classifyLaughWord(word: String): LaughStyle? {
        val lower = normalizeApostrophes(word.lowercase())
        return when {
            HAHA_REGEX.matches(lower) -> LaughStyle.HAHA
            HEHE_REGEX.matches(lower) -> LaughStyle.HEHE
            LOL_REGEX.matches(lower) -> LaughStyle.LOL
            LMAO_REGEX.matches(lower) -> LaughStyle.LMAO
            else -> null
        }
    }

    fun isLaughEmoji(emoji: String): Boolean {
        val stripped = emoji.replace("\uFE0F", "")
        return emoji in LAUGH_EMOJIS || stripped in LAUGH_EMOJIS
    }

    fun detectGreeting(words: List<String>): String? {
        if (words.isEmpty()) return null
        if (words.size >= 2) {
            val pair = "${normalizeGreetingToken(words[0])} ${normalizeGreetingToken(words[1])}"
            if (pair in MULTI_WORD_GREETINGS) return pair
        }
        val first = normalizeGreetingToken(words[0])
        return if (first in SINGLE_WORD_GREETINGS) first else null
    }

    fun detectSignOff(words: List<String>): String? {
        if (words.isEmpty()) return null
        if (words.size >= 2) {
            val pair = "${normalizeSignOffToken(words[words.size - 2])} ${normalizeSignOffToken(words.last())}"
            if (pair in MULTI_WORD_SIGN_OFFS) return pair
        }
        val last = normalizeSignOffToken(words.last())
        return if (last in SINGLE_WORD_SIGN_OFFS) last else null
    }

    fun hasEllipsis(text: String): Boolean = ELLIPSIS_REGEX.containsMatchIn(text)

    fun isQuestion(text: String, words: List<String>): Boolean {
        if ('?' in text) return true
        for (word in words) {
            if (normalizeApostrophes(word.lowercase()) in QUESTION_SHORTHAND) return true
        }
        // Strip an optional leading greeting word ("hey ", "hi ") before checking question syntax.
        var body = normalizeApostrophes(text.trim())
            .trimStart { !it.isLetterOrDigit() }
        val leadingGreeting = detectGreeting(words)
        if (leadingGreeting != null && body.lowercase().startsWith(leadingGreeting)) {
            body = body.drop(leadingGreeting.length).trimStart { !it.isLetterOrDigit() }
        }
        if (body.isEmpty()) return false
        return QUESTION_START_AUX.containsMatchIn(body) || QUESTION_START_WH.containsMatchIn(body)
    }

    fun countSentences(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0

        val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var total = 0
        for (line in lines) {
            // Mask common abbreviations and decimals so periods inside them don't split sentences.
            val cleaned = DECIMAL_REGEX.replace(ABBREV_DOT_REGEX.replace(line, "abbr"), "0_0")
            val parts = TERMINAL_RUN_REGEX.split(cleaned)
                .map { it.trim() }
                .filter { part -> part.any { it.isLetterOrDigit() } }
            total += if (parts.isEmpty()) 1 else parts.size
        }
        return maxOf(1, total)
    }

    /**
     * Inspects ending punctuation after ignoring trailing whitespace, emojis and closing quotes.
     * Returns (noEndingPunctuation, endsWithSinglePeriod).
     */
    fun classifyEndingPunctuation(text: String): Pair<Boolean, Boolean> {
        val withoutTrailingEmojis = stripTrailingEmojisAndSpace(text)
        if (withoutTrailingEmojis.isEmpty()) return true to false

        val last = withoutTrailingEmojis.last()
        return when {
            last == '…' -> false to false
            last == '!' || last == '?' -> false to false
            last == '.' -> {
                val isEllipsisEnd = withoutTrailingEmojis.length >= 2 &&
                    withoutTrailingEmojis[withoutTrailingEmojis.length - 2] == '.'
                false to !isEllipsisEnd
            }
            else -> true to false
        }
    }

    private fun stripTrailingEmojisAndSpace(text: String): String {
        val clusters = extractEmojiRanges(text)
        var end = text.length
        while (end > 0) {
            val ch = text[end - 1]
            if (ch.isWhitespace() || ch == '"' || ch == '\'' || ch == '”' || ch == '’' || ch == ')' || ch == ']') {
                end--
                continue
            }
            val matchingRange = clusters.lastOrNull { it.last + 1 == end }
            if (matchingRange != null) {
                end = matchingRange.first
                continue
            }
            break
        }
        return text.substring(0, end)
    }

    fun extractEmojis(text: String): List<String> =
        extractEmojiRanges(text)
            .map { range -> text.substring(range.first, range.last + 1) }
            .filter { it.length <= StyleProfile.MAX_TOKEN_LENGTH }

    private fun extractEmojiRanges(text: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        var i = 0
        val len = text.length
        while (i < len) {
            val cp = Character.codePointAt(text, i)
            val cpLen = Character.charCount(cp)

            // Keycap emoji sequence: [0-9#*] + optional FE0F + 20E3.
            if (cp == '#'.code || cp == '*'.code || cp in '0'.code..'9'.code) {
                var next = i + cpLen
                if (next < len && Character.codePointAt(text, next) == VARIATION_EMOJI) {
                    next += Character.charCount(VARIATION_EMOJI)
                }
                if (next < len && Character.codePointAt(text, next) == KEYCAP_COMBINING) {
                    val end = next + Character.charCount(KEYCAP_COMBINING)
                    ranges.add(i until end)
                    i = end
                    continue
                }
            }

            // Regional indicator pair (flags).
            if (isRegionalIndicator(cp)) {
                val next = i + cpLen
                if (next < len && isRegionalIndicator(Character.codePointAt(text, next))) {
                    val end = next + Character.charCount(Character.codePointAt(text, next))
                    ranges.add(i until end)
                    i = end
                    continue
                }
            }

            if (isBaseEmoji(cp)) {
                var end = i + cpLen
                if (end < len && Character.codePointAt(text, end) == VARIATION_TEXT) {
                    // Explicit text presentation selector — treat as plain symbol, not emoji.
                    i = end + Character.charCount(VARIATION_TEXT)
                    continue
                }
                end = consumeEmojiModifiers(text, end)
                while (end < len && Character.codePointAt(text, end) == ZWJ) {
                    val afterZwj = end + Character.charCount(ZWJ)
                    if (afterZwj < len) {
                        val nextCp = Character.codePointAt(text, afterZwj)
                        if (isBaseEmoji(nextCp)) {
                            end = consumeEmojiModifiers(text, afterZwj + Character.charCount(nextCp))
                            continue
                        }
                    }
                    break
                }
                ranges.add(i until end)
                i = end
                continue
            }

            i += cpLen
        }
        return ranges
    }

    private fun consumeEmojiModifiers(text: String, start: Int): Int {
        var idx = start
        val len = text.length
        while (idx < len) {
            val cp = Character.codePointAt(text, idx)
            if (cp == VARIATION_EMOJI || isSkinTone(cp)) {
                idx += Character.charCount(cp)
            } else {
                break
            }
        }
        return idx
    }

    private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

    private fun isSkinTone(cp: Int): Boolean = cp in 0x1F3FB..0x1F3FF

    private fun isBaseEmoji(cp: Int): Boolean = when (cp) {
        in 0x1F300..0x1FAFF -> true
        in 0x1F000..0x1F02F -> true
        in 0x1F0A0..0x1F0FF -> true
        in 0x2600..0x27BF -> true
        in 0x231A..0x231B -> true
        in 0x23E9..0x23F3 -> true
        in 0x23F8..0x23FA -> true
        in 0x2B50..0x2B55 -> true
        0x2934, 0x2935, 0x3030, 0x303D, 0x3297, 0x3299 -> true
        else -> false
    }
}
