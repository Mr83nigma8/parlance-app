package app.parlance.feature.connections

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.parlance.core.model.Channel

/**
 * The apps a handle can be linked in by hand, and how apps are named on screen. A channel is an
 * app's Android package name, the same one Parlance sees when it reads a chat from that app, so a
 * handle linked here is recognized there too.
 */
internal object Platforms {

    /** Messaging, social and dating apps, by package name, as each app's Play Store address shows it. */
    private val apps: List<Pair<String, String>> = listOf(
        "com.whatsapp" to "WhatsApp",
        "com.instagram.android" to "Instagram",
        "com.facebook.orca" to "Messenger",
        "org.telegram.messenger" to "Telegram",
        "org.thoughtcrime.securesms" to "Signal",
        "com.snapchat.android" to "Snapchat",
        "com.discord" to "Discord",
        "co.hinge.app" to "Hinge",
        "com.tinder" to "Tinder",
        "com.bumble.app" to "Bumble",
        "com.okcupid.okcupid" to "OkCupid",
        "com.grindrapp.android" to "Grindr",
        "com.pof.android" to "Plenty of Fish",
        "com.badoo.mobile" to "Badoo",
        "com.ftw_and_co.happn" to "happn",
        "com.coffeemeetsbagel" to "Coffee Meets Bagel",
    )

    private val names: Map<String, String> = apps.toMap()

    /** What Link a handle offers, in order: text messages first. */
    val choices: List<Channel> = listOf(Channel.SMS) + apps.map { (packageName, _) -> Channel(packageName) }

    /** The app's name, or null for text messages and for apps not in the list. */
    fun appName(channel: Channel): String? = names[channel.key]
}

/** How [channel] is named on screen: the app's name, "Text messages", or else its package name. */
@Composable
internal fun platformName(channel: Channel): String =
    if (channel == Channel.SMS) stringResource(R.string.people_platform_sms) else Platforms.appName(channel) ?: channel.key
