package app.parlance.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import app.parlance.feature.settings.OpenSettingsButton
import app.parlance.feature.settings.SettingsRoute
import app.parlance.feature.settings.SettingsScreen
import app.parlance.feature.welcome.WelcomeRoute
import app.parlance.feature.welcome.WelcomeScreen

/**
 * The app's screens. Each feature module provides its route key and screen; this maps keys to screens.
 *
 * @param startRoute the first screen: the welcome screen, or the reply screen when text was shared in
 *   or the bubble read a chat.
 * @param onExit closes this window, for Back on the first screen.
 * @param onReadScreenshotInstead closes this window and reads one screenshot of the chat that the
 *   bubble read, when screen reading got it wrong.
 */
@Composable
fun ParlanceNavHost(
    edition: BuildEdition,
    versionName: String,
    startRoute: NavKey,
    onExit: () -> Unit,
    onReadScreenshotInstead: () -> Unit = {},
) {
    val backStack = rememberNavBackStack(startRoute)
    val goBack: () -> Unit = {
        if (backStack.size > 1) backStack.removeLastOrNull() else onExit()
    }
    val openSettings: () -> Unit = {
        if (backStack.lastOrNull() != SettingsRoute) backStack.add(SettingsRoute)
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
                    // The welcome screen is a placeholder until onboarding, so Settings' gear sits
                    // in its top corner here rather than inside it.
                    Box(modifier = Modifier.fillMaxSize()) {
                        WelcomeScreen(
                            appName = stringResource(R.string.app_name),
                            edition = edition,
                            versionName = versionName,
                            onGetReplyIdeas = {
                                if (backStack.lastOrNull() != ReplyRoute) backStack.add(ReplyRoute)
                            },
                        )
                        OpenSettingsButton(
                            onClick = openSettings,
                            modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(4.dp),
                        )
                    }
                }

                ReplyRoute -> NavEntry(key) {
                    ReplyScreen(onBack = goBack, onOpenSettings = openSettings, onReadScreenshotInstead = onReadScreenshotInstead)
                }

                SettingsRoute -> NavEntry(key) {
                    SettingsScreen(onBack = goBack)
                }

                else -> error("Unknown route: $key")
            }
        },
    )
}
