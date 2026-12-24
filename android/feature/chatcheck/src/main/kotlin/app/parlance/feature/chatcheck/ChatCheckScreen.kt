package app.parlance.feature.chatcheck

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.Sender
import kotlinx.coroutines.launch

/** The navigation entry owns the chat. Nothing is passed back to the app on exit. */
@Composable
fun ChatCheckScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    ChatCheckContent(onBack, hiltViewModel(), modifier)
}

@Composable
internal fun ChatCheckContent(
    onBack: () -> Unit,
    model: ChatCheckViewModel,
    modifier: Modifier = Modifier,
    layout: PaneLayout = currentPaneLayout(),
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val state = model.state
    val clear = {
        focus.clearFocus()
        model.onClear()
    }
    val leave = {
        clear()
        onBack()
    }
    BackHandler(onBack = leave)
    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = leave) {
                Icon(painterResource(R.drawable.chat_check_ic_back), contentDescription = stringResource(R.string.chat_check_back))
            }
            Text(
                stringResource(R.string.chat_check_title),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            OutlinedButton(onClick = {
                focus.clearFocus()
                model.paste { clipboardText(context) }
            }) { Text(stringResource(R.string.chat_check_paste)) }
            TextButton(onClick = clear, enabled = state.input.isNotEmpty() || state.pasteFailed) {
                Text(stringResource(R.string.chat_check_clear))
            }
        }
        key(model.editorKey) {
            ChatPanes(state, layout, model::edit, model::assign, Modifier.weight(1f))
        }
    }
}

/** Read only after a tap. Never coerce a URI or open a clipboard provider. */
private fun clipboardText(context: Context): String? {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).text?.toString()
}

@Composable
private fun ChatPanes(
    state: ChatCheckState,
    layout: PaneLayout,
    onEdit: (String) -> Unit,
    onAssign: (Int, Sender) -> Unit,
    modifier: Modifier = Modifier,
) {
    val wide = layout == PaneLayout.TWO_PANE
    val chat = rememberLazyListState()
    val results = rememberLazyListState()
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val inset = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    val gap = Arrangement.spacedBy(12.dp)

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            // Keep the editor in the same list across a fold. Only the results change panes.
            LazyColumn(
                state = chat,
                modifier = Modifier.weight(1f).testTag(if (wide) "check_input_pane" else "check_single"),
                contentPadding = inset,
                verticalArrangement = gap,
            ) {
                item { ChatInput(state, onEdit) }
                itemsIndexed(state.lines) { index, line ->
                    MessageCard(index, line.message) { sender ->
                        focus.clearFocus()
                        onAssign(index, sender)
                    }
                }
                if (!wide && state.lines.isNotEmpty()) resultsFor(state)
            }
            if (wide) {
                LazyColumn(
                    state = results,
                    modifier = Modifier.weight(1f).testTag("check_results_pane"),
                    contentPadding = inset,
                    verticalArrangement = gap,
                ) { resultsFor(state) }
            }
        }
        // On the cover, both ends of a long chat are one tap away.
        if (!wide && state.lines.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(onClick = {
                    focus.clearFocus()
                    scope.launch { chat.scrollToItem(0) }
                }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.chat_check_messages)) }
                Button(
                    onClick = {
                        focus.clearFocus()
                        scope.launch { chat.scrollToItem(1 + state.lines.size) }
                    },
                    modifier = Modifier.weight(1f).testTag("check_jump"),
                ) {
                    val count = state.result?.findings?.size ?: 0
                    Text(
                        if (count > 0) stringResource(R.string.chat_check_count, count)
                        else stringResource(R.string.chat_check_results),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatInput(state: ChatCheckState, onEdit: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint(stringResource(R.string.chat_check_hint))
        OutlinedTextField(
            value = state.input,
            onValueChange = onEdit,
            modifier = Modifier.fillMaxWidth().testTag("check_editor"),
            label = { Text(stringResource(R.string.chat_check_input)) },
            minLines = 3,
            maxLines = 5,
        )
        if (state.pasteFailed) Text(stringResource(R.string.chat_check_paste_failed), color = MaterialTheme.colorScheme.error)
        if (state.lines.isEmpty()) {
            Hint(stringResource(R.string.chat_check_times))
            Hint(stringResource(R.string.chat_check_privacy))
        } else {
            Heading(stringResource(R.string.chat_check_who))
            Hint(stringResource(R.string.chat_check_choose))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageCard(index: Int, message: ChatMessage, assign: (Sender) -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().testTag("check_line_$index")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Hint(messageLabel(index, message.sender))
            Text(message.text, style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Sender.entries.forEach { sender ->
                    FilterChip(
                        selected = sender == message.sender,
                        onClick = { assign(sender) },
                        label = { Text(senderLabel(sender)) },
                        modifier = Modifier.testTag("check_sender_${index}_${sender.name}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun senderLabel(sender: Sender) = stringResource(
    when (sender) {
        Sender.ME -> R.string.chat_check_me
        Sender.THEM -> R.string.chat_check_them
        Sender.UNKNOWN -> R.string.chat_check_unknown
    },
)

@Composable
internal fun messageLabel(index: Int, sender: Sender) =
    stringResource(R.string.chat_check_message, index + 1, senderLabel(sender))

@Composable
internal fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
