package app.parlance.core.vaultexport

import java.nio.charset.CharacterCodingException
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private class Payload(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val people: List<VaultPerson>,
    val facts: List<VaultFact>,
    val handles: List<VaultHandle>,
    val conversations: List<ConversationSummary>? = null,
) {
    override fun toString() = "Payload(version=$schemaVersion)"
}

@Serializable
private class Envelope(val payload: Payload, val sha256: String) {
    override fun toString() = "Envelope(redacted)"
}

/**
 * v1 uses compact JSON, declaration-order fields, arrays ordered by ID and UTC epoch milliseconds.
 * SHA-256 covers the UTF-8 payload object (including version and timestamp). This detects corruption.
 * Anyone able to replace the file can also replace its checksum. The caller must protect this
 * plaintext with authenticated encryption before storage or transport.
 *
 * Both entry points throw [BackupException] with only an error category on invalid input.
 */
class VaultExportCodec(private val limits: BackupLimits = BackupLimits()) {
    fun encode(
        records: VaultRecords,
        exportedAtMillis: Long,
        includeConversations: Boolean = false,
    ): String {
        val payload = Payload(
            VERSION, exportedAtMillis,
            records.people.sortedBy { it.id },
            records.facts.sortedBy { it.id },
            records.handles.sortedBy { it.id },
            if (includeConversations) records.conversations.sortedBy { it.id } else null,
        )
        validate(payload)
        return Json.encodeToString(Envelope(payload, digest(payload)))
    }

    fun decode(json: String): DecodedBackup {
        // UTF-8 uses at least one byte per UTF-16 unit. Reject obviously oversized input first.
        val maxWireBytes = limits.maxPayloadBytes.toLong() + ENVELOPE_BYTES
        if (json.length > maxWireBytes || utf8(json).size > maxWireBytes) fail(BackupError.LIMIT_EXCEEDED)
        val envelope = try {
            Json.decodeFromString<Envelope>(json)
        } catch (_: IllegalArgumentException) {
            fail(BackupError.TAMPERED_OR_CORRUPT)
        }
        val payload = envelope.payload
        // Requiring the canonical envelope also rejects repeated keys, alternate primitive types
        // and trailing content which a permissive parser might silently discard.
        if (digest(payload) != envelope.sha256 || Json.encodeToString(envelope) != json) {
            fail(BackupError.TAMPERED_OR_CORRUPT)
        }
        if (payload.schemaVersion != VERSION) fail(BackupError.UNSUPPORTED_VERSION)
        validate(payload)
        return DecodedBackup(
            payload.schemaVersion, payload.exportedAtMillis,
            VaultRecords(
                Collections.unmodifiableList(payload.people),
                Collections.unmodifiableList(payload.facts),
                Collections.unmodifiableList(payload.handles),
                Collections.unmodifiableList(payload.conversations.orEmpty()),
            ),
        )
    }

    private fun utf8(text: String): ByteArray = try {
        text.encodeToByteArray(throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        fail(BackupError.TAMPERED_OR_CORRUPT)
    }

    private fun digest(payload: Payload): String {
        val bytes = utf8(Json.encodeToString(payload))
        if (bytes.size > limits.maxPayloadBytes) fail(BackupError.LIMIT_EXCEEDED)
        return MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    }

    private fun validate(payload: Payload) {
        if (payload.people.size > limits.maxPeople) fail(BackupError.LIMIT_EXCEEDED)
        val people = uniqueIds(payload.people) { it.id }
        uniqueIds(payload.facts) { it.id }
        uniqueIds(payload.handles) { it.id }
        uniqueIds(payload.conversations.orEmpty()) { it.id }
        for (person in payload.people) {
            if (person.displayName.isBlank() || person.displayName.length > 100 ||
                person.createdAtMillis > person.updatedAtMillis
            ) fail(BackupError.INVALID_RECORD)
        }
        val counts = mutableMapOf<String, Int>()
        for (fact in payload.facts) {
            if (fact.personId !in people) fail(BackupError.ORPHAN)
            if (fact.category.isBlank() || fact.value.isBlank() || fact.value.length > 2_000 ||
                fact.createdAtMillis > fact.updatedAtMillis ||
                (fact.provenance == Provenance.USER_ENTERED && !fact.confirmed)
            ) fail(BackupError.INVALID_RECORD)
            val count = (counts[fact.personId] ?: 0) + 1
            if (count > limits.maxFactsPerPerson) fail(BackupError.LIMIT_EXCEEDED)
            counts[fact.personId] = count
        }
        val keys = mutableSetOf<HandleKey>()
        for (link in payload.handles) {
            if (link.personId !in people) fail(BackupError.ORPHAN)
            if (!keys.add(link.key())) fail(BackupError.DUPLICATE_HANDLE)
        }
        for (note in payload.conversations.orEmpty()) {
            if (note.personId !in people) fail(BackupError.ORPHAN)
            if (note.summary.length > 2_000) fail(BackupError.INVALID_RECORD)
        }
    }

    private fun <T> uniqueIds(items: List<T>, id: (T) -> String): Set<String> {
        val ids = mutableSetOf<String>()
        for (item in items) {
            val key = id(item)
            if (key.isBlank()) fail(BackupError.INVALID_RECORD)
            if (!ids.add(key)) fail(BackupError.DUPLICATE_ID)
        }
        return ids
    }

    private companion object {
        const val VERSION = 1
        // Compact ASCII wrapper, including the 64 hexadecimal digest characters.
        val ENVELOPE_BYTES = """{"payload":,"sha256":""}""".length + 64
    }
}

private fun fail(error: BackupError): Nothing = throw BackupException(error)

internal data class HandleKey(val platform: String, val normalized: String) {
    override fun toString() = "HandleKey(redacted)"
}

private val platformKey = Regex("[a-z0-9][a-z0-9._-]{0,99}")

/** Follow X Vault's Channel.forApp and ChannelLink.keyOf rules without depending on Android modules. */
internal fun VaultHandle.key(): HandleKey {
    val channel = platform.trim().lowercase(Locale.ROOT)
    val trimmed = handle.trim()
    val bare = trimmed.removePrefix("@").trim()
    if (!platformKey.matches(channel) || trimmed.length > 200 || bare.isEmpty()) fail(BackupError.INVALID_RECORD)
    val digits = bare.filter { it in '0'..'9' }
    val phone = digits.length >= 3 && bare.withIndex().all { (index, char) ->
        char in '0'..'9' || char in " ().-" || (char == '+' && index == 0)
    }
    val normalized = if (phone) {
        (if (bare.startsWith('+')) "+" else "") + digits
    } else bare.lowercase(Locale.ROOT)
    return HandleKey(channel, normalized)
}
