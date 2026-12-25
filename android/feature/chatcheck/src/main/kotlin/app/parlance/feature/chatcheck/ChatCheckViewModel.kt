package app.parlance.feature.chatcheck

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.momentum.Sender
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ChatCheckState(
    val input: String = "",
    val lines: List<ChatLine> = emptyList(),
    val result: ChatCheck? = null,
    val pasteFailed: Boolean = false,
    val checkFailed: Boolean = false,
) {
    override fun toString() = "ChatCheckState()"
}

/** Private to this navigation entry. A fold retains it, popping the entry drops it. */
@HiltViewModel
internal class ChatCheckViewModel @Inject constructor() : ViewModel() {
    var state by mutableStateOf(ChatCheckState())
        private set

    // Recreate the editor on Clear and on a new paste, dropping its selection and undo history.
    var editorKey by mutableStateOf(0)
        private set
    private var job: Job? = null

    fun paste(read: () -> String?) {
        val text = attempt(read)
        if (text.isNullOrBlank()) {
            state = state.copy(pasteFailed = true)
            return
        }
        editorKey++
        update(text, emptyList())
    }

    fun edit(text: String) = update(text, state.lines)

    private fun update(text: String, previous: List<ChatLine>) {
        val lines = parseChat(text, previous)
        analyze(text, lines)
    }

    fun assign(index: Int, sender: Sender) {
        val line = state.lines.getOrNull(index) ?: return
        if (line.message.sender == sender) return
        val lines = state.lines.toMutableList()
        lines[index] = line.copy(message = line.message.copy(sender = sender))
        analyze(state.input, lines)
    }

    private fun analyze(input: String, lines: List<ChatLine>) {
        job?.cancel()
        state = ChatCheckState(input, lines)
        if (lines.isEmpty()) return
        job = viewModelScope.launch {
            // Returning to Main is cancellable. A result from a previous edit, paste or Clear
            // can never attach itself to a new chat, even if the engine was still computing.
            val result = withContext(Dispatchers.Default) { attempt { checkChat(lines) } }
            state = state.copy(result = result, checkFailed = result == null)
        }
    }

    fun onClear() {
        job?.cancel()
        job = null
        state = ChatCheckState()
        editorKey++
    }

    override fun onCleared() {
        onClear()
    }
}

/** Never surface a platform error or its message, which may include personal text. */
internal inline fun <T> attempt(block: () -> T?): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
} catch (_: LinkageError) {
    null
}
