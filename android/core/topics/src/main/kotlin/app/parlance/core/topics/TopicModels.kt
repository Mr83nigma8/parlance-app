package app.parlance.core.topics

enum class TopicStage {
    FIRST_MESSAGE,
    GETTING_TO_KNOW,
    DEEPER,
    DATE_PREP,
}

enum class TopicTone {
    PLAYFUL,
    CURIOUS,
    WARM,
}

/**
 * One curated conversation prompt or question.
 * Intended as an offline fallback and inspiration hints — never shown as an automated reply.
 */
data class TopicPrompt(
    val id: String,
    val text: String,
    val tags: List<String>,
    val stage: TopicStage,
    val tone: TopicTone,
    val safeForFirstMessage: Boolean,
) {
    val primaryTag: String
        get() = tags.first()

    init {
        require(id.isNotBlank()) { "Prompt id must not be blank." }
        require(text.isNotBlank()) { "Prompt text must not be blank." }
        require(tags.isNotEmpty()) { "Prompt must have at least one tag." }
        require(tags.all { it.isNotBlank() && it == it.trim().lowercase() }) {
            "All prompt tags must be non-blank normalized lowercase strings."
        }
        require(tags.distinct().size == tags.size) { "Prompt tags must not contain duplicates." }
        if (stage == TopicStage.FIRST_MESSAGE) {
            require(safeForFirstMessage) { "FIRST_MESSAGE prompts must have safeForFirstMessage = true." }
        }
    }

    override fun toString(): String =
        "TopicPrompt(id=$id, stage=$stage, tone=$tone, tags=$tags, safeForFirstMessage=$safeForFirstMessage)"
}

/**
 * Selection parameters for [TopicSelector]. [toString] reports counts and enums only.
 */
data class TopicSelectionRequest(
    val count: Int,
    val sharedTags: Set<String> = emptySet(),
    val stage: TopicStage? = null,
    val tone: TopicTone? = null,
    val usedPromptIds: Set<String> = emptySet(),
    val seed: Long = 0L,
    val requireSafeForFirstMessage: Boolean = (stage == TopicStage.FIRST_MESSAGE),
) {
    init {
        require(count >= 0) { "count must be non-negative." }
    }

    override fun toString(): String =
        "TopicSelectionRequest(count=$count, sharedTags=${sharedTags.size}, stage=$stage, tone=$tone, used=${usedPromptIds.size}, seed=$seed)"
}
