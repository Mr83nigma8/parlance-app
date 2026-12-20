package app.parlance.core.voice

/**
 * A single message authored by the owner, tagged with a usage [context] such as "dating" or
 * "friends". [toString] never reveals the message or context text.
 */
data class ContextMessage(
    val context: String,
    val text: String,
) {
    init {
        require(context.isNotBlank()) { "Context label must not be blank." }
    }

    override fun toString(): String = "ContextMessage(textLength=${text.length})"
}

/**
 * Distribution summary with quartiles (25th, 50th, 75th percentiles) for message length.
 */
data class LengthStats(
    val mean: Double,
    val q1: Double,
    val median: Double,
    val q3: Double,
    val min: Int,
    val max: Int,
) {
    companion object {
        val EMPTY = LengthStats(mean = 0.0, q1 = 0.0, median = 0.0, q3 = 0.0, min = 0, max = 0)
    }

    override fun toString(): String = "LengthStats(min=$min, max=$max)"
}

/**
 * A short recurring token (at most [StyleProfile.MAX_TOKEN_LENGTH] characters, observed in at
 * least [StyleProfile.MIN_TOKEN_MESSAGES] distinct messages) and the share of messages containing
 * it. [toString] never prints [token].
 */
data class TokenFrequency(
    val token: String,
    val messageShare: Double,
) {
    init {
        require(token.isNotBlank() && token.length <= StyleProfile.MAX_TOKEN_LENGTH) {
            "Token must be non-blank and at most ${StyleProfile.MAX_TOKEN_LENGTH} characters."
        }
        require(messageShare.isFinite() && messageShare in 0.0..1.0) {
            "messageShare must be in 0.0..1.0."
        }
    }

    override fun toString(): String = "TokenFrequency(tokenLength=${token.length})"
}

/**
 * Emoji usage rate and recurring top emoji. [toString] reveals counts only.
 */
data class EmojiHabits(
    /** Fraction of messages containing at least one emoji (0.0..1.0). */
    val messagesWithEmojiRate: Double,
    /** Mean emoji occurrences per message. */
    val meanEmojiPerMessage: Double,
    /** Recurring emoji (<= 12 chars, >= 3 distinct messages), ranked by share descending. */
    val topEmoji: List<TokenFrequency>,
) {
    companion object {
        val EMPTY = EmojiHabits(0.0, 0.0, emptyList())
    }

    override fun toString(): String = "EmojiHabits(topCount=${topEmoji.size})"
}

/**
 * Punctuation rates measured as shares of analyzed messages (0.0..1.0).
 */
data class PunctuationHabits(
    val exclamationRate: Double,
    val questionMarkRate: Double,
    val ellipsisRate: Double,
    val commaRate: Double,
    val noEndingPunctuationRate: Double,
    val endingPeriodRate: Double,
) {
    companion object {
        val EMPTY = PunctuationHabits(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    }

    override fun toString(): String = "PunctuationHabits(metrics=6)"
}

/**
 * Capitalization habits measured across analyzed messages (0.0..1.0).
 */
data class CapitalizationHabits(
    /** Share of letter-containing messages starting with a lowercase letter. */
    val lowercaseStartRate: Double,
    /** Share of multi-letter words written in ALL CAPS. */
    val allCapsWordRate: Double,
    /** Share of messages containing at least one ALL CAPS word (2+ letters). */
    val messagesWithAllCapsRate: Double,
) {
    companion object {
        val EMPTY = CapitalizationHabits(0.0, 0.0, 0.0)
    }

    override fun toString(): String = "CapitalizationHabits(metrics=3)"
}

enum class LaughStyle {
    NONE,
    HAHA,
    HEHE,
    LOL,
    LMAO,
    EMOJI,
    MIXED,
}

/**
 * Summary of how the owner laughs in text. [toString] reveals counts only.
 */
data class LaughHabits(
    /** Share of messages containing a laugh token or laugh emoji (0.0..1.0). */
    val laughMessageRate: Double,
    val primaryStyle: LaughStyle,
    /** Relative share of each observed laugh style (sums to 1.0 when laughs occur). */
    val styleShares: Map<LaughStyle, Double>,
) {
    companion object {
        val EMPTY = LaughHabits(0.0, LaughStyle.NONE, emptyMap())
    }

    override fun toString(): String = "LaughHabits(styleCount=${styleShares.size})"
}

/**
 * Learned writing-style profile for one context (for example "dating" or "friends").
 *
 * Privacy invariant: keeps no message text. The only strings retained are short tokens
 * (<= [MAX_TOKEN_LENGTH] chars) drawn from recurring emoji or curated lexicons that appeared in
 * at least [MIN_TOKEN_MESSAGES] distinct messages. [toString] reveals counts only.
 */
data class StyleProfile(
    val context: String,
    val messageCount: Int,
    val wordLength: LengthStats,
    val charLength: LengthStats,
    val sentencesPerMessage: Double,
    val emoji: EmojiHabits,
    val punctuation: PunctuationHabits,
    val capitalization: CapitalizationHabits,
    val commonGreetings: List<TokenFrequency>,
    val commonSignOffs: List<TokenFrequency>,
    val abbreviationsAndSlang: List<TokenFrequency>,
    val slangMessageRate: Double,
    val questionRate: Double,
    val laugh: LaughHabits,
    /** Rough formality score from 0.0 (very casual) to 1.0 (formal). */
    val formalityScore: Double,
) {
    init {
        require(context.isNotBlank()) { "Context label must not be blank." }
        require(messageCount >= 0) { "messageCount must be non-negative." }
        require(formalityScore.isFinite() && formalityScore in 0.0..1.0) {
            "formalityScore must be in 0.0..1.0."
        }
    }

    /**
     * Returns a short plain-English style summary for Gemini. Never contains any full message.
     * Returns an empty string when [messageCount] is 0.
     */
    fun toPromptGuidance(): String = PromptGuidanceFormatter.format(this)

    /**
     * Blends this profile with [other], giving [other] a weight in 0.0..1.0 and this profile
     * weight (1.0 - [otherWeight]).
     */
    fun blendWith(
        other: StyleProfile,
        otherWeight: Double,
        context: String = this.context,
    ): StyleProfile = StyleBlender.blend(this, other, otherWeight, context)

    override fun toString(): String =
        "StyleProfile(messageCount=$messageCount, emojiCount=${emoji.topEmoji.size}, " +
            "greetingCount=${commonGreetings.size}, signOffCount=${commonSignOffs.size}, " +
            "slangCount=${abbreviationsAndSlang.size})"

    companion object {
        const val DEFAULT_CONTEXT = "default"
        const val MAX_TOKEN_LENGTH = 12
        const val MIN_TOKEN_MESSAGES = 3

        fun empty(context: String = DEFAULT_CONTEXT): StyleProfile = StyleProfile(
            context = context.trim().ifBlank { DEFAULT_CONTEXT },
            messageCount = 0,
            wordLength = LengthStats.EMPTY,
            charLength = LengthStats.EMPTY,
            sentencesPerMessage = 0.0,
            emoji = EmojiHabits.EMPTY,
            punctuation = PunctuationHabits.EMPTY,
            capitalization = CapitalizationHabits.EMPTY,
            commonGreetings = emptyList(),
            commonSignOffs = emptyList(),
            abbreviationsAndSlang = emptyList(),
            slangMessageRate = 0.0,
            questionRate = 0.0,
            laugh = LaughHabits.EMPTY,
            formalityScore = 0.5,
        )

        fun blend(
            primary: StyleProfile,
            secondary: StyleProfile,
            secondaryWeight: Double = 0.5,
            context: String = primary.context,
        ): StyleProfile = StyleBlender.blend(primary, secondary, secondaryWeight, context)
    }
}
