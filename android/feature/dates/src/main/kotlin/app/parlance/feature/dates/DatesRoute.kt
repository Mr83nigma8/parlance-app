package app.parlance.feature.dates

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** No person or plan travels in navigation or Android saved state. */
@Serializable
data object DatesRoute : NavKey

/** Date ideas for someone from Reply ideas. Who, and what their profile says, are passed in memory, never in this key. */
@Serializable
data object PersonalDatesRoute : NavKey
