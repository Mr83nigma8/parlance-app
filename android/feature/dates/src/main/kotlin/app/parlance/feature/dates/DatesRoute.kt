package app.parlance.feature.dates

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** No person or plan travels in navigation or Android saved state. */
@Serializable
data object DatesRoute : NavKey
