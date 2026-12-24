package app.parlance.feature.keyboardrules

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation destination for per-app Parlance Keyboard rules. Holds no personal text. */
@Serializable
data object KeyboardRulesRoute : NavKey
