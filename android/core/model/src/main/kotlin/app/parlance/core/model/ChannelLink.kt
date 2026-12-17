package app.parlance.core.model

import java.time.Instant
import java.util.Locale

/**
 * A confirmed way to reach a Connection: an app plus the person's handle in that app. A link
 * exists only after the user confirmed it, and each handle belongs to at most one Connection.
 * [toString] shows only IDs.
 */
data class ChannelLink(
    val id: ChannelLinkId,
    val connectionId: ConnectionId,
    val channel: Channel,
    /** Personal text: the handle or phone number, as the user confirmed it. */
    val handle: String,
    val confirmedAt: Instant,
) {
    override fun toString(): String = "ChannelLink(id=${id.value}, connectionId=${connectionId.value})"

    companion object {
        const val MAX_HANDLE_LENGTH = 200

        private const val MIN_PHONE_DIGITS = 3
        private const val PHONE_PUNCTUATION = " ().-"

        /**
         * The form handles are compared in: without surrounding spaces, a leading @ or letter
         * case, and phone numbers as their digits only (keeping a leading +). There is no fuzzy
         * matching: handles that are merely similar stay different.
         */
        fun keyOf(handle: String): String {
            val trimmed = handle.trim()
            require(trimmed.length in 1..MAX_HANDLE_LENGTH) {
                "A handle is 1 to $MAX_HANDLE_LENGTH characters."
            }
            val bare = trimmed.removePrefix("@").trim()
            val key = if (looksLikePhoneNumber(bare)) {
                (if (bare.startsWith('+')) "+" else "") + bare.filter { it in '0'..'9' }
            } else {
                bare.lowercase(Locale.ROOT)
            }
            require(key.isNotEmpty()) { "A handle needs at least one letter or digit." }
            return key
        }

        private fun looksLikePhoneNumber(text: String): Boolean =
            text.count { it in '0'..'9' } >= MIN_PHONE_DIGITS &&
                text.withIndex().all { (index, char) ->
                    char in '0'..'9' || char in PHONE_PUNCTUATION || (char == '+' && index == 0)
                }
    }
}
