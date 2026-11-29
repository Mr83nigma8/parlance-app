package app.parlance.feature.welcome

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation key for the welcome screen. Keys are serializable so the back stack survives configuration changes. */
@Serializable
data object WelcomeRoute : NavKey
