package app.parlance.core.backupparts

/** One feature's portable data. Empty means null, an unreadable store must throw. */
interface BackupPart {
    val id: String
    val version: Int
    suspend fun export(): ByteArray?

    /** Only freshly created people appear in [people]. False means skipped, never a write failure. */
    suspend fun restore(bytes: ByteArray, people: Map<String, String> = emptyMap(), replace: Boolean = false): Boolean
}

/** The wire model and the local, encrypted store are both owned by the feature. */
class StoredPart<T : Any>(
    override val id: String,
    private val read: suspend () -> T?,
    private val empty: (T) -> Boolean,
    private val encode: (T) -> String,
    private val decode: (String) -> T,
    private val save: suspend (T) -> Boolean,
    private val remap: (T, Map<String, String>) -> T = { state, _ -> state },
    override val version: Int = 1,
) : BackupPart {
    override suspend fun export(): ByteArray? {
        val value = checkNotNull(read())
        return if (empty(value)) null else encode(value).encodeToByteArray()
    }

    override suspend fun restore(bytes: ByteArray, people: Map<String, String>, replace: Boolean): Boolean {
        val restored = remap(decode(bytes.decodeToString(throwOnInvalidSequence = true)), people)
        // In particular, never erase the destination if all the source IDs were skipped.
        if (empty(restored)) return false
        val existing = checkNotNull(read())
        if (!replace && !empty(existing)) return false
        check(save(restored))
        return true
    }
}

/** Keep the explicit unscoped bucket only. An unknown person never becomes a general entry. */
fun <T> Map<String, T>.restoredKeys(people: Map<String, String>, general: String? = null): Map<String, T> =
    buildMap {
        for ((old, value) in this@restoredKeys) {
            val key = if (old == general) old else people[old] ?: continue
            require(!containsKey(key))
            put(key, value)
        }
    }
