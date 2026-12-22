package app.parlance.core.factmerge

/** Pass only one person's proposals and existing profile to each invocation. */
data class FactCandidate(
    val category: String,
    val value: String,
    val sourceIndex: Int,
    val label: String? = null,
    val cutOff: Boolean = false,
) {
    init { require(sourceIndex >= 0) }
    override fun toString() = "FactCandidate(sourceIndex=$sourceIndex)"
}

data class ExistingFact(
    val id: String,
    val category: String,
    val value: String,
    val confirmed: Boolean,
) {
    init { require(id.isNotBlank()) }
    override fun toString() = "ExistingFact(confirmed=$confirmed)"
}

enum class FactStatus { NEW, ALREADY_KNOWN, CONFLICTS_WITH_EXISTING }

data class MergedFact(
    val category: DetailKind,
    val value: String,
    val sourceIndices: List<Int>,
    val status: FactStatus,
    val conflictingIds: List<String>,
) {
    override fun toString() = "MergedFact(category=$category, sources=$sourceIndices, status=$status)"
}

/** [truncated] counts shortened inputs and may overlap the disjoint omission counters. */
data class FactMergeResult(
    val suggestions: List<MergedFact>,
    val conflicts: List<MergedFact>,
    val blockedSensitive: Int,
    val empty: Int,
    val duplicates: Int,
    val alreadyKnown: Int,
    val overLimit: Int,
    val truncated: Int,
) {
    val omitted: Int get() = blockedSensitive + empty + duplicates + alreadyKnown + overLimit
    override fun toString() =
        "FactMergeResult(suggestions=${suggestions.size}, conflicts=${conflicts.size}, omitted=$omitted)"
}

private class Entry(val kind: DetailKind, val text: Wording, val source: Int, val order: Int)
private class Group(val best: Entry) {
    val sources = sortedSetOf(best.source)
    var first = best.order

    fun include(entry: Entry) {
        sources.add(entry.source)
        first = minOf(first, entry.order)
    }
}

/**
 * Pure proposal review. No inferred value is confirmed or written here.
 * The cap applies to NEW suggestions only. Conflicts remain visible for owner review.
 */
class FactMerger(private val maxSuggestions: Int = 25) {
    init { require(maxSuggestions >= 0) }

    fun merge(candidates: List<FactCandidate>, existing: List<ExistingFact> = emptyList()): FactMergeResult {
        var blocked = 0
        var empty = 0
        var truncated = 0
        val entries = mutableListOf<Entry>()
        candidates.forEachIndexed { index, input ->
            if (sensitive(input.category) || input.label?.let(::sensitive) == true) {
                blocked++
                return@forEachIndexed
            }
            val text = Wording(input.value, input.cutOff)
            if (text.key.isEmpty()) {
                empty++
                return@forEachIndexed
            }
            if (text.capped) truncated++
            entries.add(Entry(DetailKind.fromKey(input.category), text, input.sourceIndex, index))
        }

        val groups = group(entries)
        val profile = existing.filterNot { sensitive(it.category) }.groupBy(
            keySelector = { DetailKind.fromKey(it.category) },
            valueTransform = { it to Wording(it.value, false) },
        )
        val suggestions = mutableListOf<MergedFact>()
        val conflicts = mutableListOf<MergedFact>()
        var known = 0
        var excess = 0
        for (group in groups) {
            val (kind, text) = group.best.let { it.kind to it.text }
            val sameKind = profile[kind].orEmpty()
            val ids = if (kind == DetailKind.BIRTHDAY || kind == DetailKind.FAVORITE_COLOR) {
                sameKind.filter { it.first.confirmed }.map { it.first.id }.distinct().sorted()
            } else emptyList()
            val status = when {
                sameKind.any { it.second.matches(text, kind) } -> FactStatus.ALREADY_KNOWN
                ids.isNotEmpty() -> FactStatus.CONFLICTS_WITH_EXISTING
                else -> FactStatus.NEW
            }
            fun proposal() = MergedFact(kind, text.value, group.sources.toList(), status, ids)
            when (status) {
                FactStatus.ALREADY_KNOWN -> known++
                FactStatus.CONFLICTS_WITH_EXISTING -> conflicts.add(proposal())
                FactStatus.NEW -> if (suggestions.size < maxSuggestions) suggestions.add(proposal()) else excess++
            }
        }
        return FactMergeResult(
            suggestions, conflicts, blocked, empty, entries.size - groups.size, known, excess, truncated,
        )
    }

    private fun group(entries: List<Entry>): List<Group> {
        // Establish full representatives first. A shared fragment must never bridge two distinct facts.
        val ranked = entries.sortedWith(
            compareBy<Entry> { it.text.partial }.thenByDescending { it.text.key.length }
                .thenByDescending { it.text.value.length }.thenBy { it.order },
        )
        val groups = mutableListOf<Group>()
        for (entry in ranked) {
            val matches = groups.filter {
                it.best.kind == entry.kind && it.best.text.matches(entry.text, entry.kind)
            }
            val target = matches.firstOrNull { it.best.text.key == entry.text.key } ?: matches.singleOrNull()
            if (target == null) groups.add(Group(entry)) else target.include(entry)
        }
        return groups.sortedBy { it.first }
    }
}
