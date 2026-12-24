package app.parlance.feature.voice

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation key for X Voice. Holds nothing, so nothing personal reaches Android saved state. */
@Serializable
data object VoiceRoute : NavKey

/**
 * Supplies plain-English writing style guidance from X Voice (issue #142), bound with Hilt.
 * Never returns message text or names; returns null when paused, empty or unreadable.
 */
interface VoiceStyleSource {
    /**
     * Plain-English guidance for the requested [context] (for example "dating" or "friends"),
     * or for the owner's active style when [context] is null.
     */
    suspend fun guidance(context: String? = null): String?
}
