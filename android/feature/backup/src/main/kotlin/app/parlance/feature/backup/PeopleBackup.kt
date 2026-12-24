package app.parlance.feature.backup

import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.vault.ChannelLinkedElsewhereException
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vaultexport.VaultFact
import app.parlance.core.vaultexport.VaultHandle
import app.parlance.core.vaultexport.VaultPerson
import app.parlance.core.vaultexport.VaultRecords
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import app.parlance.core.vaultexport.Provenance as BackupProvenance

/** What restoring a backup would do. Counts only. */
internal data class RestorePlan(val inBackup: Int, val alreadyHere: Int) {
    val toAdd: Int get() = inBackup - alreadyHere
}

/** What restoring did. [usernamesSkipped]: they belong to someone who's already here. */
internal data class RestoreResult(val added: Int, val alreadyHere: Int, val usernamesSkipped: Int, val failed: Int)

/**
 * Turns X Vault's people into a backup and back.
 *
 * Restoring never changes anyone who's already here and never combines two people, even with the
 * same name: someone is skipped only when a person here has the same name and every detail and
 * username from the backup. Anyone else is added as a new person, whole or not at all.
 */
internal class PeopleBackup(private val vault: ConnectionVault) {

    suspend fun read(): VaultRecords {
        val people = ArrayList<VaultPerson>()
        val facts = ArrayList<VaultFact>()
        val handles = ArrayList<VaultHandle>()
        for (listed in vault.connections()) {
            vault.withConnection(listed.id) { scope ->
                val person = scope.connection()
                people += VaultPerson(person.id.value, person.displayName, person.createdAt.toEpochMilli(), person.updatedAt.toEpochMilli())
                scope.facts.all().mapTo(facts) { fact ->
                    VaultFact(
                        id = fact.id.value,
                        personId = person.id.value,
                        category = fact.category.key,
                        value = fact.text,
                        provenance = when (fact.provenance) {
                            Provenance.USER_ENTERED -> BackupProvenance.USER_ENTERED
                            Provenance.IMPORTED -> BackupProvenance.IMPORTED
                            Provenance.INFERRED -> BackupProvenance.SUGGESTED
                        },
                        confirmed = fact.confirmed,
                        createdAtMillis = fact.createdAt.toEpochMilli(),
                        updatedAtMillis = fact.updatedAt.toEpochMilli(),
                    )
                }
                scope.links.all().mapTo(handles) { VaultHandle(it.id.value, person.id.value, it.channel.key, it.handle, confirmed = true) }
            }
        }
        return VaultRecords(people, facts, handles)
    }

    suspend fun plan(backup: VaultRecords): RestorePlan =
        RestorePlan(backup.people.size, backup.people.size - missing(backup).size)

    /** [onProgress] gets how many people are done. Stopping it leaves whoever was already added. */
    suspend fun restore(
        backup: VaultRecords,
        onAdded: (String, String) -> Unit = { _, _ -> },
        onProgress: (Int, Int) -> Unit,
    ): RestoreResult {
        val missing = missing(backup)
        val facts = backup.facts.groupBy { it.personId }
        val handles = backup.handles.groupBy { it.personId }
        var added = 0
        var skipped = 0
        var failed = 0
        missing.forEachIndexed { index, person ->
            onProgress(index, missing.size)
            // Whole or not at all, also when the screen closes in the middle of someone.
            val created = withContext(NonCancellable) { add(person, facts[person.id].orEmpty(), handles[person.id].orEmpty()) }
            if (created == null) {
                failed++
            } else {
                added++
                skipped += created.second
                onAdded(person.id, created.first.value)
            }
        }
        return RestoreResult(added, backup.people.size - missing.size, skipped, failed)
    }

    /** Fresh Vault identity and skipped username count, only after the whole record succeeded. */
    private suspend fun add(person: VaultPerson, facts: List<VaultFact>, handles: List<VaultHandle>): Pair<ConnectionId, Int>? {
        val id = try {
            vault.createConnection(person.displayName).id
        } catch (_: Exception) {
            return null
        } catch (_: LinkageError) {
            return null
        }
        return try {
            vault.withConnection(id) { scope ->
                for (fact in facts.sortedBy { it.createdAtMillis }) {
                    val saved = scope.facts.add(FactCategory.fromKey(fact.category) ?: FactCategory.OTHER, fact.value, fact.provenance.toVault())
                    if (fact.confirmed && !saved.confirmed) scope.facts.confirm(saved.id)
                }
            }
            // An unconfirmed username is never linked: X Vault keeps confirmed ones only.
            id to handles.count { !it.confirmed || !link(id, it) }
        } catch (failed: Exception) {
            removeHalf(id)
            null
        } catch (missing: LinkageError) {
            removeHalf(id)
            null
        }
    }

    private suspend fun link(id: ConnectionId, handle: VaultHandle): Boolean = try {
        vault.confirmLink(vault.proposeLink(id, Channel.forApp(handle.platform), handle.handle))
        true
    } catch (taken: ChannelLinkedElsewhereException) {
        false
    }

    private suspend fun removeHalf(id: ConnectionId) {
        try {
            vault.deleteConnection(id)
        } catch (failed: Exception) {
            // The result says this person couldn't be added.
        } catch (_: LinkageError) {
            // Never publish an ID for a partial record.
        }
    }

    private suspend fun missing(backup: VaultRecords): List<VaultPerson> {
        val available = read().fingerprints().entries.map { it.key to it.value }.toMutableList()
        val coming = backup.fingerprints()
        val matched = HashSet<String>()
        // Match exact fingerprints first so a fuller record claims its exact twin before a sparser same-name person.
        for (person in backup.people) {
            val wanted = coming.getValue(person.id)
            val exactIndex = available.indexOfFirst { (_, existing) ->
                existing.name == wanted.name && existing.details == wanted.details
            }
            if (exactIndex >= 0) {
                available.removeAt(exactIndex)
                matched += person.id
            }
        }
        // Then allow superset matches (e.g. facts added on this phone after the backup), each existing person at most once.
        for (person in backup.people) {
            if (person.id in matched) continue
            val wanted = coming.getValue(person.id)
            val supersetIndex = available.indexOfFirst { (_, existing) ->
                existing.name == wanted.name && existing.details.containsAll(wanted.details)
            }
            if (supersetIndex >= 0) {
                available.removeAt(supersetIndex)
                matched += person.id
            }
        }
        return backup.people.filter { it.id !in matched }
    }

    /** Everything about one person, in the form it's compared in. In memory only. */
    private class Fingerprint(val name: String, val details: Set<List<String>>)

    private fun VaultRecords.fingerprints(): Map<String, Fingerprint> {
        val facts = facts.groupBy { it.personId }
        val handles = handles.filter { it.confirmed }.groupBy { it.personId }
        return people.associate { person ->
            val details = facts[person.id].orEmpty().map { fact ->
                listOf("fact", (FactCategory.fromKey(fact.category) ?: FactCategory.OTHER).key, fact.value.trim())
            } + handles[person.id].orEmpty().map { listOf("handle", it.platform.trim().lowercase(), ChannelLink.keyOf(it.handle)) }
            person.id to Fingerprint(person.displayName.trim(), details.toSet())
        }
    }

    private fun BackupProvenance.toVault(): Provenance = when (this) {
        BackupProvenance.USER_ENTERED -> Provenance.USER_ENTERED
        BackupProvenance.IMPORTED -> Provenance.IMPORTED
        BackupProvenance.SUGGESTED -> Provenance.INFERRED
    }
}
