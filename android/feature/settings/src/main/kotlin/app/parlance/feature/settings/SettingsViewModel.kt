package app.parlance.feature.settings

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.gateway.CapStatus
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.GeminiApiKey
import app.parlance.core.gateway.GeminiKeyTester
import app.parlance.core.gateway.KeyTestResult
import app.parlance.core.gateway.StoredKey
import app.parlance.feature.assist.AssistSetup
import app.parlance.feature.keyboard.KeyboardChoice
import app.parlance.feature.keyboard.KeyboardSetup
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

/** What's known about the saved key. Only its last four characters are ever kept here. */
sealed interface KeyStatus {
    data object Loading : KeyStatus

    data object Missing : KeyStatus

    data object Unreadable : KeyStatus

    data class Saved(val lastFour: String) : KeyStatus {
        override fun toString(): String = "Saved"
    }
}

/** Parlance Keyboard's part of Settings: whether it's on, and the main keyboard it switches back to. */
data class KeyboardSettings(
    val parlanceKeyboardOn: Boolean,
    /** The keyboards turned on in the phone's settings, other than Parlance Keyboard. */
    val choices: List<KeyboardChoice>,
    /** The chosen main keyboard, if it's still turned on. */
    val mainKeyboardId: String?,
    /** A main keyboard was chosen, but it has since been turned off. */
    val mainKeyboardTurnedOff: Boolean,
)

/** What the Settings screen shows. [toString] never shows the key or what's typed. */
/** Parlance Assist's part of Settings: the bubble, and the two permissions it needs. */
data class AssistSettings(
    /** Screen reading (the accessibility service) is turned on. */
    val screenReadingOn: Boolean,
    /** "Appear on top" is allowed, so the bubble can float over other apps. */
    val canAppearOnTop: Boolean,
    /** The owner wants the bubble. */
    val bubbleOn: Boolean,
    /** The bubble is on screen now. */
    val bubbleShowing: Boolean,
)

data class SettingsUiState(
    val key: KeyStatus,
    val showKeyInput: Boolean,
    val keyInput: String,
    val keyInputInvalid: Boolean,
    val saveFailed: Boolean,
    val testing: Boolean,
    val testResult: KeyTestResult?,
    val confirmingRemove: Boolean,
    val usage: CapStatus,
    val limitInput: String,
    val limitInvalid: Boolean,
    val limitSaved: Boolean,
    val keyboard: KeyboardSettings,
    val assist: AssistSettings,
) {
    val canSaveKey: Boolean get() = keyInput.isNotBlank()

    override fun toString(): String =
        "SettingsUiState(key=$key, keyInput=${keyInput.length} characters, testing=$testing, result=$testResult, usage=$usage)"
}

/**
 * Settings' state. The typed key lives only in memory, never in saved state, and is forgotten once
 * it's saved or the screen closes. Only the key's last four characters are read back for display.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val keyStore: GeminiKeyStore,
    private val cap: DailyRequestCap,
    private val keyTester: GeminiKeyTester,
    private val keyboardSetup: KeyboardSetup,
    private val assistSetup: AssistSetup,
) : ViewModel() {

    private var key by mutableStateOf<KeyStatus>(KeyStatus.Loading)
    private var replacing by mutableStateOf(false)
    private var keyInput by mutableStateOf("")
    private var keyInputInvalid by mutableStateOf(false)
    private var saveFailed by mutableStateOf(false)
    private var testing by mutableStateOf(false)
    private var testResult by mutableStateOf<KeyTestResult?>(null)
    private var confirmingRemove by mutableStateOf(false)
    private var usage by mutableStateOf(cap.status())
    private var limitInput by mutableStateOf(usage.limit.toString())
    private var limitInvalid by mutableStateOf(false)
    private var limitSaved by mutableStateOf(false)
    private var keyboard by mutableStateOf(readKeyboards())
    private var assist by mutableStateOf(readAssist())

    /** Everything the screen shows, recomputed when any part of it changes. */
    val state: SettingsUiState by derivedStateOf {
        SettingsUiState(
            key = key,
            showKeyInput = key == KeyStatus.Missing || key == KeyStatus.Unreadable || replacing,
            keyInput = keyInput,
            keyInputInvalid = keyInputInvalid,
            saveFailed = saveFailed,
            testing = testing,
            testResult = testResult,
            confirmingRemove = confirmingRemove,
            usage = usage,
            limitInput = limitInput,
            limitInvalid = limitInvalid,
            limitSaved = limitSaved,
            keyboard = keyboard,
            assist = assist,
        )
    }

    init {
        viewModelScope.launch { key = readKey() }
    }

    fun onKeyInputChange(text: String) {
        keyInput = text
        keyInputInvalid = false
        saveFailed = false
    }

    fun onSaveKey() {
        val parsed = GeminiApiKey.fromPasted(keyInput)
        if (parsed == null) {
            keyInputInvalid = true
            return
        }
        viewModelScope.launch {
            if (keyStore.save(parsed)) {
                keyInput = ""
                replacing = false
                testResult = null
                key = KeyStatus.Saved(parsed.lastFour)
            } else {
                saveFailed = true
            }
        }
    }

    fun onReplaceKey() {
        replacing = true
        testResult = null
    }

    fun onCancelReplace() {
        replacing = false
        keyInput = ""
        keyInputInvalid = false
        saveFailed = false
    }

    fun onRemoveKey() {
        confirmingRemove = true
    }

    fun onDismissRemove() {
        confirmingRemove = false
    }

    fun onConfirmRemove() {
        confirmingRemove = false
        viewModelScope.launch {
            keyStore.remove()
            key = KeyStatus.Missing
            replacing = false
            keyInput = ""
            testResult = null
        }
    }

    fun onTestKey() {
        if (testing) return
        testing = true
        testResult = null
        viewModelScope.launch {
            val result = keyTester.testKey()
            testResult = result
            testing = false
            usage = cap.status()
        }
    }

    fun onLimitInputChange(text: String) {
        limitInput = text.filter { it in '0'..'9' }.take(MAX_LIMIT_DIGITS)
        limitInvalid = false
        limitSaved = false
    }

    fun onSaveLimit() {
        val limit = limitInput.toIntOrNull()
        if (limit == null || limit !in DailyRequestCap.MIN_LIMIT..DailyRequestCap.MAX_LIMIT) {
            limitInvalid = true
            return
        }
        cap.setLimit(limit)
        usage = cap.status()
        limitInput = usage.limit.toString()
        limitSaved = true
    }

    /** Settings is showing again, perhaps after the owner turned a keyboard on or off: read the list again. */
    fun onRefreshKeyboards() {
        keyboard = readKeyboards()
    }

    /** Remembers the keyboard Parlance Keyboard switches back to. Only its ID is stored. */
    fun onChooseMainKeyboard(id: String) {
        keyboardSetup.chooseMainKeyboard(id)
        keyboard = readKeyboards()
    }

    /**
     * Settings is showing again, perhaps after the owner turned on screen reading or allowed "Appear
     * on top": check both again, and show the bubble if it's wanted and now allowed.
     */
    fun onRefreshAssist() {
        assistSetup.showBubbleIfWanted()
        assist = readAssist()
    }

    /** Turns the bubble on or off. Only that choice is stored. */
    fun onBubbleOnChange(on: Boolean) {
        assistSetup.setBubbleOn(on)
        assist = readAssist()
    }

    override fun onCleared() {
        // The screen closed: forget anything typed.
        keyInput = ""
    }

    private fun readKeyboards(): KeyboardSettings {
        val choices = keyboardSetup.switchBackChoices()
        val chosen = keyboardSetup.mainKeyboardId()
        val usable = chosen?.takeIf { id -> choices.any { it.id == id } }
        return KeyboardSettings(
            parlanceKeyboardOn = keyboardSetup.isParlanceKeyboardOn(),
            choices = choices,
            mainKeyboardId = usable,
            mainKeyboardTurnedOff = chosen != null && usable == null,
        )
    }

    private fun readAssist(): AssistSettings = AssistSettings(
        screenReadingOn = assistSetup.isScreenReadingOn(),
        canAppearOnTop = assistSetup.canAppearOnTop(),
        bubbleOn = assistSetup.isBubbleOn(),
        bubbleShowing = assistSetup.isBubbleShowing(),
    )

    private suspend fun readKey(): KeyStatus = when (val stored = keyStore.storedKey()) {
        is StoredKey.Present -> KeyStatus.Saved(stored.key.lastFour)
        StoredKey.Missing -> KeyStatus.Missing
        StoredKey.Unreadable -> KeyStatus.Unreadable
    }

    private companion object {
        const val MAX_LIMIT_DIGITS = 4
    }
}
