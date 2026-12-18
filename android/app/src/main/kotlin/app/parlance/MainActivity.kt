package app.parlance

import android.content.Context
import android.content.Intent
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
import app.parlance.feature.assist.AssistReader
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
 *
 * Parlance's bubble opens it with [ACTION_REPLY_TO_CAPTURE] after reading a chat: the reply screen
 * then takes that chat from the in-memory hand-off, never from the Intent.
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
        // The bubble's chat waits in memory for the reply screen, which takes it when it opens.
        val openedByBubble = intent?.action == ACTION_REPLY_TO_CAPTURE
        val startRoute: NavKey = if (openedByShare || openedByBubble) ReplyRoute else WelcomeRoute
        setContent {
            ParlanceTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ParlanceNavHost(
                        edition = edition,
                        versionName = BuildConfig.VERSION_NAME,
                        startRoute = startRoute,
                        onExit = ::finish,
                        onReadScreenshotInstead = ::readScreenshotInstead,
                    )
                }
            }
        }
    }

    /**
     * Screen reading got the chat wrong: close Parlance, so only the chat app is on screen, and read
     * one screenshot of it instead (Android asks first). Closing forgets the chat that was read.
     */
    private fun readScreenshotInstead() {
        AssistReader.readFromScreenshot(this)
        finish()
    }

    companion object {
        /** Opens the reply screen with the chat that Parlance's bubble just read. */
        const val ACTION_REPLY_TO_CAPTURE = "app.parlance.action.REPLY_TO_CAPTURE"

        /**
         * The bubble's way in: a fresh task with the reply screen as its only screen, so Back returns
         * to the chat app. The Intent carries no chat.
         */
        fun replyToCaptureIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_REPLY_TO_CAPTURE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
