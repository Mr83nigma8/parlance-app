package app.parlance.feature.settings

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation key for Settings. It carries nothing: Android saves navigation keys. */
@Serializable
data object SettingsRoute : NavKey
