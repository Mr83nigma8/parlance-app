package app.parlance.feature.topics

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation destination for Things to talk about. Holds no personal text. */
@Serializable
data object TopicsRoute : NavKey
