package app.parlance

import androidx.annotation.StringRes

/**
 * The two versions of Parlance built from this codebase (see docs/DECISIONS.md).
 *
 * PLAY_SAFE reads screens only through assistant mode, the bubble's screenshot
 * capture, sharing and pasting. FULL adds the opt-in accessibility reader.
 */
enum class BuildEdition(@StringRes val labelRes: Int, val hasAccessibilityReader: Boolean) {
    PLAY_SAFE(R.string.edition_play_safe, hasAccessibilityReader = false),
    FULL(R.string.edition_full, hasAccessibilityReader = true);

    companion object {
        /** Maps a Gradle product flavor name to its edition. Unknown names fail loudly. */
        fun fromFlavor(flavor: String): BuildEdition = when (flavor) {
            "playSafe" -> PLAY_SAFE
            "full" -> FULL
            else -> throw IllegalArgumentException("Unknown build flavor: $flavor")
        }
    }
}
