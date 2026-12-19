package app.parlance.feature.connections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.parlance.core.model.Provenance

/**
 * The open dialog. One about a person shows only while that person's page is open: opening
 * someone else closes it. What's typed in a dialog stays in memory, never in saved state.
 */
@Composable
internal fun PeopleDialogs(viewModel: PeopleViewModel, openPage: PersonPage?) {
    val dialog = viewModel.dialog ?: return
    val personId = dialog.personId
    if (personId != null && personId != openPage?.id) return
    val busy = viewModel.busy
    when (dialog) {
        is PeopleDialog.AddPerson -> {
            val sameName = dialog.name.isNotBlank() &&
                (viewModel.list as? ListState.Ready)?.people.orEmpty()
                    .any { PeopleSearch.fold(it.name) == PeopleSearch.fold(dialog.name) }
            TextDialog(
                title = stringResource(R.string.people_add_person),
                label = stringResource(R.string.people_name_label),
                value = dialog.name,
                confirmLabel = stringResource(R.string.people_add),
                busy = busy,
                notes = listOfNotNull(
                    stringResource(R.string.people_add_person_hint),
                    if (sameName) stringResource(R.string.people_same_name_warning) else null,
                ),
                capitalization = KeyboardCapitalization.Words,
                viewModel = viewModel,
            )
        }
        is PeopleDialog.Rename -> TextDialog(
            title = stringResource(R.string.people_edit_name),
            label = stringResource(R.string.people_name_label),
            value = dialog.name,
            confirmLabel = stringResource(R.string.people_save),
            busy = busy,
            capitalization = KeyboardCapitalization.Words,
            viewModel = viewModel,
        )
        is PeopleDialog.AddDetail -> TextDialog(
            title = stringResource(DetailCategories.title(dialog.category)),
            label = stringResource(DetailCategories.title(dialog.category)),
            value = dialog.text,
            confirmLabel = stringResource(R.string.people_add),
            busy = busy,
            placeholder = stringResource(DetailCategories.hint(dialog.category)),
            singleLine = false,
            viewModel = viewModel,
        )
        is PeopleDialog.EditDetail -> TextDialog(
            title = stringResource(DetailCategories.title(dialog.category)),
            label = stringResource(DetailCategories.title(dialog.category)),
            value = dialog.text,
            confirmLabel = stringResource(R.string.people_save),
            busy = busy,
            notes = if (dialog.provenance == Provenance.USER_ENTERED) {
                emptyList()
            } else {
                listOf(stringResource(R.string.people_edit_detail_note))
            },
            singleLine = false,
            viewModel = viewModel,
        )
        is PeopleDialog.DeleteDetail -> ConfirmDialog(
            title = stringResource(R.string.people_delete_detail_title),
            text = stringResource(R.string.people_delete_detail_text, dialog.text),
            confirmLabel = stringResource(R.string.people_delete),
            busy = busy,
            viewModel = viewModel,
        )
        is PeopleDialog.Unlink -> ConfirmDialog(
            title = stringResource(R.string.people_unlink_title),
            text = stringResource(R.string.people_unlink_text, platformName(dialog.channel), dialog.handle),
            confirmLabel = stringResource(R.string.people_unlink),
            busy = busy,
            viewModel = viewModel,
        )
        is PeopleDialog.DeletePerson -> ConfirmDialog(
            title = stringResource(R.string.people_delete_person_title, dialog.name),
            text = stringResource(
                R.string.people_delete_person_text,
                dialog.name,
                pluralStringResource(R.plurals.people_details_count, dialog.details, dialog.details),
                pluralStringResource(R.plurals.people_handles_count, dialog.handles, dialog.handles),
                pluralStringResource(R.plurals.people_conversations_count, dialog.conversations, dialog.conversations),
            ),
            confirmLabel = stringResource(R.string.people_delete),
            busy = busy,
            viewModel = viewModel,
        )
    }
}

@Composable
private fun TextDialog(
    title: String,
    label: String,
    value: String,
    confirmLabel: String,
    busy: Boolean,
    viewModel: PeopleViewModel,
    placeholder: String? = null,
    notes: List<String> = emptyList(),
    singleLine: Boolean = true,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
) {
    AlertDialog(
        onDismissRequest = viewModel::onDismissDialog,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = viewModel::onDialogTextChange,
                    label = { Text(label) },
                    placeholder = if (placeholder != null) {
                        { Text(placeholder) }
                    } else {
                        null
                    },
                    singleLine = singleLine,
                    maxLines = if (singleLine) 1 else MAX_DIALOG_LINES,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(capitalization = capitalization),
                    modifier = Modifier.fillMaxWidth().testTag(PeopleTags.DIALOG_FIELD),
                )
                notes.forEach { note -> Text(text = note, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = viewModel::onConfirmDialog,
                enabled = !busy && value.isNotBlank(),
                modifier = Modifier.testTag(PeopleTags.DIALOG_CONFIRM),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::onDismissDialog, enabled = !busy, modifier = Modifier.testTag(PeopleTags.DIALOG_CANCEL)) {
                Text(stringResource(R.string.people_cancel))
            }
        },
    )
}

/** A deletion or an unlink: says exactly what goes, and does nothing until confirmed. */
@Composable
private fun ConfirmDialog(title: String, text: String, confirmLabel: String, busy: Boolean, viewModel: PeopleViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::onDismissDialog,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = viewModel::onConfirmDialog,
                enabled = !busy,
                modifier = Modifier.testTag(PeopleTags.DIALOG_CONFIRM),
            ) {
                Text(text = confirmLabel, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::onDismissDialog, enabled = !busy, modifier = Modifier.testTag(PeopleTags.DIALOG_CANCEL)) {
                Text(stringResource(R.string.people_cancel))
            }
        },
    )
}

private const val MAX_DIALOG_LINES = 6
