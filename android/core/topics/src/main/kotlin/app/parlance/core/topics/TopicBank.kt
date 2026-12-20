package app.parlance.core.topics

/**
 * Curated offline bank of original, respectful conversation prompts and date-topic starters
 * spanning 22 interest tags, 4 conversation stages, and 3 tones (330 prompts total).
 */
object TopicBank {
    val allPrompts: List<TopicPrompt> = TopicCatalogPart1.prompts + TopicCatalogPart2.prompts

    val allTags: Set<String> = allPrompts.flatMap { it.tags }.toSet()

    private val promptsById: Map<String, TopicPrompt> = allPrompts.associateBy { it.id }

    fun byId(id: String): TopicPrompt? = promptsById[id]

    fun byTag(tag: String): List<TopicPrompt> {
        val normalized = tag.trim().lowercase()
        if (normalized.isEmpty()) return emptyList()
        return allPrompts.filter { normalized in it.tags }
    }

    fun byStage(stage: TopicStage): List<TopicPrompt> =
        allPrompts.filter { it.stage == stage }
}
