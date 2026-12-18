package app.parlance.feature.keyboard

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager

/** A keyboard turned on in the phone's settings, which the owner can choose to switch back to. */
data class KeyboardChoice(val id: String, val label: String)

/** How ready Parlance Keyboard is, for screens that hand it a reply. */
enum class KeyboardReadiness {
    /** Parlance Keyboard isn't turned on in the phone's keyboard list yet. */
    TURNED_OFF,

    /** It's on, but no main keyboard is chosen in Settings, or the chosen one was turned off. */
    NO_MAIN_KEYBOARD,

    /** It's on, and it knows which keyboard to switch back to. */
    READY,
}

/**
 * The phone's keyboards, and the owner's main keyboard: the one Parlance Keyboard switches back to.
 * Only the main keyboard's ID is stored. Nothing typed or inserted is ever stored.
 */
interface KeyboardSetup {
    /** True when Parlance Keyboard is turned on in the phone's keyboard list. */
    fun isParlanceKeyboardOn(): Boolean

    /** The keyboards turned on in the phone's settings that Parlance Keyboard can switch back to. */
    fun switchBackChoices(): List<KeyboardChoice>

    /** The ID of the keyboard the owner chose, or null. It may since have been turned off. */
    fun mainKeyboardId(): String?

    /** Remembers the keyboard [id] as the owner's main keyboard. */
    fun chooseMainKeyboard(id: String)
}

/** The owner's main keyboard, if one is chosen and it's still turned on; otherwise null. */
fun KeyboardSetup.usableMainKeyboardId(): String? {
    val id = mainKeyboardId() ?: return null
    return id.takeIf { switchBackChoices().any { choice -> choice.id == id } }
}

/** Whether Parlance Keyboard is on and knows where to switch back to. */
fun KeyboardSetup.readiness(): KeyboardReadiness = when {
    !isParlanceKeyboardOn() -> KeyboardReadiness.TURNED_OFF
    usableMainKeyboardId() == null -> KeyboardReadiness.NO_MAIN_KEYBOARD
    else -> KeyboardReadiness.READY
}

/**
 * Opens the phone's keyboard list, where Parlance Keyboard is turned on (on a Galaxy: Settings >
 * General management > Keyboard list and default). False if the phone has no such screen.
 */
fun openKeyboardList(context: Context): Boolean {
    val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

/** A keyboard as Android lists it, before Parlance picks the ones to offer. */
internal class EnabledKeyboard(
    val id: String,
    val label: String,
    val packageName: String,
    val subtypeModes: List<String>,
)

/**
 * The keyboards to offer as the main keyboard, in Android's order: every turned-on keyboard except
 * Parlance Keyboard itself ([ownPackage]) and voice-only input such as Google voice typing. A
 * keyboard that declares no subtypes counts as a keyboard.
 */
internal fun keyboardChoices(enabled: List<EnabledKeyboard>, ownPackage: String): List<KeyboardChoice> =
    enabled
        .filter { it.packageName != ownPackage }
        .filter { it.subtypeModes.isEmpty() || KEYBOARD_MODE in it.subtypeModes }
        .map { KeyboardChoice(id = it.id, label = it.label) }

private const val KEYBOARD_MODE = "keyboard"

/**
 * [KeyboardSetup] on the phone: Android's list of turned-on keyboards, and the main keyboard's ID
 * in a small private preferences file. Android backup never copies it (the app's backup rules
 * exclude all of its data).
 */
internal class AndroidKeyboardSetup(context: Context) : KeyboardSetup {

    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    override fun isParlanceKeyboardOn(): Boolean = enabledKeyboards().any { it.packageName == appContext.packageName }

    override fun switchBackChoices(): List<KeyboardChoice> = keyboardChoices(
        enabled = enabledKeyboards().map { info ->
            EnabledKeyboard(
                id = info.id,
                label = info.loadLabel(appContext.packageManager).toString(),
                packageName = info.packageName,
                subtypeModes = (0 until info.subtypeCount).map { index -> info.getSubtypeAt(index).mode },
            )
        },
        ownPackage = appContext.packageName,
    )

    override fun mainKeyboardId(): String? = preferences.getString(MAIN_KEYBOARD_ID, null)

    override fun chooseMainKeyboard(id: String) {
        preferences.edit().putString(MAIN_KEYBOARD_ID, id).apply()
    }

    private fun enabledKeyboards(): List<InputMethodInfo> =
        appContext.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList.orEmpty()

    private companion object {
        const val FILE_NAME = "parlance-keyboard"
        const val MAIN_KEYBOARD_ID = "main_keyboard_id"
    }
}
