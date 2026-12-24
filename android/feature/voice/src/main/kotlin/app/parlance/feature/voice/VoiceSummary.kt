package app.parlance.feature.voice

import app.parlance.core.voice.LaughStyle
import app.parlance.core.voice.StyleProfile

/** One plain-language trait shown to the owner with a Remove action. */
internal data class VoiceTrait(
    val key: VoiceTraitKey,
    val label: String,
) {
    override fun toString(): String = "VoiceTrait(key=$key)"
}

/**
 * Turns a learned [StyleProfile] (minus any traits the owner removed) into plain-English chips,
 * a readable summary sentence, and Gemini prompt guidance. Only fixed phrases and already-filtered
 * short recurring tokens (<= 12 chars, >= 3 messages) ever appear.
 */
internal object VoiceSummary {

    private val laughSlangTokens = setOf("haha", "hahaha", "hehe", "lol", "lmao", "lmfao", "rofl")

    /** Returns every active plain-English trait for [style], omitting traits the owner removed. */
    fun traitsFor(style: StoredVoiceStyle): List<VoiceTrait> =
        traitsFor(style.toStyleProfile(), style.suppressedTraits)

    /** Returns every active plain-English trait for [profile], omitting [suppressed]. */
    fun traitsFor(
        profile: StyleProfile,
        suppressed: Set<VoiceTraitKey> = emptySet(),
    ): List<VoiceTrait> {
        if (profile.messageCount == 0) return emptyList()
        val items = mutableListOf<VoiceTrait>()

        if (VoiceTraitKey.LENGTH !in suppressed) {
            val text = when {
                profile.wordLength.median <= 6.0 -> "Short messages"
                profile.wordLength.median <= 16.0 -> "Medium-length messages"
                else -> "Longer messages"
            }
            items += VoiceTrait(VoiceTraitKey.LENGTH, text)
        }

        if (VoiceTraitKey.TONE !in suppressed) {
            when {
                profile.formalityScore < 0.35 -> items += VoiceTrait(VoiceTraitKey.TONE, "Casual tone")
                profile.formalityScore > 0.72 -> items += VoiceTrait(VoiceTraitKey.TONE, "More formal tone")
            }
        }

        if (VoiceTraitKey.LOWERCASE !in suppressed && profile.capitalization.lowercaseStartRate >= 0.65) {
            items += VoiceTrait(VoiceTraitKey.LOWERCASE, "Mostly lowercase")
        }

        if (VoiceTraitKey.ALL_CAPS !in suppressed && profile.capitalization.messagesWithAllCapsRate >= 0.25) {
            items += VoiceTrait(VoiceTraitKey.ALL_CAPS, "Uses ALL CAPS for emphasis")
        }

        if (VoiceTraitKey.GREETINGS !in suppressed && profile.commonGreetings.isNotEmpty()) {
            val words = profile.commonGreetings.take(2).map { "'${it.token}'" }
            items += VoiceTrait(VoiceTraitKey.GREETINGS, "Often opens with ${joinWithAnd(words)}")
        }

        if (VoiceTraitKey.SIGN_OFFS !in suppressed && profile.commonSignOffs.isNotEmpty()) {
            val words = profile.commonSignOffs.take(2).map { "'${it.token}'" }
            items += VoiceTrait(VoiceTraitKey.SIGN_OFFS, "Signs off with ${joinWithAnd(words)}")
        }

        if (VoiceTraitKey.LAUGH !in suppressed && profile.laugh.laughMessageRate >= 0.15) {
            laughLabel(profile)?.let { items += VoiceTrait(VoiceTraitKey.LAUGH, it) }
        }

        if (VoiceTraitKey.SLANG !in suppressed) {
            val slang = profile.abbreviationsAndSlang
                .filter { it.token !in laughSlangTokens }
                .take(2)
                .map { "'${it.token}'" }
            if (slang.isNotEmpty()) {
                items += VoiceTrait(VoiceTraitKey.SLANG, "Uses ${joinWithAnd(slang)}")
            }
        }

        if (VoiceTraitKey.EMOJI !in suppressed) {
            val topEmoji = profile.emoji.topEmoji.take(3).map { it.token }
            when {
                topEmoji.isNotEmpty() ->
                    items += VoiceTrait(VoiceTraitKey.EMOJI, "Uses ${joinWithAnd(topEmoji)}")
                profile.emoji.messagesWithEmojiRate >= 0.35 ->
                    items += VoiceTrait(VoiceTraitKey.EMOJI, "Uses emoji often")
                profile.emoji.messagesWithEmojiRate == 0.0 && profile.messageCount >= 3 ->
                    items += VoiceTrait(VoiceTraitKey.EMOJI, "Skips emoji")
            }
        }

        if (VoiceTraitKey.ENDING_PUNCTUATION !in suppressed) {
            when {
                profile.punctuation.endingPeriodRate <= 0.15 &&
                    profile.punctuation.noEndingPunctuationRate >= 0.50 ->
                    items += VoiceTrait(VoiceTraitKey.ENDING_PUNCTUATION, "Rarely ends with a period")
                profile.punctuation.endingPeriodRate >= 0.65 ->
                    items += VoiceTrait(VoiceTraitKey.ENDING_PUNCTUATION, "Usually ends with a period")
            }
        }

        if (VoiceTraitKey.EXCLAMATIONS !in suppressed && profile.punctuation.exclamationRate >= 0.35) {
            items += VoiceTrait(VoiceTraitKey.EXCLAMATIONS, "Uses exclamation marks often")
        }

        if (VoiceTraitKey.ELLIPSES !in suppressed && profile.punctuation.ellipsisRate >= 0.20) {
            items += VoiceTrait(VoiceTraitKey.ELLIPSES, "Uses ellipses (...)")
        }

        if (VoiceTraitKey.QUESTIONS !in suppressed) {
            when {
                profile.questionRate >= 0.45 ->
                    items += VoiceTrait(VoiceTraitKey.QUESTIONS, "Asks questions often")
                profile.questionRate <= 0.08 && profile.messageCount >= 5 ->
                    items += VoiceTrait(VoiceTraitKey.QUESTIONS, "Rarely asks questions")
            }
        }

        return items
    }

    /** Short plain-English headline summarizing active traits, e.g. "Short messages, mostly lowercase, uses 😂." */
    fun summaryLine(style: StoredVoiceStyle): String =
        summaryLine(style.toStyleProfile(), style.suppressedTraits)

    fun summaryLine(
        profile: StyleProfile,
        suppressed: Set<VoiceTraitKey> = emptySet(),
    ): String {
        val traits = traitsFor(profile, suppressed)
        if (traits.isEmpty()) return ""
        return traits.mapIndexed { index, trait ->
            if (index == 0) trait.label else lowerFirstUnlessAcronym(trait.label)
        }.joinToString(", ") + "."
    }

    /**
     * Plain-English prompt guidance for [VoiceStyleSource.guidance].
     * Uses `:core:voice`'s [StyleProfile.toPromptGuidance] when no traits were removed, and respects
     * every trait removal when the owner removed one or more traits. Returns null if empty.
     */
    fun guidanceFor(style: StoredVoiceStyle): String? {
        val profile = style.toStyleProfile()
        if (profile.messageCount == 0) return null
        if (style.suppressedTraits.isEmpty()) {
            return profile.toPromptGuidance().takeIf { it.isNotBlank() }
        }
        val active = traitsFor(profile, style.suppressedTraits)
        if (active.isEmpty()) return null
        return "Owner writing style: " + active.joinToString(", ") { lowerFirstUnlessAcronym(it.label) } + "."
    }

    private fun laughLabel(profile: StyleProfile): String? {
        val recurring = profile.abbreviationsAndSlang.map { it.token }.toSet()
        return when (profile.laugh.primaryStyle) {
            LaughStyle.HAHA -> when {
                "haha" in recurring -> "Uses 'haha'"
                "hahaha" in recurring -> "Uses 'hahaha'"
                else -> "Laughs with 'haha'"
            }
            LaughStyle.HEHE -> "Uses 'hehe'"
            LaughStyle.LOL -> "Uses 'lol'"
            LaughStyle.LMAO -> when {
                "lmao" in recurring -> "Uses 'lmao'"
                "lmfao" in recurring -> "Uses 'lmfao'"
                "rofl" in recurring -> "Uses 'rofl'"
                else -> "Uses 'lmao'"
            }
            LaughStyle.EMOJI -> "Laughs with emoji"
            LaughStyle.MIXED -> "Uses a mix of laughs"
            LaughStyle.NONE -> null
        }
    }

    private fun lowerFirstUnlessAcronym(text: String): String {
        if (text.length >= 2 && text[0].isUpperCase() && text[1].isUpperCase()) return text
        return text.replaceFirstChar { it.lowercaseChar() }
    }

    private fun joinWithAnd(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        2 -> "${items[0]} and ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
    }
}
