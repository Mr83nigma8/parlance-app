package app.parlance.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.gateway.ChatGptConnect
import app.parlance.core.gateway.ChatGptModel
import app.parlance.core.gateway.ChatGptProblem
import app.parlance.core.gateway.ChatGptState
import app.parlance.core.gateway.Writer
import app.parlance.core.gateway.WriterChoice
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URI
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Who writes his replies (owner request, 2026-12-30): Gemini, or ChatGPT with the plan he already pays for. */
@HiltViewModel
class WriterViewModel @Inject constructor(
    private val chatGpt: ChatGptConnect,
    private val choice: WriterChoice,
) : ViewModel() {

    val connection: StateFlow<ChatGptState> = chatGpt.state

    var writer by mutableStateOf(choice.writer)
        private set

    /** Why the last sign-in didn't work. */
    var problem by mutableStateOf<ChatGptProblem?>(null)
        private set

    var confirmingDisconnect by mutableStateOf(false)
        private set

    /** Settings is showing, perhaps after he changed who writes in Reply ideas. */
    fun onShown() {
        writer = choice.writer
        viewModelScope.launch { chatGpt.refresh() }
    }

    /** Once he's signed in, ChatGPT writes: that's what he did it for. */
    fun onSignIn(open: suspend (URI) -> Boolean, comeBack: suspend () -> Unit) {
        problem = null
        chatGpt.signIn(open, comeBack) { failed ->
            problem = failed
            if (failed == null) onChoose(Writer.CHATGPT)
        }
    }

    fun onCancelSignIn() = chatGpt.cancel()

    fun onChoose(writer: Writer) {
        choice.choose(writer)
        this.writer = writer
    }

    fun onChooseModel(model: ChatGptModel) {
        viewModelScope.launch { chatGpt.choose(model) }
    }

    fun onDisconnect() {
        confirmingDisconnect = true
    }

    fun onDismissDisconnect() {
        confirmingDisconnect = false
    }

    fun onConfirmDisconnect() {
        confirmingDisconnect = false
        problem = null
        onChoose(Writer.GEMINI)
        viewModelScope.launch { chatGpt.disconnect() }
    }
}
