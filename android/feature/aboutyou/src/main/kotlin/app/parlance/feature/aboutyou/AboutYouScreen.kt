package app.parlance.feature.aboutyou

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.designsystem.header.ScreenHeader

internal object AboutYouTags {
    const val BACK = "about_you_back"
    const val ASK = "about_you_ask"
    const val PASTE = "about_you_paste"
    const val COPY_QUESTION = "about_you_copy_question"
    const val NOTICE = "about_you_notice"
    const val UNDO = "about_you_undo"
    const val TYPED = "about_you_typed"
    const val ADD = "about_you_add"
    const val EDITED = "about_you_edited"
    const val SAVE = "about_you_save"
    const val USE = "about_you_use"
    const val DELETE = "about_you_delete"
    const val CONFIRM_DELETE = "about_you_confirm_delete"
    const val UNREADABLE = "about_you_unreadable"

    fun note(index: Int): String = "about_you_note_$index"

    fun remove(index: Int): String = "about_you_remove_$index"
}

/**
 * About you (owner request, 2026-12-30): what Parlance knows about him, one note to a line, and how to bring
 * it over from ChatGPT. One column on the cover screen, and his notes beside the rest on the inner one.
 */
@Composable
fun AboutYouScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AboutYouContent(
        viewModel = hiltViewModel(),
        onBack = onBack,
        onAsk = { askChatGpt(context, QUESTION) },
        onCopyQuestion = { copyQuestion(context, QUESTION) },
        clipboard = { clipboardText(context) },
        modifier = modifier,
    )
}

@Composable
internal fun AboutYouContent(
    viewModel: AboutYouViewModel,
    onBack: () -> Unit,
    onAsk: () -> Boolean,
    onCopyQuestion: () -> Unit,
    clipboard: () -> String?,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            ScreenHeader(
                title = stringResource(R.string.about_you_title),
                onBack = onBack,
                backDescription = stringResource(R.string.about_you_back),
                backTag = AboutYouTags.BACK,
            )
            val stored = viewModel.notes
            when {
                viewModel.unreadable -> Unreadable(viewModel)
                stored == null -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                else -> AdaptivePanes(
                    first = {
                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(stringResource(R.string.about_you_intro), style = MaterialTheme.typography.bodyLarge)
                            BringOver(hasAnswer = stored.notes.any { it.pasted }, onAsk, onCopyQuestion, onPaste = { viewModel.onPasted(clipboard()) })
                            Notice(viewModel)
                            AddYourself(viewModel)
                        }
                    },
                    second = {
                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Notes(stored, viewModel)
                            Choices(stored, viewModel)
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onePaneModifier = Modifier.widthIn(max = MaxContentWidth),
                    contentPadding = PaddingValues(16.dp),
                    spacing = 16.dp,
                )
            }
        }
    }
    if (viewModel.confirmDelete) DeleteDialog(viewModel)
}

/** Three steps the first time, and only the buttons once there's an answer. The next thing to do is the gold one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BringOver(hasAnswer: Boolean, onAsk: () -> Boolean, onCopyQuestion: () -> Unit, onPaste: () -> Unit) {
    // Says nothing about him, so it may outlive Android closing Parlance while he's in ChatGPT.
    var asked by rememberSaveable { mutableStateOf(false) }
    var nowhere by rememberSaveable { mutableStateOf(false) }
    var copied by rememberSaveable { mutableStateOf(false) }
    val ask = {
        nowhere = !onAsk()
        asked = true
    }
    val paste = {
        asked = false
        onPaste()
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.about_you_bring_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            if (!hasAnswer) {
                for (step in listOf(R.string.about_you_bring_ask, R.string.about_you_bring_copy, R.string.about_you_bring_paste)) {
                    Text(stringResource(step), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (nowhere) {
                Text(stringResource(R.string.about_you_nowhere), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(R.string.about_you_ask_chatgpt, AboutYouTags.ASK, next = !asked && !hasAnswer, onClick = ask)
                Choice(R.string.about_you_paste, AboutYouTags.PASTE, next = asked, onClick = paste)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.about_you_other_assistants),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        onCopyQuestion()
                        copied = true
                        asked = true
                    },
                    modifier = Modifier.testTag(AboutYouTags.COPY_QUESTION),
                ) {
                    Text(stringResource(if (copied) R.string.about_you_question_copied else R.string.about_you_copy_question))
                }
            }
        }
    }
}

@Composable
private fun Choice(label: Int, tag: String, next: Boolean, onClick: () -> Unit) {
    if (next) {
        Button(onClick = onClick, modifier = Modifier.testTag(tag)) { Text(stringResource(label)) }
    } else {
        OutlinedButton(onClick = onClick, modifier = Modifier.testTag(tag)) { Text(stringResource(label)) }
    }
}

@Composable
private fun Notice(viewModel: AboutYouViewModel) {
    val notice = viewModel.notice ?: return
    val text = when (notice) {
        is AboutNotice.Added ->
            pluralStringResource(if (notice.replaced) R.plurals.about_you_replaced else R.plurals.about_you_added, notice.count, notice.count)
        AboutNotice.Removed -> stringResource(R.string.about_you_removed)
        AboutNotice.AllDeleted -> stringResource(R.string.about_you_all_deleted)
        AboutNotice.ThatsTheQuestion -> stringResource(R.string.about_you_thats_the_question)
        AboutNotice.NothingToPaste -> stringResource(R.string.about_you_nothing_to_paste)
        AboutNotice.NotSaved -> stringResource(R.string.about_you_not_saved)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).testTag(AboutYouTags.NOTICE).semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (viewModel.canUndo) {
            TextButton(onClick = viewModel::onUndo, modifier = Modifier.testTag(AboutYouTags.UNDO)) { Text(stringResource(R.string.about_you_undo)) }
        }
    }
}

@Composable
private fun AddYourself(viewModel: AboutYouViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = viewModel.typed,
            onValueChange = viewModel::onTyped,
            label = { Text(stringResource(R.string.about_you_add_label)) },
            placeholder = { Text(stringResource(R.string.about_you_add_example)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.weight(1f).testTag(AboutYouTags.TYPED),
        )
        OutlinedButton(
            onClick = viewModel::onAddTyped,
            enabled = viewModel.typed.isNotBlank(),
            modifier = Modifier.testTag(AboutYouTags.ADD),
        ) {
            Text(stringResource(R.string.about_you_add))
        }
    }
}

@Composable
private fun Notes(stored: StoredNotes, viewModel: AboutYouViewModel) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.about_you_notes_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(if (stored.notes.isEmpty()) R.string.about_you_empty else R.string.about_you_notes_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val numbered = stored.notes.withIndex().groupBy { it.value.topic }
        for ((topic, notes) in numbered) {
            if (numbered.size > 1 || topic != null) {
                Text(
                    text = topic ?: stringResource(R.string.about_you_own_topic),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp).semantics { heading() },
                )
            }
            for ((index, note) in notes) {
                if (viewModel.editing == note) EditNote(viewModel) else NoteRow(index, note, viewModel)
            }
        }
    }
}

@Composable
private fun NoteRow(index: Int, note: StoredNote, viewModel: AboutYouViewModel) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = note.text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .weight(1f)
                .clickable { viewModel.onEdit(note) }
                .padding(vertical = 10.dp)
                .testTag(AboutYouTags.note(index)),
        )
        IconButton(onClick = { viewModel.onRemove(note) }, modifier = Modifier.testTag(AboutYouTags.remove(index))) {
            Icon(painterResource(R.drawable.about_you_ic_remove), contentDescription = stringResource(R.string.about_you_remove_this, note.text))
        }
    }
}

@Composable
private fun EditNote(viewModel: AboutYouViewModel) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        OutlinedTextField(
            value = viewModel.edited,
            onValueChange = viewModel::onEdited,
            modifier = Modifier.fillMaxWidth().testTag(AboutYouTags.EDITED),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = viewModel::onSaveEdit, modifier = Modifier.testTag(AboutYouTags.SAVE)) { Text(stringResource(R.string.about_you_save)) }
            TextButton(onClick = viewModel::onCancelEdit) { Text(stringResource(R.string.about_you_cancel)) }
        }
    }
}

@Composable
private fun Choices(stored: StoredNotes, viewModel: AboutYouViewModel) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (stored.notes.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(value = stored.inUse, role = Role.Switch, onValueChange = viewModel::onUse)
                    .heightIn(min = 48.dp)
                    .testTag(AboutYouTags.USE),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.about_you_use), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = stringResource(R.string.about_you_use_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = stored.inUse, onCheckedChange = null)
            }
        }
        Text(
            text = stringResource(R.string.about_you_private),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (stored.notes.isNotEmpty()) {
            TextButton(onClick = viewModel::onAskDelete, modifier = Modifier.testTag(AboutYouTags.DELETE)) {
                Text(stringResource(R.string.about_you_delete))
            }
        }
    }
}

@Composable
private fun Unreadable(viewModel: AboutYouViewModel) {
    Column(modifier = Modifier.padding(16.dp).widthIn(max = MaxContentWidth), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.about_you_unreadable), modifier = Modifier.testTag(AboutYouTags.UNREADABLE))
        OutlinedButton(onClick = viewModel::onAskDelete, modifier = Modifier.testTag(AboutYouTags.DELETE)) {
            Text(stringResource(R.string.about_you_delete))
        }
    }
}

@Composable
private fun DeleteDialog(viewModel: AboutYouViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::onKeep,
        title = { Text(stringResource(R.string.about_you_delete_title)) },
        text = { Text(stringResource(R.string.about_you_delete_text)) },
        confirmButton = {
            Button(onClick = viewModel::onDeleteAll, modifier = Modifier.testTag(AboutYouTags.CONFIRM_DELETE)) {
                Text(stringResource(R.string.about_you_delete_confirm))
            }
        },
        dismissButton = { TextButton(onClick = viewModel::onKeep) { Text(stringResource(R.string.about_you_cancel)) } },
    )
}
