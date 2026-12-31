package app.parlance.feature.settings

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import app.parlance.core.gateway.ChatGptConnect
import app.parlance.core.gateway.ChatGptState
import dagger.hilt.android.AndroidEntryPoint
import java.net.URI
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps Parlance awake while he signs in on ChatGPT's page. The page hands its answer to an address on this
 * phone, and Android puts an app that's out of sight to sleep after a minute or so, so nobody would be there
 * to take it. It does nothing else, and stops as soon as he's signed in or gives up, or after three minutes,
 * when Android ends it. Coming back to Parlance finishes the sign-in either way.
 */
@AndroidEntryPoint
class SignInService : Service() {

    @Inject
    lateinit var chatGpt: ChatGptConnect

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } else {
            startForeground(NOTIFICATION, notification)
        }
        scope.launch {
            chatGpt.state.first { it != ChatGptState.SigningIn }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val channel = NotificationChannel(CHANNEL, getString(R.string.settings_sign_in_channel), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.settings_ic_settings)
            .setContentTitle(getString(R.string.settings_sign_in_notification))
            .setOngoing(true)
            .build()
    }

    internal companion object {
        private const val CHANNEL = "sign-in"
        private const val NOTIFICATION = 7301

        /** Called while Parlance is in front, as Android asks. Signing in still works without it. */
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, SignInService::class.java))
            } catch (_: IllegalStateException) {
                // Android didn't want it now.
            }
        }
    }
}

/**
 * Opens OpenAI's page on top of Parlance in his own browser, where he may be signed in to ChatGPT already.
 * It goes to the browser by name, so an installed ChatGPT app can't take it: only a browser brings the
 * answer back. False when there's no browser.
 */
internal fun openSignInPage(activity: Activity, page: URI): Boolean {
    val address = Uri.parse(page.toString())
    val view = Intent(Intent.ACTION_VIEW, address).addCategory(Intent.CATEGORY_BROWSABLE)
    val usual = activity.packageManager.resolveActivity(anyWebsite, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    // "android" stands for the question which browser to use: then Android asks him.
    if (usual != null && usual != "android") view.setPackage(usual)
    // Asks the browser for a tab over Parlance, which a browser without them opens as usual.
    view.putExtras(
        Bundle().apply {
            putBinder("android.support.customtabs.extra.SESSION", null)
            putInt("android.support.customtabs.extra.TOOLBAR_COLOR", Color.BLACK)
        },
    )
    return try {
        SignInService.start(activity)
        activity.startActivity(view)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

private val anyWebsite = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)

/** Brings Parlance back to the front the way he left it, closing the browser's tab on top of it. */
internal fun comeBack(activity: Activity) {
    if (activity.isDestroyed) return
    activity.startActivity(Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
}
