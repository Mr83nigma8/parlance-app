package app.parlance.feature.assist

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

/** Screen reading and the bubble, as Settings shows them. */
interface AssistSetup {
    /** True when Parlance Assist (screen reading) is turned on in the phone's accessibility settings. */
    fun isScreenReadingOn(): Boolean

    /** True when Parlance may appear on top of other apps, which the bubble needs. */
    fun canAppearOnTop(): Boolean

    /** Whether the owner wants the bubble: on until they turn it off. */
    fun isBubbleOn(): Boolean

    /** True while the bubble is on screen. */
    fun isBubbleShowing(): Boolean

    /** Turns the bubble on (it shows at once if it's allowed) or off (it goes at once). Only this choice is stored. */
    fun setBubbleOn(on: Boolean)

    /** Whether Reply ideas opens beside the chat while the phone is unfolded: yes, until he turns it off. */
    fun opensBesideChat(): Boolean

    fun setOpensBesideChat(beside: Boolean)

    /** Whether a tap on the bubble takes pictures while he scrolls: yes, until he wants only the words on screen. */
    fun takesPictures(): Boolean

    fun setTakesPictures(pictures: Boolean)

    /** Whether the bubble's pictures go to Gemini as soon as he taps Done, without his checking them: only once he says so. */
    fun goesStraightToIdeas(): Boolean

    fun setGoesStraightToIdeas(straight: Boolean)

    /** Shows the bubble if the owner wants it and it's allowed, such as just after "Appear on top" was allowed. */
    fun showBubbleIfWanted()
}

/** [AssistSetup] on the phone. Main thread only, like the bubble. */
class AndroidAssistSetup(context: Context) : AssistSetup {
    private val context = context.applicationContext

    override fun isScreenReadingOn(): Boolean {
        if (AssistAccessibilityService.current != null) return true
        // He turned it on, and Android is still starting it, such as right after an update or a restart.
        val turnedOn = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        if (turnedOn.orEmpty().split(':').any { isOwnService(it, context.packageName) }) return true
        val enabled = context.getSystemService(AccessibilityManager::class.java)
            ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .orEmpty()
        return enabled.any { isOwnService(it.id, context.packageName) }
    }

    override fun canAppearOnTop(): Boolean = Settings.canDrawOverlays(context)

    override fun isBubbleOn(): Boolean = !BubblePrefs.isHidden(context)

    override fun isBubbleShowing(): Boolean = BubbleController.isShowing

    override fun setBubbleOn(on: Boolean) {
        if (on) {
            BubblePrefs.setHidden(context, false)
            BubbleController.show(context)
        } else {
            BubbleController.hideByUser(context)
        }
    }

    override fun opensBesideChat(): Boolean = BubblePrefs.opensBeside(context)

    override fun setOpensBesideChat(beside: Boolean) = BubblePrefs.setOpensBeside(context, beside)

    override fun takesPictures(): Boolean = BubblePrefs.takesPictures(context)

    override fun setTakesPictures(pictures: Boolean) {
        BubblePrefs.setTakesPictures(context, pictures)
        if (!pictures) BubblePictures.cancel()
    }

    override fun goesStraightToIdeas(): Boolean = BubblePrefs.goesStraightToIdeas(context)

    override fun setGoesStraightToIdeas(straight: Boolean) = BubblePrefs.setGoesStraightToIdeas(context, straight)

    override fun showBubbleIfWanted() {
        BubbleController.showIfWanted(context)
    }
}

/** True when the accessibility service ID [id] ("package/class") belongs to the app [packageName]. */
internal fun isOwnService(id: String?, packageName: String): Boolean = id?.startsWith("$packageName/") == true

/**
 * Opens the phone's accessibility settings, where Parlance Assist is turned on (on a Galaxy:
 * Accessibility > Installed apps > Parlance Assist). False if the phone has no such screen.
 */
fun openScreenReadingSettings(context: Context): Boolean = open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

/** Opens the "Appear on top" switch for Parlance (Android calls it Display over other apps). */
fun openAppearOnTopSettings(context: Context): Boolean =
    open(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri(context))) ||
        open(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))

/** Opens Parlance's App info page, whose ⋮ menu has Allow restricted settings for an app installed from a file. */
fun openAppInfo(context: Context): Boolean =
    open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context)))

private fun packageUri(context: Context): Uri = Uri.fromParts("package", context.packageName, null)

private fun open(context: Context, intent: Intent): Boolean {
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
