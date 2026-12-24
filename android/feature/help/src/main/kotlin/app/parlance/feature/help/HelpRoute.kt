package app.parlance.feature.help

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation 3 route for the in-app Help guide (issue #191). Carries no personal data. */
@Serializable
data object HelpRoute : NavKey
