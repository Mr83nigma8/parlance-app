package app.parlance.core.studio

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Versioned JSON serialization for [EditStack]. Unknown fields from newer app versions are
 * safely ignored on read.
 */
object EditStackCodec {
    const val CURRENT_FORMAT_VERSION: Int = 1

    @Serializable
    internal data class SavedEditStack(
        val formatVersion: Int = CURRENT_FORMAT_VERSION,
        val stack: EditStack = EditStack.DEFAULT,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(stack: EditStack): String =
        json.encodeToString(
            SavedEditStack.serializer(),
            SavedEditStack(formatVersion = CURRENT_FORMAT_VERSION, stack = stack),
        )

    fun decode(rawJson: String): EditStack {
        val saved = json.decodeFromString(SavedEditStack.serializer(), rawJson)
        require(saved.formatVersion >= 1) { "Invalid formatVersion: ${saved.formatVersion}" }
        return saved.stack
    }
}
