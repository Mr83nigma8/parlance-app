package app.parlance.feature.connections

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/**
 * The open question, always about the open person: it shows only while their page is open, and
 * opening someone else closes it. Questions hold no text fields: typing happens in the window
 * (Edit name, Add a detail), where the keyboard has room on the cover screen.
 */
@Composable
internal fun PeopleDialogs(viewModel: PeopleViewModel, openPage: PersonPage?) {
    val dialog = viewModel.dialog ?: return
    val personId = dialog.personId
    if (personId != null && personId != openPage?.id) return
    val busy = viewModel.busy
    when (dialog) {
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

