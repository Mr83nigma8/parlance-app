package app.parlance.core.vaultexport

/** IDs only. A changed record with an existing ID needs review and must never overwrite local data. */
data class RecordChanges(
    val newIds: List<String>,
    val unchangedIds: List<String>,
    val reviewIds: List<String>,
) {
    override fun toString() = "RecordChanges(new=${newIds.size}, same=${unchangedIds.size}, review=${reviewIds.size})"
}

data class HandleConflict(
    val incomingHandleId: String,
    val incomingPersonId: String,
    val existingHandleId: String,
    val existingPersonId: String,
) {
    override fun toString() = "HandleConflict(redacted)"
}

data class VaultImportPreview(
    val people: RecordChanges,
    val facts: RecordChanges,
    val handles: RecordChanges,
    val conversations: RecordChanges,
    val existingPeopleWithNewFacts: List<String>,
    val handleConflicts: List<HandleConflict>,
) {
    val requiresReview: Boolean get() = listOf(people, facts, handles, conversations).any { it.reviewIds.isNotEmpty() }

    override fun toString() = "VaultImportPreview(people=$people, facts=$facts, handles=$handles, " +
        "conversations=$conversations, merges=${existingPeopleWithNewFacts.size}, conflicts=${handleConflicts.size})"
}

private enum class Action { ADD, SKIP, REVIEW }

private fun <T> changes(
    incoming: List<T>,
    existing: List<T>,
    id: (T) -> String,
    resolve: (T, Action) -> Action = { _, action -> action },
): RecordChanges {
    val local = existing.associateBy(id)
    val added = mutableListOf<String>()
    val unchanged = mutableListOf<String>()
    val review = mutableListOf<String>()
    for (item in incoming.sortedBy(id)) {
        val key = id(item)
        val action = when (local[key]) {
            null -> Action.ADD
            item -> Action.SKIP
            else -> Action.REVIEW
        }
        when (resolve(item, action)) {
            Action.ADD -> added.add(key)
            Action.SKIP -> unchanged.add(key)
            Action.REVIEW -> review.add(key)
        }
    }
    return RecordChanges(added, unchanged, review)
}

/** Dry run only. Never match people by display name or transfer ownership of an existing handle. */
internal fun compareRecords(incoming: VaultRecords, existing: VaultRecords): VaultImportPreview {
    val people = changes(incoming.people, existing.people, VaultPerson::id)
    val facts = changes(incoming.facts, existing.facts, VaultFact::id)
    val summaries = changes(incoming.conversations, existing.conversations, ConversationSummary::id)
    val conflicts = mutableListOf<HandleConflict>()
    val owners = existing.handles.associateBy { it.key() }
    val handles = changes(incoming.handles, existing.handles, VaultHandle::id) { link, action ->
        val local = owners[link.key()]
        when {
            local == null -> action
            local.personId != link.personId -> {
                conflicts.add(HandleConflict(link.id, link.personId, local.id, local.personId))
                Action.REVIEW
            }
            action == Action.REVIEW || local.confirmed != link.confirmed -> Action.REVIEW
            else -> Action.SKIP
        }
    }
    val existingPeople = existing.people.mapTo(mutableSetOf()) { it.id }
    val newFacts = facts.newIds.toSet()
    val merges = incoming.facts.filter { it.id in newFacts && it.personId in existingPeople }
        .map { it.personId }.distinct().sorted()
    return VaultImportPreview(people, facts, handles, summaries, merges, conflicts)
}
