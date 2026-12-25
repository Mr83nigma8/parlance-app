package app.parlance.feature.topics

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation destination for Things to talk about. Holds no personal text. */
@Serializable
data object TopicsRoute : NavKey

/** Things to talk about, set up for a date. Who it's with is passed in memory, never in this key. */
@Serializable
data object DatePrepRoute : NavKey
