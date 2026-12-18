package app.parlance.core.gateway

/**
 * The owner's Gemini API key. Parlance only ever sends it to Gemini in the x-goog-api-key header,
 * never in an address, and [toString] never shows it, so it can't reach logs or crash reports.
 * It isn't a data class on purpose: nothing generated may print it.
 */
class GeminiApiKey private constructor(internal val value: String) {

    /** The last four characters, which Settings shows so the owner can recognize the key. */
    val lastFour: String
        get() = value.takeLast(4)

    /** The key as UTF-8 bytes, only to store it encrypted. The caller wipes the array afterwards. */
    fun toBytes(): ByteArray = value.toByteArray(Charsets.UTF_8)

    override fun toString(): String = "GeminiApiKey(redacted)"

    companion object {
        // Google API keys are letters, digits, '-' and '_'. Anything else, such as a space inside,
        // means something other than a key was pasted.
        private val SHAPE = Regex("[A-Za-z0-9._-]{$MIN_LENGTH,$MAX_LENGTH}")

        /**
         * A key from pasted text, with spaces and line breaks around it removed. Null when the text
         * can't be an API key, so the person can be told before anything is saved or sent.
         */
        fun fromPasted(text: String): GeminiApiKey? {
            val trimmed = text.trimForGateway()
            return if (SHAPE.matches(trimmed)) GeminiApiKey(trimmed) else null
        }

        /** A key read back from storage, or null if the bytes can't be one. */
        fun fromStored(bytes: ByteArray): GeminiApiKey? = fromPasted(String(bytes, Charsets.UTF_8))
    }
}

private const val MIN_LENGTH = 20
private const val MAX_LENGTH = 200

/** What's saved in Settings. */
sealed interface StoredKey {
    /** A key is saved and was read. [toString] never shows it. */
    class Present(val key: GeminiApiKey) : StoredKey {
        override fun toString(): String = "StoredKey.Present(redacted)"
    }

    /** No key is saved. */
    data object Missing : StoredKey

    /** A key is saved but can't be read, for example because the Keystore key that wrapped it is gone. */
    data object Unreadable : StoredKey
}

/** Where the Gemini client reads the owner's key. Settings saves it, encrypted on the phone. */
interface GeminiKeySource {
    suspend fun storedKey(): StoredKey
}
