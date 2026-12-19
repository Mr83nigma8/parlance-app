package app.parlance.feature.connections

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Navigation key for X Vault's People screens. It carries nothing, because Android saves
 * navigation keys: the open person's ID is kept by the screen's own saved state instead.
 */
@Serializable
data object PeopleRoute : NavKey
