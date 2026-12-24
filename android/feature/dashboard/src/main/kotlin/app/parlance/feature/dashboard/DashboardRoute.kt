package app.parlance.feature.dashboard

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation key for the dashboard. It holds nothing, so nothing personal reaches saved state. */
@Serializable
data object DashboardRoute : NavKey
