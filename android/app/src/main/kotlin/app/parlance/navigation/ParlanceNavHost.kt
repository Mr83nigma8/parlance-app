package app.parlance.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.parlance.R
import app.parlance.core.common.BuildEdition
import app.parlance.feature.reply.ReplyRoute
import app.parlance.feature.reply.ReplyScreen
import app.parlance.feature.welcome.WelcomeRoute
import app.parlance.feature.welcome.WelcomeScreen

/**
 * The app's screens. Each feature module provides its route key and screen; this maps keys to screens.
 *
 * @param startRoute the first screen: the welcome screen, or the reply screen when text was shared in.
 * @param onExit closes this window, for Back on the first screen.
 */
@Composable
fun ParlanceNavHost(edition: BuildEdition, versionName: String, startRoute: NavKey, onExit: () -> Unit) {
    val backStack = rememberNavBackStack(startRoute)
    val goBack: () -> Unit = {
        if (backStack.size > 1) backStack.removeLastOrNull() else onExit()
    }

    NavDisplay(
        backStack = backStack,
        onBack = { goBack() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            // Each screen gets its own ViewModels, cleared when it leaves the back stack:
            // leaving the reply screen forgets the pasted conversation.
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = { key ->
            when (key) {
                WelcomeRoute -> NavEntry(key) {
                    WelcomeScreen(
                        appName = stringResource(R.string.app_name),
                        edition = edition,
                        versionName = versionName,
                        onGetReplyIdeas = {
                            if (backStack.lastOrNull() != ReplyRoute) backStack.add(ReplyRoute)
                        },
                    )
                }

                ReplyRoute -> NavEntry(key) {
                    ReplyScreen(onBack = goBack)
                }

                else -> error("Unknown route: $key")
            }
        },
    )
}
