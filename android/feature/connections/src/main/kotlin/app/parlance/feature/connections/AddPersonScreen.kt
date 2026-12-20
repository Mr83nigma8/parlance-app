package app.parlance.feature.connections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.model.Channel

/**
 * Add person, filling the window: a real name, a username and where it is, or both, so a profile
 * can be started before any chat, even when only a username is known. A username is linked only
 * after the confirm screen that follows.
 */
@Composable
internal fun AddPersonScreen(
    form: AddPersonForm,
    busy: Boolean,
    sameName: Boolean,
    paneLayout: PaneLayout,
    viewModel: PeopleViewModel,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().testTag(PeopleTags.ADD_SCREEN)) {
        TopBar(title = stringResource(R.string.people_add_person), onBack = onBack)
        AdaptivePanes(
            paneLayout = paneLayout,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(16.dp),
            spacing = 16.dp,
            first = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = stringResource(R.string.people_add_person_intro), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = form.name,
                        onValueChange = viewModel::onAddNameChange,
                        label = { Text(stringResource(R.string.people_real_name_label)) },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth().testTag(PeopleTags.ADD_NAME),
                    )
                    if (sameName) {
                        Text(text = stringResource(R.string.people_same_name_warning), style = MaterialTheme.typography.bodySmall)
                    }
                    SectionTitle(stringResource(R.string.people_add_where))
                    PlatformPicker(
                        choice = form.platform,
                        enabled = !busy,
                        onListed = viewModel::onAddPlatform,
                        onOther = viewModel::onAddOtherPlatform,
                        onOtherName = viewModel::onAddOtherPlatformName,
                    )
                }
            },
            second = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = form.handle,
                        onValueChange = viewModel::onAddHandleChange,
                        label = { Text(stringResource(R.string.people_link_handle_label)) },
                        singleLine = true,
                        enabled = !busy,
                        isError = form.error != null,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth().testTag(PeopleTags.ADD_HANDLE),
                    )
                    Text(text = stringResource(R.string.people_add_username_hint), style = MaterialTheme.typography.bodySmall)
                    form.error?.let { error ->
                        Text(
                            text = stringResource(error.text),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag(PeopleTags.LINK_ERROR),
                        )
                    }
                    Button(
                        onClick = viewModel::onConfirmAddPerson,
                        enabled = !busy && (form.name.isNotBlank() || form.handle.isNotBlank()),
                        modifier = Modifier.testTag(PeopleTags.ADD_CONFIRM),
                    ) {
                        Text(stringResource(R.string.people_add))
                    }
                }
            },
        )
    }
}

/**
 * Where a username is: text messages, a listed app, or Other with the name of an app or a site
 * that isn't listed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlatformPicker(
    choice: PlatformChoice,
    enabled: Boolean,
    onListed: (Channel) -> Unit,
    onOther: () -> Unit,
    onOtherName: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.selectableGroup()) {
            Platforms.choices.forEach { channel ->
                FilterChip(
                    selected = !choice.other && choice.listed == channel,
                    onClick = { onListed(channel) },
                    enabled = enabled,
                    label = { Text(platformName(channel)) },
                    modifier = Modifier.testTag(PeopleTags.platform(channel.key)),
                )
            }
            FilterChip(
                selected = choice.other,
                onClick = onOther,
                enabled = enabled,
                label = { Text(stringResource(R.string.people_platform_other)) },
                modifier = Modifier.testTag(PeopleTags.PLATFORM_OTHER),
            )
        }
        if (choice.other) {
            OutlinedTextField(
                value = choice.otherName,
                onValueChange = onOtherName,
                label = { Text(stringResource(R.string.people_platform_other_label)) },
                supportingText = { Text(stringResource(R.string.people_platform_other_hint)) },
                singleLine = true,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth().testTag(PeopleTags.OTHER_PLATFORM_FIELD),
            )
        }
    }
}
