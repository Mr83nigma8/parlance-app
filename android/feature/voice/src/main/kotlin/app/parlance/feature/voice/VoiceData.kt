package app.parlance.feature.voice

import app.parlance.core.voice.CapitalizationHabits
import app.parlance.core.voice.EmojiHabits
import app.parlance.core.voice.LaughHabits
import app.parlance.core.voice.LaughStyle
import app.parlance.core.voice.LengthStats
import app.parlance.core.voice.PunctuationHabits
import app.parlance.core.voice.StyleProfile
import app.parlance.core.voice.TokenFrequency
import java.util.Locale
import kotlinx.serialization.Serializable

/** Traits shown to the owner in plain words that can be individually removed if wrong. */
@Serializable
enum class VoiceTraitKey {
    LENGTH,
    TONE,
    LOWERCASE,
    ALL_CAPS,
    GREETINGS,
    SIGN_OFFS,
    LAUGH,
    SLANG,
    EMOJI,
    ENDING_PUNCTUATION,
    EXCLAMATIONS,
    ELLIPSES,
    QUESTIONS,
}

/** Built-in starting styles; the owner can also create custom styles up to [MAX_STYLE_NAME_LENGTH] chars. */
internal object VoicePresets {
    const val DATING_KEY = "dating"
    const val DATING_LABEL = "Dating"
    const val FRIENDS_KEY = "friends"
    const val FRIENDS_LABEL = "Friends"
    const val MAX_STYLE_NAME_LENGTH = 30
    const val MAX_STYLES = 12

    fun normalizeKey(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    fun defaultLabelForKey(key: String): String = when (normalizeKey(key)) {
        DATING_KEY -> DATING_LABEL
        FRIENDS_KEY -> FRIENDS_LABEL
        else -> key.trim().replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
        }
    }
}

/**
 * Full encrypted X Voice store payload. Holds only aggregate style profiles, suppressed trait keys,
 * and the pause/active flags — never raw message text, names, or file paths.
 */
@Serializable
internal data class StoredVoiceLibrary(
    val schemaVersion: Int = 1,
    val paused: Boolean = false,
    val activeStyleKey: String? = null,
    val styles: List<StoredVoiceStyle> = emptyList(),
    /** He lets Parlance learn from the replies he uses. */
    val learnFromUse: Boolean = false,
    /** How often he used an idea in each tone. */
    val usedTones: Map<String, Int> = emptyMap(),
) {
    override fun toString(): String =
        "StoredVoiceLibrary(v=$schemaVersion, paused=$paused, styles=${styles.size})"
}

/** One saved writing style (for example Dating or Friends) and any traits the owner removed. */
@Serializable
internal data class StoredVoiceStyle(
    val key: String,
    val label: String,
    val profile: StoredStyleProfile,
    val suppressedTraits: Set<VoiceTraitKey> = emptySet(),
) {
    fun toStyleProfile(): StyleProfile = profile.toStyleProfile(context = key)

    override fun toString(): String =
        "StoredVoiceStyle(messages=${profile.messageCount}, suppressed=${suppressedTraits.size})"
}

@Serializable
internal data class StoredLengthStats(
    val mean: Double = 0.0,
    val q1: Double = 0.0,
    val median: Double = 0.0,
    val q3: Double = 0.0,
    val min: Int = 0,
    val max: Int = 0,
) {
    fun toLengthStats(): LengthStats = LengthStats(mean, q1, median, q3, min, max)

    companion object {
        fun from(stats: LengthStats) = StoredLengthStats(
            mean = stats.mean,
            q1 = stats.q1,
            median = stats.median,
            q3 = stats.q3,
            min = stats.min,
            max = stats.max,
        )
    }
}

@Serializable
internal data class StoredTokenFrequency(
    val token: String,
    val messageShare: Double,
) {
    fun toTokenFrequency(): TokenFrequency? {
        if (token.isBlank() || token.length > StyleProfile.MAX_TOKEN_LENGTH) return null
        if (!messageShare.isFinite() || messageShare !in 0.0..1.0) return null
        return TokenFrequency(token, messageShare)
    }

    override fun toString(): String = "StoredTokenFrequency(len=${token.length})"

    companion object {
        fun from(freq: TokenFrequency) = StoredTokenFrequency(freq.token, freq.messageShare)
    }
}

@Serializable
internal data class StoredEmojiHabits(
    val messagesWithEmojiRate: Double = 0.0,
    val meanEmojiPerMessage: Double = 0.0,
    val topEmoji: List<StoredTokenFrequency> = emptyList(),
) {
    fun toEmojiHabits(): EmojiHabits = EmojiHabits(
        messagesWithEmojiRate = messagesWithEmojiRate.coerceIn(0.0, 1.0),
        meanEmojiPerMessage = meanEmojiPerMessage.coerceAtLeast(0.0),
        topEmoji = topEmoji.mapNotNull { it.toTokenFrequency() },
    )

    override fun toString(): String = "StoredEmojiHabits(top=${topEmoji.size})"

    companion object {
        fun from(habits: EmojiHabits) = StoredEmojiHabits(
            messagesWithEmojiRate = habits.messagesWithEmojiRate,
            meanEmojiPerMessage = habits.meanEmojiPerMessage,
            topEmoji = habits.topEmoji.map(StoredTokenFrequency::from),
        )
    }
}

@Serializable
internal data class StoredPunctuationHabits(
    val exclamationRate: Double = 0.0,
    val questionMarkRate: Double = 0.0,
    val ellipsisRate: Double = 0.0,
    val commaRate: Double = 0.0,
    val noEndingPunctuationRate: Double = 0.0,
    val endingPeriodRate: Double = 0.0,
) {
    fun toPunctuationHabits(): PunctuationHabits = PunctuationHabits(
        exclamationRate = exclamationRate.coerceIn(0.0, 1.0),
        questionMarkRate = questionMarkRate.coerceIn(0.0, 1.0),
        ellipsisRate = ellipsisRate.coerceIn(0.0, 1.0),
        commaRate = commaRate.coerceIn(0.0, 1.0),
        noEndingPunctuationRate = noEndingPunctuationRate.coerceIn(0.0, 1.0),
        endingPeriodRate = endingPeriodRate.coerceIn(0.0, 1.0),
    )

    companion object {
        fun from(habits: PunctuationHabits) = StoredPunctuationHabits(
            exclamationRate = habits.exclamationRate,
            questionMarkRate = habits.questionMarkRate,
            ellipsisRate = habits.ellipsisRate,
            commaRate = habits.commaRate,
            noEndingPunctuationRate = habits.noEndingPunctuationRate,
            endingPeriodRate = habits.endingPeriodRate,
        )
    }
}

@Serializable
internal data class StoredCapitalizationHabits(
    val lowercaseStartRate: Double = 0.0,
    val allCapsWordRate: Double = 0.0,
    val messagesWithAllCapsRate: Double = 0.0,
) {
    fun toCapitalizationHabits(): CapitalizationHabits = CapitalizationHabits(
        lowercaseStartRate = lowercaseStartRate.coerceIn(0.0, 1.0),
        allCapsWordRate = allCapsWordRate.coerceIn(0.0, 1.0),
        messagesWithAllCapsRate = messagesWithAllCapsRate.coerceIn(0.0, 1.0),
    )

    companion object {
        fun from(habits: CapitalizationHabits) = StoredCapitalizationHabits(
            lowercaseStartRate = habits.lowercaseStartRate,
            allCapsWordRate = habits.allCapsWordRate,
            messagesWithAllCapsRate = habits.messagesWithAllCapsRate,
        )
    }
}

@Serializable
internal data class StoredLaughHabits(
    val laughMessageRate: Double = 0.0,
    val primaryStyle: String = LaughStyle.NONE.name,
    val styleShares: Map<String, Double> = emptyMap(),
) {
    fun toLaughHabits(): LaughHabits {
        val style = LaughStyle.entries.firstOrNull { it.name == primaryStyle } ?: LaughStyle.NONE
        val mappedShares = buildMap {
            for ((name, share) in styleShares) {
                val parsed = LaughStyle.entries.firstOrNull { it.name == name } ?: continue
                if (share.isFinite() && share in 0.0..1.0) put(parsed, share)
            }
        }
        return LaughHabits(
            laughMessageRate = laughMessageRate.coerceIn(0.0, 1.0),
            primaryStyle = style,
            styleShares = mappedShares,
        )
    }

    override fun toString(): String = "StoredLaughHabits(styles=${styleShares.size})"

    companion object {
        fun from(habits: LaughHabits) = StoredLaughHabits(
            laughMessageRate = habits.laughMessageRate,
            primaryStyle = habits.primaryStyle.name,
            styleShares = habits.styleShares.mapKeys { it.key.name },
        )
    }
}

/** Serializable mirror of `:core:voice`'s [StyleProfile]. Keeps no raw message text. */
@Serializable
internal data class StoredStyleProfile(
    val messageCount: Int = 0,
    val wordLength: StoredLengthStats = StoredLengthStats(),
    val charLength: StoredLengthStats = StoredLengthStats(),
    val sentencesPerMessage: Double = 0.0,
    val emoji: StoredEmojiHabits = StoredEmojiHabits(),
    val punctuation: StoredPunctuationHabits = StoredPunctuationHabits(),
    val capitalization: StoredCapitalizationHabits = StoredCapitalizationHabits(),
    val commonGreetings: List<StoredTokenFrequency> = emptyList(),
    val commonSignOffs: List<StoredTokenFrequency> = emptyList(),
    val abbreviationsAndSlang: List<StoredTokenFrequency> = emptyList(),
    val slangMessageRate: Double = 0.0,
    val questionRate: Double = 0.0,
    val laugh: StoredLaughHabits = StoredLaughHabits(),
    val formalityScore: Double = 0.5,
) {
    fun toStyleProfile(context: String): StyleProfile = StyleProfile(
        context = context.trim().ifBlank { StyleProfile.DEFAULT_CONTEXT },
        messageCount = messageCount.coerceAtLeast(0),
        wordLength = wordLength.toLengthStats(),
        charLength = charLength.toLengthStats(),
        sentencesPerMessage = sentencesPerMessage.coerceAtLeast(0.0),
        emoji = emoji.toEmojiHabits(),
        punctuation = punctuation.toPunctuationHabits(),
        capitalization = capitalization.toCapitalizationHabits(),
        commonGreetings = commonGreetings.mapNotNull { it.toTokenFrequency() },
        commonSignOffs = commonSignOffs.mapNotNull { it.toTokenFrequency() },
        abbreviationsAndSlang = abbreviationsAndSlang.mapNotNull { it.toTokenFrequency() },
        slangMessageRate = slangMessageRate.coerceIn(0.0, 1.0),
        questionRate = questionRate.coerceIn(0.0, 1.0),
        laugh = laugh.toLaughHabits(),
        formalityScore = formalityScore.coerceIn(0.0, 1.0),
    )

    override fun toString(): String =
        "StoredStyleProfile(messages=$messageCount, emoji=${emoji.topEmoji.size}, " +
            "greetings=${commonGreetings.size}, signOffs=${commonSignOffs.size}, slang=${abbreviationsAndSlang.size})"

    companion object {
        fun from(profile: StyleProfile): StoredStyleProfile = StoredStyleProfile(
            messageCount = profile.messageCount,
            wordLength = StoredLengthStats.from(profile.wordLength),
            charLength = StoredLengthStats.from(profile.charLength),
            sentencesPerMessage = profile.sentencesPerMessage,
            emoji = StoredEmojiHabits.from(profile.emoji),
            punctuation = StoredPunctuationHabits.from(profile.punctuation),
            capitalization = StoredCapitalizationHabits.from(profile.capitalization),
            commonGreetings = profile.commonGreetings.map(StoredTokenFrequency::from),
            commonSignOffs = profile.commonSignOffs.map(StoredTokenFrequency::from),
            abbreviationsAndSlang = profile.abbreviationsAndSlang.map(StoredTokenFrequency::from),
            slangMessageRate = profile.slangMessageRate,
            questionRate = profile.questionRate,
            laugh = StoredLaughHabits.from(profile.laugh),
            formalityScore = profile.formalityScore,
        )
    }
}
