package app.parlance.feature.settings

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.common.AppLock
import app.parlance.core.common.MyUsernames
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.Usernames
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

/** The lock on the whole app. [possible] is false on a phone with no screen lock to ask for. */
data class LockSettings(val on: Boolean, val possible: Boolean)

/** Stands in where there's no lock, such as in a preview. */
private object NoAppLock : AppLock {
    override val isOn = false
    override val canTurnOn = false
    override fun setOn(on: Boolean) = Unit
}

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
    /** While the phone is unfolded, Reply ideas opens beside the chat. */
    val opensBesideChat: Boolean,
    /** A tap on the bubble takes pictures while he scrolls, rather than reading the words on screen once. */
    val takesPictures: Boolean,
    /** Those pictures go to Gemini as soon as he taps Done, without his checking them. */
    val goesStraightToIdeas: Boolean,
)

/**
 * My usernames (issue #61): the owner's username on each site or app, and the form that adds or
 * changes one. [toString] shows only counts.
 */
data class UsernamesSettings(
    /** The saved usernames, oldest first; null while they're read, or when they're saved but can't be read. */
    val saved: List<OwnUsername>?,
    val unreadable: Boolean,
    val platformInput: String,
    val usernameInput: String,
    /** The saved username being changed, by its place in [saved]; null when adding one. */
    val editing: Int?,
    /** What was typed doesn't fit: an empty or overlong platform or username. */
    val inputInvalid: Boolean,
    val saveFailed: Boolean,
) {
    val canSave: Boolean get() = platformInput.isNotBlank() && usernameInput.isNotBlank() && !unreadable && saved != null

    override fun toString(): String = "UsernamesSettings(${saved?.size} saved, editing=$editing, unreadable=$unreadable)"
}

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
    val lock: LockSettings,
    val usernames: UsernamesSettings,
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
    private val myUsernames: MyUsernames,
    private val appLock: AppLock = NoAppLock,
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
    private var lock by mutableStateOf(readLock())
    private var savedUsernames by mutableStateOf<List<OwnUsername>?>(null)
    private var usernamesUnreadable by mutableStateOf(false)
    private var platformInput by mutableStateOf("")
    private var usernameInput by mutableStateOf("")
    private var editingUsername by mutableStateOf<Int?>(null)
    private var usernameInputInvalid by mutableStateOf(false)
    private var usernamesSaveFailed by mutableStateOf(false)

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
            lock = lock,
            usernames = UsernamesSettings(
                saved = savedUsernames,
                unreadable = usernamesUnreadable,
                platformInput = platformInput,
                usernameInput = usernameInput,
                editing = editingUsername,
                inputInvalid = usernameInputInvalid,
                saveFailed = usernamesSaveFailed,
            ),
        )
    }

    init {
        viewModelScope.launch { key = readKey() }
        viewModelScope.launch {
            val loaded = myUsernames.load()
            savedUsernames = loaded
            usernamesUnreadable = loaded == null
        }
    }

    fun onPlatformInputChange(text: String) {
        platformInput = text
        usernameInputInvalid = false
        usernamesSaveFailed = false
    }

    fun onUsernameInputChange(text: String) {
        usernameInput = text
        usernameInputInvalid = false
        usernamesSaveFailed = false
    }

    /** Adds the typed username, or saves the one being changed, encrypted. */
    fun onSaveUsername() {
        val saved = savedUsernames ?: return
        val entry = OwnUsername(platformInput.trim(), usernameInput.trim())
        if (Usernames.clean(listOf(entry)).isEmpty()) {
            usernameInputInvalid = true
            return
        }
        val editing = editingUsername
        val updated = if (editing != null && editing in saved.indices) {
            saved.mapIndexed { index, old -> if (index == editing) entry else old }
        } else {
            saved + entry
        }
        store(updated) {
            platformInput = ""
            usernameInput = ""
            editingUsername = null
        }
    }

    /** Puts saved username [index] into the form, to change it. */
    fun onEditUsername(index: Int) {
        val entry = savedUsernames?.getOrNull(index) ?: return
        editingUsername = index
        platformInput = entry.platform
        usernameInput = entry.username
        usernameInputInvalid = false
        usernamesSaveFailed = false
    }

    fun onCancelUsernameEdit() {
        editingUsername = null
        platformInput = ""
        usernameInput = ""
        usernameInputInvalid = false
        usernamesSaveFailed = false
    }

    /** Removes saved username [index]. */
    fun onRemoveUsername(index: Int) {
        val saved = savedUsernames ?: return
        if (index !in saved.indices) return
        store(saved.filterIndexed { i, _ -> i != index }) {
            if (editingUsername == index) onCancelUsernameEdit()
        }
    }

    private fun store(usernames: List<OwnUsername>, then: () -> Unit) {
        viewModelScope.launch {
            if (myUsernames.save(usernames)) {
                savedUsernames = Usernames.clean(usernames)
                usernamesSaveFailed = false
                then()
            } else {
                usernamesSaveFailed = true
            }
        }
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
        // He may have set or removed the phone's screen lock meanwhile.
        lock = readLock()
    }

    /** Turns the lock on the whole app on or off. Only that choice is stored. */
    fun onLockChange(on: Boolean) {
        appLock.setOn(on)
        lock = readLock()
    }

    /** Opens Reply ideas beside the chat, or full screen. Only that choice is stored. */
    fun onOpensBesideChange(beside: Boolean) {
        assistSetup.setOpensBesideChat(beside)
        assist = readAssist()
    }

    /** Has the bubble take pictures while he scrolls, or only read the words on screen. Only that choice is stored. */
    fun onTakesPicturesChange(pictures: Boolean) {
        assistSetup.setTakesPictures(pictures)
        assist = readAssist()
    }

    fun onGoesStraightToIdeasChange(straight: Boolean) {
        assistSetup.setGoesStraightToIdeas(straight)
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

    private fun readLock() = LockSettings(on = appLock.isOn, possible = appLock.canTurnOn)

    private fun readAssist(): AssistSettings = AssistSettings(
        screenReadingOn = assistSetup.isScreenReadingOn(),
        canAppearOnTop = assistSetup.canAppearOnTop(),
        bubbleOn = assistSetup.isBubbleOn(),
        bubbleShowing = assistSetup.isBubbleShowing(),
        opensBesideChat = assistSetup.opensBesideChat(),
        takesPictures = assistSetup.takesPictures(),
        goesStraightToIdeas = assistSetup.goesStraightToIdeas(),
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
