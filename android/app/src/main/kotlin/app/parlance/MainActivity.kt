package app.parlance

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation3.runtime.NavKey
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.feature.assist.AssistReader
import app.parlance.feature.assist.BubbleController
import app.parlance.feature.recording.RecordingInbox
import app.parlance.feature.recording.RecordingRoute
import app.parlance.feature.reply.ReplyRoute
import app.parlance.feature.reply.SharedConversationInbox
import app.parlance.feature.settings.SettingsRoute
import app.parlance.feature.setup.SetupRoute
import app.parlance.feature.welcome.WelcomeRoute
import app.parlance.lock.LockedScreen
import app.parlance.lock.PhoneLock
import app.parlance.lock.PhoneUnlock
import app.parlance.navigation.ParlanceNavHost
import dagger.hilt.android.AndroidEntryPoint
import java.util.Collections
import java.util.WeakHashMap
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The app's only activity. Folding or unfolding the phone doesn't restart it: the manifest says it
 * handles size, orientation and density changes itself, so Compose lays the current screen out
 * again for the new window, and each screen's state, focus and keyboard stay as they were.
 *
 * Parlance's bubble opens it with [ACTION_REPLY_TO_CAPTURE] after reading a chat: the reply screen
 * then takes that chat from the in-memory hand-off, never from the Intent. With [ACTION_CHECK_PICTURES],
 * the recording screen takes the pictures the bubble took, the same way.
 *
 * However it opens, it keeps its screens out of recent-apps pictures (see [keepOutOfRecentsPictures]).
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var sharedConversations: SharedConversationInbox

    @Inject
    lateinit var sharedRecordings: RecordingInbox

    @Inject
    lateinit var lock: PhoneLock

    @Inject
    lateinit var phoneUnlock: PhoneUnlock

    override fun onCreate(savedInstanceState: Bundle?) {
        // Black and gold whatever the phone is set to, so the clock and icons on top are always light.
        val onBlack = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = onBlack, navigationBarStyle = onBlack)
        super.onCreate(savedInstanceState)
        keepOutOfRecentsPictures()
        // Text or pictures shared from another app open the reply screen directly, and Back returns to
        // that app. Only a fresh share hands them over (in memory); after a restore the screen keeps its
        // own state. Shared pictures go over as their addresses only: the reply screen reads them into
        // memory as soon as it opens, while Android's permission to read them lasts (issue #57).
        val sharedPictures = ShareIntents.sharedPictures(intent)
        val openedByShare = ShareIntents.isTextShare(intent) || sharedPictures.isNotEmpty()
        // A shared video opens the recording screen, which reads it in place (issue #118).
        val sharedVideo = ShareIntents.sharedVideo(intent)
        if (savedInstanceState == null) {
            sharedVideo?.let(sharedRecordings::deliver)
            ShareIntents.sharedText(intent)?.let(sharedConversations::deliver)
            if (sharedPictures.isNotEmpty()) sharedConversations.deliverScreenshots(sharedPictures)
        }
        // Before any screen's ViewModel exists, which would copy the share into saved state. Every
        // onCreate, because a recreated activity gets the original Intent back from Android.
        if (intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE) {
            setIntent(ShareIntents.withoutSharedContent(intent))
        }
        // The bubble's chat waits in memory for the reply screen, which takes it when it opens.
        val openedByBubble = intent?.action == ACTION_REPLY_TO_CAPTURE
        val startRoute: NavKey = when {
            sharedVideo != null || intent?.action == ACTION_CHECK_PICTURES -> RecordingRoute()
            openedByShare || openedByBubble -> ReplyRoute
            else -> shortcutFor(intent?.action)?.route ?: WelcomeRoute
        }
        // Not needed for anything on screen, so it waits until there is something on it.
        if (savedInstanceState == null) window.decorView.post { lifecycleScope.launch(Dispatchers.Default) { offerShortcuts() } }
        setContent {
            ParlanceTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val locked = lock.isLocked
                    // Still there while it's covered, so he goes on where he left off, but nothing can read it out.
                    Box(modifier = if (locked) Modifier.clearAndSetSemantics {} else Modifier) {
                        ParlanceNavHost(
                            versionName = BuildConfig.VERSION_NAME,
                            startRoute = startRoute,
                            onExit = ::finish,
                            onReadScreenshotInstead = ::readScreenshotInstead,
                            onScreen = {
                                screen = it
                                placeBubble()
                            },
                        )
                    }
                    if (locked) LockedScreen(onUnlock = { phoneUnlock.ask(this, lock::onUnlocked) }, onLeave = { moveTaskToBack(true) })
                }
            }
        }
    }

    /** The screen that shows, or null until the first one does. */
    private var screen: NavKey? = null
    private var inUse = false

    /**
     * The bubble keeps out of sight while Parlance fills the screen, except in Settings and Setup, where
     * he turns it on and wants to see it. Beside another app it stays, for that app.
     */
    private fun placeBubble() {
        val fills = inUse && !isInMultiWindowMode
        BubbleController.setParlanceInFront(fills && screen !is SettingsRoute && screen !is SetupRoute)
    }

    override fun onResume() {
        super.onResume()
        inUse = true
        placeBubble()
    }

    override fun onPause() {
        inUse = false
        placeBubble()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        lock.onShown()
        noteSharing(isInMultiWindowMode)
    }

    override fun onStop() {
        noteSharing(false)
        lock.onHidden()
        super.onStop()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        placeBubble()
        noteSharing(isInMultiWindowMode && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }

    private fun noteSharing(sharing: Boolean) {
        if (sharing) sharingTheScreen += this else sharingTheScreen -= this
    }

    /**
     * Recent apps shows a picture of each app's last screen, and Android keeps those pictures on the
     * phone. Parlance's screens can hold a chat (the reply screen, also when the bubble opens it) or
     * the end of the Gemini key (Settings), so on Android 13 and later it asks for no picture: recent
     * apps shows a plain card for Parlance instead (issue #44). Every [onCreate] asks, before anything
     * is drawn, so a recreated activity is covered too.
     *
     * This isn't `FLAG_SECURE`: the owner can still take screenshots of Parlance, and the screenshot
     * that Read a screenshot instead takes is of the chat app, after Parlance has closed. Android 12L
     * and older have no such setting; the owner's phone runs a newer Android.
     */
    private fun keepOutOfRecentsPictures() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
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

        /** Opens the recording screen with the pictures that Parlance's bubble just took. */
        const val ACTION_CHECK_PICTURES = "app.parlance.action.CHECK_PICTURES"

        /** By activity, because the bubble starts a new one before the old one has stopped. Main thread only. */
        private val sharingTheScreen: MutableSet<MainActivity> = Collections.newSetFromMap(WeakHashMap())

        /** Parlance is showing next to another app. */
        val sharesTheScreen: Boolean get() = sharingTheScreen.isNotEmpty()

        /**
         * The bubble's way in: a fresh task with the reply screen as its only screen, so Back returns
         * to the chat app. With [beside], Android opens it next to the chat, or full screen where it
         * can't. The Intent carries no chat.
         */
        fun replyToCaptureIntent(context: Context, beside: Boolean = false): Intent = bubbleIntent(context, ACTION_REPLY_TO_CAPTURE, beside)

        /** The same for its pictures, which open on the recording screen. The Intent carries none. */
        fun checkPicturesIntent(context: Context, beside: Boolean = false): Intent = bubbleIntent(context, ACTION_CHECK_PICTURES, beside)

        private fun bubbleIntent(context: Context, action: String, beside: Boolean): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .addFlags(if (beside) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0)
    }
}
