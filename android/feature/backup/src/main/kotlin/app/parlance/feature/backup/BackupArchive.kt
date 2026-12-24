package app.parlance.feature.backup

import app.parlance.core.backupparts.BackupPart
import app.parlance.core.vaultexport.VaultExportCodec
import app.parlance.core.vaultexport.VaultRecords
import java.nio.ByteBuffer

internal class PartBytes(val part: BackupPart, val bytes: ByteArray)

internal class BackupArchive(val records: VaultRecords, val parts: List<PartBytes>) {
    private var cleared = false

    @Synchronized
    fun copyBytes(section: PartBytes): ByteArray? = if (cleared) null else section.bytes.copyOf()

    @Synchronized
    fun clear() {
        cleared = true
        parts.forEach { it.bytes.fill(0) }
    }
}

internal class BackupTooLarge : Exception()

/** Version 2 frames the existing People document and each versioned section inside one seal. */
internal class BackupArchiveCodec(parts: Set<BackupPart>) {
    private val people = VaultExportCodec()
    private val registered = parts.associateBy { it.id }.toSortedMap()

    init {
        require(registered.size == parts.size && registered.size <= 32)
        require(parts.all { it.id.matches(Regex("[a-z]{1,32}")) && it.version > 0 })
    }

    suspend fun save(records: VaultRecords, password: String): ByteArray? {
        val vault = people.encode(records, System.currentTimeMillis(), includeConversations = false).encodeToByteArray()
        val sections = mutableListOf<PartBytes>()
        try {
            var size = 8L + vault.size
            for (part in registered.values) {
                val bytes = part.export() ?: continue
                sections += PartBytes(part, bytes)
                size += 12L + part.id.length + bytes.size
                if (size > BackupFile.MAX_BODY_BYTES) throw BackupTooLarge()
            }
            if (records.people.isEmpty() && sections.isEmpty()) return null
            val buffer = ByteBuffer.allocate(size.toInt())
            try {
                buffer.putInt(vault.size).put(vault).putInt(sections.size)
                for (section in sections) {
                    val id = section.part.id.encodeToByteArray()
                    buffer.putInt(id.size).put(id).putInt(section.part.version)
                    buffer.putInt(section.bytes.size).put(section.bytes)
                }
                return BackupFile.sealParts(buffer.array(), password)
            } finally {
                buffer.array().fill(0)
            }
        } finally {
            vault.fill(0)
            sections.forEach { it.bytes.fill(0) }
        }
    }

    fun open(file: ByteArray, password: String): BackupArchive {
        if (!BackupFile.hasParts(file)) {
            return BackupArchive(people.decode(BackupFile.open(file, password)).records, emptyList())
        }
        val body = BackupFile.decrypt(file, password)
        val sections = mutableListOf<PartBytes>()
        var complete = false
        try {
            val input = ByteBuffer.wrap(body)
            val vault = input.block()
            val records = try {
                people.decode(vault.decodeToString(throwOnInvalidSequence = true)).records
            } finally {
                vault.fill(0)
            }
            val count = input.int
            require(count in 0..registered.size)
            val seen = mutableSetOf<String>()
            repeat(count) {
                val id = input.block(32).decodeToString(throwOnInvalidSequence = true)
                val part = requireNotNull(registered[id])
                require(seen.add(id) && input.int == part.version)
                sections += PartBytes(part, input.block())
            }
            require(!input.hasRemaining())
            complete = true
            return BackupArchive(records, sections)
        } finally {
            body.fill(0)
            if (!complete) sections.forEach { it.bytes.fill(0) }
        }
    }

    private fun ByteBuffer.block(max: Int = BackupFile.MAX_BODY_BYTES): ByteArray {
        val length = int
        require(length in 1..minOf(max, remaining()))
        return ByteArray(length).also { get(it) }
    }
}
