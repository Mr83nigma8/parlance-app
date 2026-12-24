package app.parlance.feature.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.adaptive.currentPaneLayout
import java.time.LocalDate

internal object BackupTags {
    const val PASSWORD = "backup_password"
    const val REPEAT = "backup_repeat"
    const val SAVE = "backup_save"
    const val PICK = "backup_pick"
    const val RESTORE_PASSWORD = "backup_restore_password"
    const val OPEN = "backup_open"
    const val RESTORE = "backup_restore"
    const val NOTICE = "backup_notice"
}

/** Save the people in X Vault to a file only a password opens, or bring them back. */
@Composable
fun BackupScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val model: BackupViewModel = hiltViewModel()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FILE_TYPE)) { it?.let(model::onSave) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::onPicked) }
    BackupContent(
        model = model,
        onBack = onBack,
        onSave = { save.launch("Parlance-backup-${LocalDate.now()}.parlance") },
        // Any type: apps such as Google Drive may not know this one.
        onPick = { pick.launch(arrayOf("*/*")) },
        modifier = modifier,
    )
}

@Composable
internal fun BackupContent(
    model: BackupViewModel,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onPick: () -> Unit,
    modifier: Modifier = Modifier,
    layout: PaneLayout = currentPaneLayout(),
) {
    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.backup_ic_back), contentDescription = stringResource(R.string.backup_back))
            }
            Text(
                stringResource(R.string.backup_title),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Progress(model)
            Text(stringResource(R.string.backup_intro), style = MaterialTheme.typography.bodyMedium)
            if (layout == PaneLayout.TWO_PANE) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    SavePart(model, onSave, Modifier.weight(1f))
                    RestorePart(model, onPick, Modifier.weight(1f))
                }
            } else {
                SavePart(model, onSave, Modifier.fillMaxWidth())
                RestorePart(model, onPick, Modifier.fillMaxWidth())
            }
        }
    }
}

/** What's happening, or what came of it, at the top where it's seen in both layouts. */
@Composable
private fun Progress(model: BackupViewModel) {
    val notice = model.notice
    val text = when (model.work) {
        BackupWork.SAVING -> stringResource(R.string.backup_saving)
        BackupWork.OPENING -> stringResource(R.string.backup_opening)
        BackupWork.RESTORING -> stringResource(R.string.backup_restoring, model.restored.first, model.restored.second)
        null -> notice?.text() ?: return
    }
    val good = model.work != null || notice is BackupNotice.Saved || (notice is BackupNotice.Restored && notice.result.failed == 0 && notice.errors == 0)
    Text(
        text,
        modifier = Modifier.fillMaxWidth().testTag(BackupTags.NOTICE).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyLarge,
        color = if (good) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun SavePart(model: BackupViewModel, onSave: () -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading(stringResource(R.string.backup_save_heading))
        Text(stringResource(R.string.backup_password_note), style = MaterialTheme.typography.bodyMedium)
        PasswordField(
            model.password,
            model::onPassword,
            stringResource(R.string.backup_password, BackupFile.MIN_PASSWORD_LENGTH),
            BackupTags.PASSWORD,
        )
        PasswordField(
            model.repeated,
            model::onRepeated,
            stringResource(R.string.backup_repeat),
            BackupTags.REPEAT,
            error = if (model.repeated.isNotEmpty() && !model.passwordsMatch) stringResource(R.string.backup_mismatch) else null,
        )
        Button(onClick = onSave, enabled = model.canSave, modifier = Modifier.testTag(BackupTags.SAVE)) {
            Text(stringResource(R.string.backup_save))
        }
    }
}

@Composable
private fun RestorePart(model: BackupViewModel, onPick: () -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading(stringResource(R.string.backup_restore_heading))
        Text(stringResource(R.string.backup_restore_note), style = MaterialTheme.typography.bodyMedium)
        val plan = model.plan
        if (!model.filePicked) {
            OutlinedButton(onClick = onPick, enabled = model.work == null, modifier = Modifier.testTag(BackupTags.PICK)) {
                Text(stringResource(R.string.backup_pick))
            }
            return@Column
        }
        if (plan == null) {
            PasswordField(
                model.restorePassword,
                model::onRestorePassword,
                stringResource(R.string.backup_restore_password),
                BackupTags.RESTORE_PASSWORD,
            )
            Button(onClick = model::onOpen, enabled = model.canOpen, modifier = Modifier.testTag(BackupTags.OPEN)) {
                Text(stringResource(R.string.backup_open))
            }
        } else {
            Text(
                pluralStringResource(R.plurals.backup_found, plan.inBackup, plan.inBackup) + " " +
                    stringResource(R.string.backup_already_here, plan.alreadyHere),
                style = MaterialTheme.typography.bodyLarge,
            )
            val enabled = model.work == null
            if (plan.toAdd > 0) {
                ChoiceRow(
                    stringResource(R.string.backup_people), "people", model.includePeople, enabled, model::choosePeople,
                )
            }
            if (model.choices.isNotEmpty()) Text(stringResource(R.string.backup_part_note))
            for (item in model.choices) {
                val title = stringResource(partTitle(item.id))
                val label = when {
                    !item.available -> stringResource(R.string.backup_locked, title)
                    item.existing -> stringResource(R.string.backup_replace, title)
                    else -> title
                }
                ChoiceRow(label, item.id, item.selected, enabled && item.available) { model.choosePart(item.id, it) }
            }
            Button(onClick = model::onRestore, enabled = model.canRestore, modifier = Modifier.testTag(BackupTags.RESTORE)) {
                Text(stringResource(R.string.backup_restore_selected))
            }
        }
        TextButton(onClick = model::onPutAway, enabled = model.work == null) { Text(stringResource(R.string.backup_put_away)) }
    }
}

@Composable
private fun ChoiceRow(label: String, id: String, checked: Boolean, enabled: Boolean, onChoose: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().testTag("backup_part_" + id)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChoose)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, enabled = enabled, onCheckedChange = null)
        Text(label, Modifier.padding(start = 8.dp))
    }
}

private fun partTitle(id: String) = when (id) {
    "dashboard" -> R.string.backup_part_dashboard
    "voice" -> R.string.backup_part_voice
    "insights" -> R.string.backup_part_insights
    "dates" -> R.string.backup_part_dates
    "topics" -> R.string.backup_part_topics
    "makeover" -> R.string.backup_part_makeover
    "faceoff" -> R.string.backup_part_faceoff
    "keyboardrules" -> R.string.backup_part_keyboardrules
    "keepintouch" -> R.string.backup_part_keepintouch
    else -> R.string.backup_unknown
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, tag: String, error: String? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().testTag(tag),
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
    )
}

@Composable
private fun Heading(text: String) {
    Text(text, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun BackupNotice.text(): String = when (this) {
    is BackupNotice.Saved -> pluralStringResource(R.plurals.backup_saved, people, people)
    BackupNotice.NobodyYet -> stringResource(R.string.backup_nobody)
    BackupNotice.SaveFailed -> stringResource(R.string.backup_save_failed)
    BackupNotice.PeopleUnreadable -> stringResource(R.string.backup_people_unreadable)
    BackupNotice.TooBig -> stringResource(R.string.backup_too_big)
    BackupNotice.NotABackup -> stringResource(R.string.backup_not_a_backup)
    BackupNotice.FileUnreadable -> stringResource(R.string.backup_file_unreadable)
    BackupNotice.WrongPassword -> stringResource(R.string.backup_wrong_password)
    is BackupNotice.Restored -> listOfNotNull(
        pluralStringResource(R.plurals.backup_restored, result.added, result.added),
        if (written + skipped + errors > 0) stringResource(R.string.backup_counts, written, skipped, errors) else null,
        if (result.usernamesSkipped > 0) {
            pluralStringResource(R.plurals.backup_usernames_skipped, result.usernamesSkipped, result.usernamesSkipped)
        } else {
            null
        },
        if (result.failed > 0) pluralStringResource(R.plurals.backup_failed, result.failed, result.failed) else null,
    ).joinToString(" ")
}

private const val FILE_TYPE = "application/octet-stream"
