package app.parlance.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import app.parlance.R
import app.parlance.core.common.BuildEdition
import app.parlance.feature.welcome.WelcomeRoute
import app.parlance.feature.welcome.WelcomeScreen

/** The app's screens. Each feature module provides its route key and screen; this maps keys to screens. */
@Composable
fun ParlanceNavHost(edition: BuildEdition, versionName: String) {
    val backStack = rememberNavBackStack(WelcomeRoute)

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryProvider = { key ->
            when (key) {
                WelcomeRoute -> NavEntry(key) {
                    WelcomeScreen(
                        appName = stringResource(R.string.app_name),
                        edition = edition,
                        versionName = versionName,
                    )
                }

                else -> error("Unknown route: $key")
            }
        },
    )
}
