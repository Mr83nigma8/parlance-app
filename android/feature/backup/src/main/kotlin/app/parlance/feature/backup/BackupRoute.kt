package app.parlance.feature.backup

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Android saves the route, so it carries nothing. */
@Serializable
data object BackupRoute : NavKey
