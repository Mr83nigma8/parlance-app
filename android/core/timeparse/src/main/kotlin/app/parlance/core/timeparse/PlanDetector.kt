package app.parlance.core.timeparse

/**
 * Detects proposed social meetups around resolved [TimeMention]s while rejecting negated,
 * declined or vague clauses. Stores only span indices and enums, never message text.
 */
internal object PlanDetector {

    private val CLAUSE_SPLIT_REGEX = Regex(
        "[.!?;\\n]+|,\\s*(?=(?:but|though|however|how\\s+about|what\\s+about|let'?s|instead)\\b)|\\bbut\\b",
        RegexOption.IGNORE_CASE,
    )

    private val NEGATION_REGEX = Regex(
        "\\b(?:can't|cant|cannot|won't|wont|don't|dont|not\\s+(?:free|available|this|next|tonight|2nite|today|tomorrow|tmrw|sure|able|going|gonna|monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tues|tue|wed|thurs|thur|thu|fri|sat|sun)|unable|busy|booked|tied\\s+up|no\\s+good|doesn't\\s+work|doesnt\\s+work|won't\\s+work|wont\\s+work|cancel(?:led|ed|ing)?|rain\\s?check|out\\s+of\\s+town|have\\s+to\\s+work|working\\s+(?:late|on|this|next|today|tonight|tomorrow))\\b",
        RegexOption.IGNORE_CASE,
    )

    private val VAGUENESS_REGEX = Regex(
        "\\b(?:maybe\\s+sometime|sometime\\s+soon|someday|one\\s+of\\s+these\\s+days|eventually|whenever|idk\\s+when|no\\s+idea\\s+when)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val PROPOSAL_CUE_REGEX = Regex(
        "\\b(?:want\\s+to|wanna|should\\s+we|we\\s+should|let's|lets|how\\s+about|what\\s+about|are\\s+(?:you|u)\\s+free|u\\s+free|you\\s+free|free\\s+(?:on|this|next|for|tonight|2nite|tomorrow|tmrw)|down\\s+(?:for|to)|up\\s+(?:for|to)|grab|get\\s+(?:coffee|drinks|dinner|lunch|food|a\\s+bite)|meet(?:\\s+up)?|hang(?:\\s+out)?|get\\s+together|see\\s+(?:you|u)|do\\s+(?:this|that|coffee|drinks|dinner|lunch|a\\s+movie|a\\s+walk)|plans\\s+for|date)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val COFFEE_REGEX = Regex("\\b(?:coffee|cafe|espresso|latte|tea|brunch|breakfast)\\b", RegexOption.IGNORE_CASE)
    private val DRINKS_REGEX = Regex("\\b(?:drinks?|bar|cocktails?|wine|beer|brewery|pub|happy\\s+hour)\\b", RegexOption.IGNORE_CASE)
    private val DINNER_REGEX = Regex("\\b(?:dinner|lunch|eat|food|restaurant|tacos?|sushi|pizza|pasta|ramen|thai|burgers?|a\\s+bite)\\b", RegexOption.IGNORE_CASE)
    private val MOVIE_REGEX = Regex("\\b(?:movies?|film|cinema|theater|theatre|show|concert)\\b", RegexOption.IGNORE_CASE)
    private val WALK_REGEX = Regex("\\b(?:walk|hike|stroll|park|trail|beach)\\b", RegexOption.IGNORE_CASE)

    fun detect(text: String, mentions: List<TimeMention>): List<PlanCandidate> {
        if (text.isBlank() || mentions.isEmpty()) return emptyList()
        if (VAGUENESS_REGEX.containsMatchIn(text) && mentions.all { it.confidence < 0.75 }) return emptyList()

        val clauses = splitClausesWithRanges(text)
        val candidates = mutableListOf<PlanCandidate>()

        for (mention in mentions) {
            val clause = clauses.firstOrNull { mention.span.start >= it.start && mention.span.start < it.endExclusive }
                ?: ClauseSlice(0, text.length, text)

            if (NEGATION_REGEX.containsMatchIn(clause.text)) continue
            if (VAGUENESS_REGEX.containsMatchIn(clause.text)) continue

            val category = detectCategory(clause.text)
            val hasProposal = PROPOSAL_CUE_REGEX.containsMatchIn(clause.text)
            if (category == null && !hasProposal) continue

            val resolvedCategory = category ?: PlanCategory.OTHER
            val confidence = when {
                category != null && hasProposal -> minOf(0.95, mention.confidence)
                hasProposal -> minOf(0.85, mention.confidence)
                else -> minOf(0.80, mention.confidence * 0.9)
            }
            candidates.add(
                PlanCandidate(
                    mention = mention,
                    category = resolvedCategory,
                    confidence = confidence,
                ),
            )
        }
        return candidates
    }

    private fun detectCategory(clause: String): PlanCategory? = when {
        COFFEE_REGEX.containsMatchIn(clause) -> PlanCategory.COFFEE
        DRINKS_REGEX.containsMatchIn(clause) -> PlanCategory.DRINKS
        DINNER_REGEX.containsMatchIn(clause) -> PlanCategory.DINNER
        MOVIE_REGEX.containsMatchIn(clause) -> PlanCategory.MOVIE
        WALK_REGEX.containsMatchIn(clause) -> PlanCategory.WALK
        else -> null
    }

    private data class ClauseSlice(val start: Int, val endExclusive: Int, val text: String)

    private fun splitClausesWithRanges(text: String): List<ClauseSlice> {
        val result = mutableListOf<ClauseSlice>()
        var start = 0
        for (match in CLAUSE_SPLIT_REGEX.findAll(text)) {
            if (match.range.first > start) {
                result.add(ClauseSlice(start, match.range.first, text.substring(start, match.range.first)))
            }
            start = match.range.last + 1
        }
        if (start < text.length) {
            result.add(ClauseSlice(start, text.length, text.substring(start)))
        }
        return result
    }
}
