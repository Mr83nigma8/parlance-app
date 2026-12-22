package app.parlance.core.vaultexport

import kotlinx.serialization.Serializable

@Serializable
data class VaultPerson(
    val id: String,
    val displayName: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
) {
    override fun toString() = "VaultPerson(redacted)"
}

@Serializable
enum class Provenance { USER_ENTERED, IMPORTED, SUGGESTED }

@Serializable
data class VaultFact(
    val id: String,
    val personId: String,
    val category: String,
    val value: String,
    val provenance: Provenance,
    val confirmed: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
) {
    override fun toString() = "VaultFact(redacted)"
}

@Serializable
data class VaultHandle(
    val id: String,
    val personId: String,
    val platform: String,
    val handle: String,
    val confirmed: Boolean,
) {
    override fun toString() = "VaultHandle(redacted)"
}

/** Only the owner's summary. No message transcript. */
@Serializable
data class ConversationSummary(
    val id: String,
    val personId: String,
    val summary: String,
    val startedAtMillis: Long,
) {
    override fun toString() = "ConversationSummary(redacted)"
}

data class VaultRecords(
    val people: List<VaultPerson> = emptyList(),
    val facts: List<VaultFact> = emptyList(),
    val handles: List<VaultHandle> = emptyList(),
    val conversations: List<ConversationSummary> = emptyList(),
) {
    override fun toString() = "VaultRecords(people=${people.size}, facts=${facts.size}, " +
        "handles=${handles.size}, conversations=${conversations.size})"
}

/** Constructed by the codec only after the integrity check and full validation. */
class DecodedBackup internal constructor(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val records: VaultRecords,
) {
    fun preview(existing: VaultRecords): VaultImportPreview = compareRecords(records, existing)
    override fun toString() = "DecodedBackup(version=$schemaVersion, records=$records)"
}

data class BackupLimits(
    val maxPeople: Int = 500,
    val maxFactsPerPerson: Int = 200,
    val maxPayloadBytes: Int = 5 * 1024 * 1024,
) {
    init {
        require(maxPeople >= 0 && maxFactsPerPerson >= 0 && maxPayloadBytes > 0)
    }
}

enum class BackupError {
    TAMPERED_OR_CORRUPT, UNSUPPORTED_VERSION, LIMIT_EXCEEDED, INVALID_RECORD,
    DUPLICATE_ID, ORPHAN, DUPLICATE_HANDLE,
}

/** Parser errors can contain portions of the input. Expose only the category and no cause. */
class BackupException(val error: BackupError) : IllegalArgumentException(error.name)
