package app.parlance.navigation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.accessibility.AccessibilityManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.R
import app.parlance.core.model.ListedApps
import app.parlance.di.assistSetup
import app.parlance.feature.welcome.HomeBubble
import app.parlance.feature.welcome.HomePlace
import java.time.LocalTime

/** The website, for when its app isn't on the phone. */
private const val SDC_SITE = "https://www.sdc.com"

/** SDC and BLK, the two places he uses most (owner, 2026-12-28): the app, or for SDC its website. */
private fun Context.placesHeUses(): List<Pair<Int, Intent>> {
    fun app(name: String): Intent? = packageManager.getLaunchIntentForPackage(name)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val sdc = ListedApps.everyChannelOf(ListedApps.SDC).map { it.key }.filter { '.' in it }.firstNotNullOfOrNull(::app)
        ?: Intent(Intent.ACTION_VIEW, Uri.parse(SDC_SITE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return listOfNotNull(R.string.home_open_sdc to sdc, app(ListedApps.BLK.key)?.let { R.string.home_open_blk to it })
}

/** His places, looked up again whenever the home screen shows, in case he has just installed one. */
@Composable
internal fun rememberHomePlaces(): List<HomePlace> {
    val context = LocalContext.current
    var places by remember { mutableStateOf(context.placesHeUses()) }
    LifecycleResumeEffect(context) {
        places = context.placesHeUses()
        onPauseOrDispose {}
    }
    return places.map { (label, intent) ->
        HomePlace(stringResource(label)) {
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                // No browser: there's nowhere to open it.
            }
        }
    }
}

<<<<<<< HEAD
/** Whether the bubble can read chats and profiles right now, checked again whenever that may have changed. */
=======
/** Whether the bubble can read chats and profiles, checked again whenever he comes back to the home screen. */
>>>>>>> revamp/steady
@Composable
internal fun rememberHomeBubble(onOpenSettings: () -> Unit): HomeBubble {
    val context = LocalContext.current
    val assist = remember(context) { context.assistSetup() }
    var ready by remember { mutableStateOf(assist.isBubbleOn() && assist.isScreenReadingOn()) }
    LifecycleResumeEffect(assist) {
        val look = { ready = assist.isBubbleOn() && assist.isScreenReadingOn() }
        look()
        // Android can still be starting the screen reader, such as right after an update or a restart.
        val manager = context.getSystemService(AccessibilityManager::class.java)
        val listener = AccessibilityManager.AccessibilityStateChangeListener { look() }
        manager?.addAccessibilityStateChangeListener(listener)
        onPauseOrDispose { manager?.removeAccessibilityStateChangeListener(listener) }
    }
    return HomeBubble(ready, onOpenSettings)
}

/** "Good morning", "Good afternoon" or "Good evening", by the phone's clock. */
@StringRes
internal fun greetingAt(time: LocalTime): Int = when (time.hour) {
    in 5..11 -> R.string.home_good_morning
    in 12..16 -> R.string.home_good_afternoon
    else -> R.string.home_good_evening
}
