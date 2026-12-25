package app.parlance.feature.studio

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object StudioRoute : NavKey

/** The editor with a photo from Photos already open. [photoId] is the library's random ID, never a file or an address. */
@Serializable
data class StudioEditRoute(val photoId: String) : NavKey
