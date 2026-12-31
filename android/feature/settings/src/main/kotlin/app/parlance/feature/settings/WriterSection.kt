@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.parlance.feature.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.parlance.core.gateway.ChatGptProblem
import app.parlance.core.gateway.ChatGptState
import app.parlance.core.gateway.Writer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Test tags for who writes the replies. */
object WriterTags {
    const val SECTION = "settings_writer"
    const val SIGN_IN = "settings_writer_sign_in"
    const val CANCEL = "settings_writer_cancel"
    const val PROBLEM = "settings_writer_problem"
    const val STATUS = "settings_writer_status"
    const val USAGE = "settings_writer_usage"
    const val DISCONNECT = "settings_writer_disconnect"
    const val CONFIRM_DISCONNECT = "settings_writer_confirm_disconnect"

    fun writer(writer: Writer): String = "settings_writer_${writer.name}"

    fun model(slug: String): String = "settings_writer_model_$slug"
}

/** Who writes his replies: Gemini, or his own ChatGPT once he has signed in. */
@Composable
internal fun WriterSection(viewModel: WriterViewModel = hiltViewModel()) {
    val activity = LocalActivity.current
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.onShown()
        onPauseOrDispose {}
    }
    Column(
        modifier = Modifier.fillMaxWidth().testTag(WriterTags.SECTION),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.settings_writer_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_writer_note), style = MaterialTheme.typography.bodyMedium)
        val signIn: () -> Unit = {
            if (activity != null) {
                viewModel.onSignIn(
                    open = { page -> withContext(Dispatchers.Main) { openSignInPage(activity, page) } },
                    comeBack = { withContext(Dispatchers.Main) { comeBack(activity) } },
                )
            }
        }
        when (val now = connection) {
            ChatGptState.Loading -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
            ChatGptState.SignedOut -> {
                Problem(viewModel.problem)
                Text(stringResource(R.string.settings_writer_sign_in_note), style = MaterialTheme.typography.bodyMedium)
                SignInButton(R.string.settings_writer_sign_in, signIn)
            }
            ChatGptState.SigningIn -> SigningIn(onCancel = viewModel::onCancelSignIn)
            is ChatGptState.Ready -> {
                // A sign-in that failed changed nothing: the one before still works.
                Problem(viewModel.problem)
                Connected(now, viewModel, activity)
            }
            is ChatGptState.SignInAgain -> {
                if (viewModel.problem == null) Status(R.string.settings_writer_again, isProblem = true) else Problem(viewModel.problem)
                SignInButton(R.string.settings_writer_sign_in_again, signIn)
                DisconnectButton(viewModel::onDisconnect)
            }
            is ChatGptState.NoPlanUse -> {
                Status(R.string.settings_writer_no_plan, isProblem = true)
                SignInButton(R.string.settings_writer_sign_in_again, signIn)
                DisconnectButton(viewModel::onDisconnect)
            }
        }
    }
    if (viewModel.confirmingDisconnect) {
        AlertDialog(
            onDismissRequest = viewModel::onDismissDisconnect,
            title = { Text(stringResource(R.string.settings_writer_disconnect_title)) },
            text = { Text(stringResource(R.string.settings_writer_disconnect_text)) },
            confirmButton = {
                TextButton(onClick = viewModel::onConfirmDisconnect, modifier = Modifier.testTag(WriterTags.CONFIRM_DISCONNECT)) {
                    Text(stringResource(R.string.settings_writer_disconnect_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::onDismissDisconnect) { Text(stringResource(R.string.settings_remove_cancel)) }
            },
        )
    }
}

@Composable
private fun SigningIn(onCancel: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp))
        Text(stringResource(R.string.settings_writer_signing_in), style = MaterialTheme.typography.bodyLarge)
    }
    OutlinedButton(onClick = onCancel, modifier = Modifier.testTag(WriterTags.CANCEL)) {
        Text(stringResource(R.string.settings_writer_cancel))
    }
}

/** Signed in: who writes, with which of his models, and the way out. */
@Composable
private fun Connected(ready: ChatGptState.Ready, viewModel: WriterViewModel, activity: Activity?) {
    Column(modifier = Modifier.selectableGroup()) {
        for (writer in listOf(Writer.CHATGPT, Writer.GEMINI)) {
            val selected = writer == viewModel.writer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { viewModel.onChoose(writer) })
                    .heightIn(min = 48.dp)
                    .padding(vertical = 8.dp)
                    .testTag(WriterTags.writer(writer)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected, onClick = null)
                Text(
                    text = stringResource(if (writer == Writer.CHATGPT) R.string.settings_writer_chatgpt else R.string.settings_writer_gemini),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
    }
    if (ready.models.size > 1) {
        Text(stringResource(R.string.settings_writer_model), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (model in ready.models) {
                FilterChip(
                    selected = model.slug == ready.model,
                    onClick = { viewModel.onChooseModel(model) },
                    label = { Text(model.name) },
                    modifier = Modifier.testTag(WriterTags.model(model.slug)),
                )
            }
        }
        Text(stringResource(R.string.settings_writer_model_note), style = MaterialTheme.typography.bodyMedium)
    }
    Text(
        text = ready.email?.let { stringResource(R.string.settings_writer_signed_in_as, it) } ?: stringResource(R.string.settings_writer_signed_in),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag(WriterTags.STATUS),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { activity?.let(::openUsage) }, modifier = Modifier.testTag(WriterTags.USAGE)) {
            Text(stringResource(R.string.settings_writer_usage))
        }
        DisconnectButton(viewModel::onDisconnect)
    }
}

/** ChatGPT's own page with what each app used, where he can also set a limit for Parlance. */
private fun openUsage(activity: Activity) {
    try {
        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/settings/usage")))
    } catch (_: ActivityNotFoundException) {
        // No browser: nothing to show it in.
    }
}

@Composable
private fun SignInButton(@StringRes text: Int, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(WriterTags.SIGN_IN)) { Text(stringResource(text)) }
}

@Composable
private fun DisconnectButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.testTag(WriterTags.DISCONNECT)) { Text(stringResource(R.string.settings_writer_disconnect)) }
}

@Composable
private fun Status(@StringRes text: Int, isProblem: Boolean) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.bodyLarge,
        color = if (isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag(WriterTags.PROBLEM),
    )
}

/** Why the last sign-in didn't work, in plain words. */
@Composable
private fun Problem(problem: ChatGptProblem?) {
    val text = when (problem) {
        null -> return
        ChatGptProblem.NOT_SIGNED_IN -> R.string.settings_writer_problem_not_finished
        ChatGptProblem.SIGN_IN_AGAIN -> R.string.settings_writer_again
        ChatGptProblem.NO_PLAN_USE -> R.string.settings_writer_no_plan
        ChatGptProblem.LIMIT_REACHED -> R.string.settings_writer_problem_limit
        ChatGptProblem.NO_CONNECTION -> R.string.settings_writer_problem_no_connection
        ChatGptProblem.NEEDS_UPDATE -> R.string.settings_writer_problem_needs_update
        ChatGptProblem.UNAVAILABLE -> R.string.settings_writer_problem_unavailable
    }
    Status(text, isProblem = true)
}
