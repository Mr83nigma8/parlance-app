package app.parlance.core.imports

import java.time.Instant
import java.text.Normalizer
import java.util.Locale

enum class Source { WHATSAPP, TELEGRAM, INSTAGRAM, MESSENGER, SMS }
enum class MessageKind { TEXT, MEDIA, SYSTEM, DELETED }
enum class Side { ME, THEM, UNKNOWN }
enum class Problem { MALFORMED, AMBIGUOUS_DATE, MIXED_DATES, UNSAFE_XML }
data class ImportWarning(val line: Int, val problem: Problem)

/** A participant belongs to this import only. Do not automatically link to a Vault entry. */
class Participant internal constructor(val id: String, val name: String) {
    override fun toString() = "Participant"
}

class ImportedMessage internal constructor(
    val sender: Participant?,
    val time: Instant,
    val text: String,
    val kind: MessageKind,
    val edited: Boolean = false,
    val reply: Boolean = false,
    val forwarded: Boolean = false,
) {
    override fun toString() = "ImportedMessage(kind=$kind)"
}

data class OwnerCandidate(val participant: Participant, val matchesKnownName: Boolean, val count: Int)
data class MappedMessage(val side: Side, val message: ImportedMessage)

class ImportedChat internal constructor(
    val source: Source,
    val participants: List<Participant>,
    val messages: List<ImportedMessage>,
    val warnings: List<ImportWarning>,
) {
    /** Match whole names and handles only. The order is a suggestion, never confirmation. */
    fun ownerCandidates(knownNames: Collection<String> = emptyList()): List<OwnerCandidate> {
        fun key(value: String) = Normalizer.normalize(value.trim().removePrefix("@"), Normalizer.Form.NFC)
            .lowercase(Locale.ROOT)
        val known = knownNames.map(::key).filter { it.isNotBlank() }.toSet()
        val counts = messages.mapNotNull { it.sender }.groupingBy { it }.eachCount()
        return participants.map {
            OwnerCandidate(it, key(it.name) in known, counts[it] ?: 0)
        }.sortedWith(compareByDescending<OwnerCandidate> { it.matchesKnownName }.thenByDescending { it.count })
    }

    /** Only accept a participant explicitly selected from this conversation. */
    fun mapOwner(owner: Participant): List<MappedMessage> {
        require(owner in participants)
        return messages.map { message ->
            val side = when (message.sender) {
                null -> Side.UNKNOWN
                owner -> Side.ME
                else -> Side.THEM
            }
            MappedMessage(side, message)
        }
    }

    override fun toString() = "ImportedChat(source=$source, messages=${messages.size}, warnings=${warnings.size})"
}

internal class ChatBuilder(private val source: Source) {
    private val people = linkedMapOf<String, Participant>()
    val messages = mutableListOf<ImportedMessage>()
    private val warnings = mutableListOf<ImportWarning>()

    fun person(name: String, id: String = name) = people.getOrPut(id) { Participant(id, name) }

    fun warn(line: Int, problem: Problem = Problem.MALFORMED) {
        warnings += ImportWarning(line.coerceAtLeast(1), problem)
    }

    fun finish() = ImportedChat(source, people.values.toList(), messages.sortedBy { it.time }, warnings.toList())
}
