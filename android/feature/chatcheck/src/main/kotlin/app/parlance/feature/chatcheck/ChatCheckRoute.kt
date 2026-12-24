package app.parlance.feature.chatcheck

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Android saves the route, so it never carries chat content. */
@Serializable
data object ChatCheckRoute : NavKey
