package app.parlance

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import app.parlance.core.common.BuildEdition
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.feature.reply.ReplyRoute
import app.parlance.feature.reply.SharedConversationInbox
import app.parlance.feature.welcome.WelcomeRoute
import app.parlance.navigation.ParlanceNavHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * The app's only activity. Folding or unfolding the phone doesn't restart it: the manifest says it
 * handles size, orientation and density changes itself, so Compose lays the current screen out
 * again for the new window, and each screen's state, focus and keyboard stay as they were.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var edition: BuildEdition

    @Inject
    lateinit var sharedConversations: SharedConversationInbox

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Text shared from another app opens the reply screen directly, and Back returns to that app.
        // Only a fresh share hands its text over (in memory); after a restore the screen keeps its own state.
        val openedByShare = ShareIntents.isTextShare(intent)
        if (savedInstanceState == null) {
            ShareIntents.sharedText(intent)?.let(sharedConversations::deliver)
        }
        val startRoute: NavKey = if (openedByShare) ReplyRoute else WelcomeRoute
        setContent {
            ParlanceTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ParlanceNavHost(
                        edition = edition,
                        versionName = BuildConfig.VERSION_NAME,
                        startRoute = startRoute,
                        onExit = ::finish,
                    )
                }
            }
        }
    }
}
