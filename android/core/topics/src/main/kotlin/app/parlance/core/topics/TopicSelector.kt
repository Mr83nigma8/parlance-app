package app.parlance.core.topics

import kotlin.random.Random

/**
 * Deterministic selector over [TopicBank] (or a caller-supplied prompt list).
 *
 * Selection rules:
 * 1. Never returns any prompt whose [TopicPrompt.id] appears in [TopicSelectionRequest.usedPromptIds].
 * 2. When [TopicSelectionRequest.stage] is set, restricts results to that stage. When
 *    [TopicSelectionRequest.requireSafeForFirstMessage] is true, restricts to prompts marked
 *    [TopicPrompt.safeForFirstMessage].
 * 3. Prioritizes matches in tiers:
 *    - Tier 0: matches shared tags (if provided) and requested tone (if provided)
 *    - Tier 1: matches requested tone (other tags)
 *    - Tier 2: matches shared tags (other tones)
 *    - Tier 3: remaining eligible prompts in the requested stage
 * 4. Enforces variety: avoids placing two prompts from the same tag back-to-back whenever an
 *    alternative eligible prompt exists (preferring zero tag overlap with the previous prompt,
 *    then different primary tag, and falling back only when no alternative exists).
 * 5. Deterministic for any given [TopicSelectionRequest.seed], regardless of input list order.
 */
object TopicSelector {

    fun select(
        request: TopicSelectionRequest,
        bank: List<TopicPrompt> = TopicBank.allPrompts,
    ): List<TopicPrompt> {
        if (request.count == 0 || bank.isEmpty()) return emptyList()

        val normalizedSharedTags = request.sharedTags
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        val eligible = bank
            .filter { prompt ->
                prompt.id !in request.usedPromptIds &&
                    (request.stage == null || prompt.stage == request.stage) &&
                    (!request.requireSafeForFirstMessage || prompt.safeForFirstMessage)
            }
            .sortedBy { it.id }

        if (eligible.isEmpty()) return emptyList()

        val rng = Random(request.seed)
        val hasSharedTags = normalizedSharedTags.isNotEmpty()
        val requestedTone = request.tone

        val tier0 = mutableListOf<TopicPrompt>()
        val tier1 = mutableListOf<TopicPrompt>()
        val tier2 = mutableListOf<TopicPrompt>()
        val tier3 = mutableListOf<TopicPrompt>()

        for (prompt in eligible) {
            val matchesTag = hasSharedTags && prompt.tags.any { it in normalizedSharedTags }
            val matchesTone = requestedTone == null || prompt.tone == requestedTone
            when {
                hasSharedTags && matchesTag && matchesTone -> tier0.add(prompt)
                !hasSharedTags && matchesTone -> tier0.add(prompt)
                hasSharedTags && !matchesTag && matchesTone -> tier1.add(prompt)
                hasSharedTags && matchesTag && !matchesTone -> tier2.add(prompt)
                else -> tier3.add(prompt)
            }
        }

        val tiers = listOf(tier0, tier1, tier2, tier3)
        for (tier in tiers) {
            shuffleDeterministic(tier, rng)
        }

        val selected = mutableListOf<TopicPrompt>()
        while (selected.size < request.count) {
            val prev = selected.lastOrNull()
            val chosen = if (prev == null) {
                popFirst(tiers)
            } else {
                // 1. Prefer a candidate sharing NO tags with the previous prompt.
                popFirstMatching(tiers) { candidate -> candidate.tags.none { it in prev.tags } }
                    // 2. Otherwise prefer a different primary tag.
                    ?: popFirstMatching(tiers) { candidate -> candidate.primaryTag != prev.primaryTag }
                    // 3. Only repeat the same tag when no alternative exists anywhere in the remaining pool.
                    ?: popFirst(tiers)
            } ?: break
            selected.add(chosen)
        }

        return selected
    }

    fun select(
        count: Int,
        sharedTags: Set<String> = emptySet(),
        stage: TopicStage? = null,
        tone: TopicTone? = null,
        usedPromptIds: Set<String> = emptySet(),
        seed: Long = 0L,
        bank: List<TopicPrompt> = TopicBank.allPrompts,
    ): List<TopicPrompt> = select(
        request = TopicSelectionRequest(
            count = count,
            sharedTags = sharedTags,
            stage = stage,
            tone = tone,
            usedPromptIds = usedPromptIds,
            seed = seed,
        ),
        bank = bank,
    )

    private fun shuffleDeterministic(list: MutableList<TopicPrompt>, rng: Random) {
        for (i in list.lastIndex downTo 1) {
            val j = rng.nextInt(i + 1)
            val tmp = list[i]
            list[i] = list[j]
            list[j] = tmp
        }
    }

    private fun popFirst(tiers: List<MutableList<TopicPrompt>>): TopicPrompt? {
        for (tier in tiers) {
            if (tier.isNotEmpty()) return tier.removeAt(0)
        }
        return null
    }

    private fun popFirstMatching(
        tiers: List<MutableList<TopicPrompt>>,
        predicate: (TopicPrompt) -> Boolean,
    ): TopicPrompt? {
        for (tier in tiers) {
            val idx = tier.indexOfFirst(predicate)
            if (idx >= 0) return tier.removeAt(idx)
        }
        return null
    }
}
