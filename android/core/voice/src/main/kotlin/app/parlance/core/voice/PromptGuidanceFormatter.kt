package app.parlance.core.voice

/**
 * Formats a [StyleProfile] into a compact plain-English description for Gemini prompts.
 * Only fixed descriptions and already-filtered recurring short tokens (<= 12 chars, >= 3 messages)
 * are ever included; no full input message can appear.
 */
internal object PromptGuidanceFormatter {
    fun format(profile: StyleProfile): String {
        if (profile.messageCount == 0) return ""

        val clauses = mutableListOf<String>()

        // 1. Length + formality + capitalization opener
        val lengthWord = when {
            profile.wordLength.median <= 6.0 -> "short"
            profile.wordLength.median <= 16.0 -> "medium-length"
            else -> "longer"
        }
        val toneWord = when {
            profile.formalityScore < 0.35 -> "casual"
            profile.formalityScore > 0.72 -> "formal"
            else -> ""
        }
        val caseWord = if (profile.capitalization.lowercaseStartRate >= 0.65) "lowercase" else ""
        val descriptors = listOf(lengthWord, toneWord, caseWord).filter { it.isNotEmpty() }.joinToString(" ")
        clauses.add("Writes $descriptors messages")

        // 2. Greetings and sign-offs (only recurring short tokens)
        if (profile.commonGreetings.isNotEmpty()) {
            val greetings = profile.commonGreetings.take(2).map { "'${it.token}'" }
            clauses.add("often opens with ${joinWithAnd(greetings)}")
        }
        if (profile.commonSignOffs.isNotEmpty()) {
            val signOffs = profile.commonSignOffs.take(2).map { "'${it.token}'" }
            clauses.add("signs off with ${joinWithAnd(signOffs)}")
        }

        // 3. Laughs, slang and emoji (every quoted token already passed the >= 3 messages & <= 12 chars gate)
        val usageItems = mutableListOf<String>()
        val recurringSlang = profile.abbreviationsAndSlang.map { it.token }.toSet()
        if (profile.laugh.laughMessageRate >= 0.15) {
            when (profile.laugh.primaryStyle) {
                LaughStyle.HAHA -> when {
                    "haha" in recurringSlang -> usageItems.add("'haha'")
                    "hahaha" in recurringSlang -> usageItems.add("'hahaha'")
                }
                LaughStyle.HEHE -> if ("hehe" in recurringSlang) usageItems.add("'hehe'")
                LaughStyle.LOL -> if ("lol" in recurringSlang) usageItems.add("'lol'")
                LaughStyle.LMAO -> when {
                    "lmao" in recurringSlang -> usageItems.add("'lmao'")
                    "lmfao" in recurringSlang -> usageItems.add("'lmfao'")
                    "rofl" in recurringSlang -> usageItems.add("'rofl'")
                }
                LaughStyle.EMOJI -> {
                    val topLaughEmoji = profile.emoji.topEmoji.firstOrNull { VoiceLexicon.isLaughEmoji(it.token) }
                    if (topLaughEmoji == null) usageItems.add("laugh emoji")
                }
                LaughStyle.MIXED -> usageItems.add("a mix of laughs")
                LaughStyle.NONE -> Unit
            }
        }

        val nonLaughSlang = profile.abbreviationsAndSlang
            .filter { it.token !in VoiceLexicon.LAUGH_SLANG_TOKENS }
            .take(2)
        for (item in nonLaughSlang) {
            usageItems.add("'${item.token}'")
        }

        val topEmoji = profile.emoji.topEmoji.take(2)
        for (item in topEmoji) {
            usageItems.add(item.token)
        }

        if (usageItems.isNotEmpty()) {
            clauses.add("uses ${joinWithAnd(usageItems)}")
        } else if (profile.emoji.messagesWithEmojiRate >= 0.35) {
            clauses.add("uses emoji often")
        } else if (profile.emoji.messagesWithEmojiRate == 0.0 && profile.messageCount >= 3) {
            clauses.add("skips emoji")
        }

        // 4. Punctuation and ALL CAPS habits
        when {
            profile.punctuation.endingPeriodRate <= 0.15 && profile.punctuation.noEndingPunctuationRate >= 0.50 ->
                clauses.add("rarely ends with a period")
            profile.punctuation.endingPeriodRate >= 0.65 ->
                clauses.add("usually ends with a period")
        }
        if (profile.punctuation.exclamationRate >= 0.35) {
            clauses.add("uses exclamation marks often")
        }
        if (profile.punctuation.ellipsisRate >= 0.20) {
            clauses.add("uses ellipses")
        }
        if (profile.capitalization.messagesWithAllCapsRate >= 0.25) {
            clauses.add("uses ALL CAPS for emphasis")
        }

        // 5. Question frequency
        when {
            profile.questionRate >= 0.45 -> clauses.add("asks questions often")
            profile.questionRate <= 0.08 && profile.messageCount >= 5 -> clauses.add("rarely asks questions")
        }

        return clauses.joinToString(", ") + "."
    }

    private fun joinWithAnd(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        2 -> "${items[0]} and ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
    }
}
