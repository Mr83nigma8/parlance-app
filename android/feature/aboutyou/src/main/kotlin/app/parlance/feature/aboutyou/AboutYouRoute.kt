package app.parlance.feature.aboutyou

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** About you. Holds nothing, so nothing personal reaches Android's saved state. */
@Serializable
data object AboutYouRoute : NavKey
