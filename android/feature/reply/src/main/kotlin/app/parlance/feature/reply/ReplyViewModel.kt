package app.parlance.feature.reply

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.ReplyRequestBuilder
import app.parlance.core.gateway.ReplyTone
import app.parlance.feature.keyboard.KeyboardReadiness
import app.parlance.feature.keyboard.KeyboardSetup
import app.parlance.feature.keyboard.readiness
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the reply screen shows. [toString] leaves the conversation and suggestions out. */
data class ReplyUiState(
    val conversationText: String,
    val namesText: String,
    val messages: List<PastedMessage>,
    val leftOutMessages: Int,
    val goal: ReplyGoal,
    val tone: ReplyTone,
    val canAsk: Boolean,
    val isLoading: Boolean,
    val outcome: ReplyOutcome?,
    val copiedIndex: Int?,
    val savedForKeyboardIndex: Int?,
    val keyboardReadiness: KeyboardReadiness,
    /** How the conversation was read from another app's screen (its senders are guesses), or null if it wasn't. */
    val capturedBy: CaptureMethod? = null,
) {
    val canClear: Boolean get() = conversationText.isNotEmpty() || namesText.isNotEmpty() || outcome != null || isLoading

    override fun toString(): String =
        "ReplyUiState(${messages.size} messages, goal=$goal, tone=$tone, loading=$isLoading, outcome=$outcome)"
}

/**
 * The reply screen's state. Everything here lives in memory only: it's never put in saved state,
 * written to disk or logged. Leaving the screen clears this ViewModel (it's scoped to the screen's
 * back-stack entry), and [onCleared] drops the conversation with it.
 *
 * The conversation starts as text shared into Parlance, or as the chat read from the screen when the
 * owner tapped the bubble. Both arrive through in-memory hand-offs, which are emptied here, so a
 * waiting conversation is used once at most.
 */
@HiltViewModel
class ReplyViewModel @Inject constructor(
    private val repository: ReplyRepository,
    private val keyboardHandoff: ReplyHandoff,
    sharedConversations: SharedConversationInbox,
    capturedConversations: ConversationHandoff,
    private val keyboardSetup: KeyboardSetup,
) : ViewModel() {

    private var conversationText by mutableStateOf("")
    private var capturedBy by mutableStateOf<CaptureMethod?>(null)

    init {
        // Both hand-offs are emptied, so neither conversation lingers. Shared text wins: it's what
        // opened the screen, while a reading could only be one the screen never picked up.
        val shared = sharedConversations.take()
        val captured = capturedConversations.take()
        if (shared != null) {
            conversationText = shared
        } else if (captured != null) {
            conversationText = ConversationParser.fromCapture(captured.messages).latestPart(SharedConversationInbox.MAX_CHARS)
            capturedBy = captured.method
        }
    }

    private var namesText by mutableStateOf("")
    private var goal by mutableStateOf(DEFAULT_GOAL)
    private var tone by mutableStateOf(DEFAULT_TONE)
    private var isLoading by mutableStateOf(false)
    private var outcome by mutableStateOf<ReplyOutcome?>(null)
    private var copiedIndex by mutableStateOf<Int?>(null)
    private var savedForKeyboardIndex by mutableStateOf<Int?>(null)
    private var keyboardReadiness by mutableStateOf(keyboardSetup.readiness())
    private var requestJob: Job? = null

    private val messages by derivedStateOf { ConversationParser.parse(conversationText) }

    private val request by derivedStateOf {
        ReplyRequestBuilder.build(
            messages = messages.map { ConversationMessage(it.speaker, it.text) },
            goal = goal,
            tone = tone,
            names = namesText.split(','),
        )
    }

    /** Everything the screen shows, recomputed when any part of it changes. */
    val state: ReplyUiState by derivedStateOf {
        ReplyUiState(
            conversationText = conversationText,
            namesText = namesText,
            messages = messages,
            leftOutMessages = request?.leftOutMessages ?: 0,
            goal = goal,
            tone = tone,
            canAsk = request != null && !isLoading,
            isLoading = isLoading,
            outcome = outcome,
            copiedIndex = copiedIndex,
            savedForKeyboardIndex = savedForKeyboardIndex,
            keyboardReadiness = keyboardReadiness,
            capturedBy = capturedBy,
        )
    }

    fun onConversationChange(text: String) {
        conversationText = text
        // Emptied by hand: whatever is typed next wasn't read from the screen.
        if (text.isBlank()) capturedBy = null
    }

    /** Names to hide from Gemini, separated by commas. Kept in memory only, like the conversation. */
    fun onNamesChange(text: String) {
        namesText = text
    }

    /** Adds pasted text below what's already there. */
    fun onPaste(text: String) {
        conversationText = if (conversationText.isBlank()) text else conversationText.trimEnd() + "\n" + text
    }

    fun onSwitchSpeaker(index: Int) {
        conversationText = ConversationParser.withSpeakerSwitched(conversationText, index)
    }

    fun onGoalChange(goal: ReplyGoal) {
        this.goal = goal
    }

    fun onToneChange(tone: ReplyTone) {
        this.tone = tone
    }

    fun onGetReplies() {
        val prepared = request ?: return
        if (isLoading) return
        isLoading = true
        outcome = null
        copiedIndex = null
        savedForKeyboardIndex = null
        requestJob = viewModelScope.launch {
            val result = repository.suggestReplies(prepared)
            outcome = result
            isLoading = false
        }
    }

    fun onCopied(index: Int) {
        copiedIndex = index
    }

    /**
     * Keeps the chosen suggestion for Parlance Keyboard, in memory for 10 minutes (see
     * [ReplyHandoff]), and checks whether the keyboard is ready, so the screen says what to do next.
     */
    fun onUseWithKeyboard(index: Int) {
        val suggestion = (outcome as? ReplyOutcome.Suggestions)?.suggestions?.getOrNull(index) ?: return
        keyboardHandoff.offer(suggestion.text)
        savedForKeyboardIndex = index
        keyboardReadiness = keyboardSetup.readiness()
    }

    /**
     * The screen is showing again, perhaps after the owner turned on Parlance Keyboard or chose a
     * main keyboard in Settings: check again.
     */
    fun onScreenResumed() {
        keyboardReadiness = keyboardSetup.readiness()
    }

    /** Forgets the conversation, the names, the suggestions and any reply waiting for the keyboard. */
    fun onClear() {
        requestJob?.cancel()
        requestJob = null
        conversationText = ""
        namesText = ""
        capturedBy = null
        isLoading = false
        outcome = null
        copiedIndex = null
        savedForKeyboardIndex = null
        keyboardHandoff.clear()
    }

    override fun onCleared() {
        // The person left the screen: drop the conversation and its suggestions. A reply they
        // handed to the keyboard stays until it's used or expires, because that's why they chose it.
        conversationText = ""
        namesText = ""
        outcome = null
    }

    companion object {
        /** Starting choices for this test build; the person can change both. */
        val DEFAULT_GOAL = ReplyGoal.KEEP_IT_GOING
        val DEFAULT_TONE = ReplyTone.WARM
    }
}
