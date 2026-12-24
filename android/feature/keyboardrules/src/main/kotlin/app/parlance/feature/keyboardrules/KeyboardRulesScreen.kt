package app.parlance.feature.keyboardrules

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.designsystem.adaptive.MaxContentWidth
import app.parlance.core.keyboardprefs.AppKeyboardMode
import app.parlance.core.keyboardprefs.KeyboardDecision
import app.parlance.core.keyboardprefs.SensitiveAppCategory
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Test tags for Keyboard rules UI tests. */
internal object KeyboardRulesTags {
    const val BACK = "keyboard_rules_back"
    const val NOTICE = "keyboard_rules_notice"
    const val NOT_CONNECTED_BANNER = "keyboard_rules_not_connected"
    const val SENSITIVE_FIELDS_NOTE = "keyboard_rules_sensitive_fields"
    const val UNREADABLE_BANNER = "keyboard_rules_unreadable_banner"
    const val UNREADABLE_RESET = "keyboard_rules_unreadable_reset"
    const val SEARCH_INPUT = "keyboard_rules_search"
    const val DETAIL_CARD = "keyboard_rules_detail_card"
    const val DETAIL_STATUS = "keyboard_rules_detail_status"
    const val DETAIL_SENSITIVE_REASON = "keyboard_rules_detail_sensitive_reason"
    const val MODE_DEFAULT = "keyboard_rules_mode_default"
    const val MODE_ALLOWED = "keyboard_rules_mode_allowed"
    const val MODE_VISIT_ONLY = "keyboard_rules_mode_visit_only"
    const val MODE_BLOCKED = "keyboard_rules_mode_blocked"
    const val RESET_ALL = "keyboard_rules_reset_all"
    const val CONFIRM_RESET = "keyboard_rules_confirm_reset"
    const val CANCEL_RESET = "keyboard_rules_cancel_reset"

    fun appRow(packageName: String): String = "keyboard_rules_app_$packageName"
    fun pauseButton(option: PauseDurationOption): String = "keyboard_rules_pause_${option.name}"
}

/**
 * Keyboard rules screen (issue #167): lets the owner set per-app Parlance Keyboard modes
 * (Allowed, Visit only, Paused for a time, Blocked, or Starting rule) on `:core:keyboardprefs`.
 *
 * One column on the Galaxy Z Fold8's cover screen; two side-by-side panes from 600 dp.
 */
@Composable
fun KeyboardRulesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KeyboardRulesContent(
        onBack = onBack,
        viewModel = hiltViewModel(),
        modifier = modifier,
    )
}

@Composable
internal fun KeyboardRulesContent(
    onBack: () -> Unit,
    viewModel: KeyboardRulesViewModel,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
        ) {
            KeyboardRulesTopBar(onBack = onBack)
            if (viewModel.busy || !viewModel.loaded) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (viewModel.storageUnreadable) {
                UnreadableRulesBanner(
                    onResetAll = viewModel::requestResetAll,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                AdaptivePanes(
                    first = { AppsListPane(viewModel = viewModel) },
                    second = { RuleDetailPane(viewModel = viewModel) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    onePaneModifier = Modifier.widthIn(max = MaxContentWidth),
                    contentPadding = PaddingValues(16.dp),
                    spacing = 16.dp,
                )
            }
        }
    }

    if (viewModel.confirmReset) {
        AlertDialog(
            onDismissRequest = viewModel::dismissResetAll,
            title = { Text(stringResource(R.string.keyboard_rules_confirm_reset_title)) },
            text = { Text(stringResource(R.string.keyboard_rules_confirm_reset_body)) },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmResetAll,
                    modifier = Modifier.testTag(KeyboardRulesTags.CONFIRM_RESET),
                ) {
                    Text(stringResource(R.string.keyboard_rules_confirm_reset_button))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissResetAll,
                    modifier = Modifier.testTag(KeyboardRulesTags.CANCEL_RESET),
                ) {
                    Text(stringResource(R.string.keyboard_rules_cancel))
                }
            },
        )
    }
}

@Composable
private fun KeyboardRulesTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag(KeyboardRulesTags.BACK),
        ) {
            Icon(
                painter = painterResource(R.drawable.keyboard_rules_ic_back),
                contentDescription = stringResource(R.string.keyboard_rules_back),
            )
        }
        Column(modifier = Modifier.padding(start = 4.dp)) {
            Text(
                text = stringResource(R.string.keyboard_rules_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.keyboard_rules_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnreadableRulesBanner(
    onResetAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag(KeyboardRulesTags.UNREADABLE_BANNER),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.keyboard_rules_unreadable_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Text(
                text = stringResource(R.string.keyboard_rules_unreadable_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            Button(
                onClick = onResetAll,
                modifier = Modifier.testTag(KeyboardRulesTags.UNREADABLE_RESET),
            ) {
                Text(stringResource(R.string.keyboard_rules_unreadable_reset))
            }
        }
    }
}

@Composable
private fun AppsListPane(viewModel: KeyboardRulesViewModel) {
    val shown = viewModel.filteredApps
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        viewModel.notice?.let { notice ->
            RulesNoticeCard(notice = notice, onDismiss = viewModel::dismissNotice)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Text(
                text = stringResource(R.string.keyboard_rules_not_connected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .padding(12.dp)
                    .testTag(KeyboardRulesTags.NOT_CONNECTED_BANNER),
            )
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .testTag(KeyboardRulesTags.SENSITIVE_FIELDS_NOTE),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.keyboard_rules_sensitive_fields_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = stringResource(R.string.keyboard_rules_sensitive_fields_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        OutlinedTextField(
            value = viewModel.searchQuery,
            onValueChange = viewModel::onSearchQueryChange,
            label = { Text(stringResource(R.string.keyboard_rules_search_label)) },
            placeholder = { Text(stringResource(R.string.keyboard_rules_search_hint)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(KeyboardRulesTags.SEARCH_INPUT),
        )

        Text(
            text = stringResource(R.string.keyboard_rules_apps_heading, shown.size),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )

        if (shown.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Text(
                    text = stringResource(
                        if (viewModel.apps.isEmpty()) {
                            R.string.keyboard_rules_empty_apps
                        } else {
                            R.string.keyboard_rules_empty_search
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            shown.forEach { app ->
                val selected = app.packageName == viewModel.selectedApp?.packageName
                val decision = viewModel.decisionFor(app.packageName)
                Card(
                    onClick = { viewModel.selectApp(app.packageName) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(KeyboardRulesTags.appRow(app.packageName)),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIconBadge(app = app)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = decisionSummaryText(decision),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleDetailPane(viewModel: KeyboardRulesViewModel) {
    val selected = viewModel.selectedApp
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(KeyboardRulesTags.DETAIL_CARD),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.keyboard_rules_detail_heading),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )

                if (selected == null) {
                    Text(
                        text = stringResource(R.string.keyboard_rules_select_prompt),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val decision = viewModel.decisionFor(selected.packageName)
                    val customMode = viewModel.customModeFor(selected.packageName)

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIconBadge(app = selected)
                        Column {
                            Text(text = selected.label, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = selected.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Text(
                        text = decisionSummaryText(decision),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag(KeyboardRulesTags.DETAIL_STATUS),
                    )

                    selected.defaultSensitiveCategory?.let { category ->
                        Text(
                            text = stringResource(
                                R.string.keyboard_rules_sensitive_reason_note,
                                sensitiveCategoryReason(category),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(KeyboardRulesTags.DETAIL_SENSITIVE_REASON),
                        )
                    }

                    HorizontalDivider()

                    Text(
                        text = stringResource(R.string.keyboard_rules_mode_label),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = customMode == null,
                            onClick = { viewModel.resetAppToDefault(selected.packageName) },
                            label = { Text(stringResource(R.string.keyboard_rules_mode_default)) },
                            modifier = Modifier.testTag(KeyboardRulesTags.MODE_DEFAULT),
                        )
                        FilterChip(
                            selected = customMode is AppKeyboardMode.Enabled,
                            onClick = { viewModel.setAppMode(selected.packageName, AppKeyboardMode.Enabled) },
                            label = { Text(stringResource(R.string.keyboard_rules_mode_allowed)) },
                            modifier = Modifier.testTag(KeyboardRulesTags.MODE_ALLOWED),
                        )
                        FilterChip(
                            selected = customMode is AppKeyboardMode.VisitOnly,
                            onClick = { viewModel.setAppMode(selected.packageName, AppKeyboardMode.VisitOnly) },
                            label = { Text(stringResource(R.string.keyboard_rules_mode_visit_only)) },
                            modifier = Modifier.testTag(KeyboardRulesTags.MODE_VISIT_ONLY),
                        )
                        FilterChip(
                            selected = customMode is AppKeyboardMode.Blocked,
                            onClick = { viewModel.setAppMode(selected.packageName, AppKeyboardMode.Blocked) },
                            label = { Text(stringResource(R.string.keyboard_rules_mode_blocked)) },
                            modifier = Modifier.testTag(KeyboardRulesTags.MODE_BLOCKED),
                        )
                    }

                    Text(
                        text = stringResource(R.string.keyboard_rules_pause_label),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PauseDurationOption.entries.forEach { option ->
                            OutlinedButton(
                                onClick = { viewModel.pauseApp(selected.packageName, option) },
                                modifier = Modifier.testTag(KeyboardRulesTags.pauseButton(option)),
                            ) {
                                Text(pauseDurationLabel(option))
                            }
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.keyboard_rules_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = viewModel::requestResetAll,
                    modifier = Modifier.testTag(KeyboardRulesTags.RESET_ALL),
                ) {
                    Text(stringResource(R.string.keyboard_rules_reset_all))
                }
            }
        }
    }
}

@Composable
private fun AppIconBadge(app: InstalledAppInfo) {
    if (app.icon != null) {
        Image(
            bitmap = app.icon,
            contentDescription = null,
            modifier = Modifier.size(36.dp),
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.size(36.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = app.label.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun RulesNoticeCard(
    notice: KeyboardRulesNotice,
    onDismiss: () -> Unit,
) {
    val msgRes = when (notice) {
        KeyboardRulesNotice.RULE_SAVED -> R.string.keyboard_rules_notice_saved
        KeyboardRulesNotice.RULE_CAP_REACHED -> R.string.keyboard_rules_notice_cap
        KeyboardRulesNotice.RESET_DONE -> R.string.keyboard_rules_notice_reset
        KeyboardRulesNotice.SAVE_FAILED -> R.string.keyboard_rules_notice_save_failed
        KeyboardRulesNotice.RESET_FAILED -> R.string.keyboard_rules_notice_reset_failed
    }
    val isError = notice == KeyboardRulesNotice.SAVE_FAILED ||
        notice == KeyboardRulesNotice.RESET_FAILED ||
        notice == KeyboardRulesNotice.RULE_CAP_REACHED
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(KeyboardRulesTags.NOTICE)
            .semantics { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(
            containerColor = if (isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(msgRes),
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.keyboard_rules_notice_dismiss))
            }
        }
    }
}

@Composable
private fun decisionSummaryText(decision: KeyboardDecision): String = when (decision) {
    is KeyboardDecision.AllowInsert -> stringResource(
        if (decision.visitOnly) {
            R.string.keyboard_rules_status_visit_only
        } else {
            R.string.keyboard_rules_status_allowed
        },
    )

    KeyboardDecision.BlockedForApp -> stringResource(R.string.keyboard_rules_status_blocked)
    is KeyboardDecision.BlockedDefaultSensitiveApp -> sensitiveCategoryReason(decision.category)
    is KeyboardDecision.PausedForApp -> stringResource(
        R.string.keyboard_rules_status_paused,
        formatEpochTime(decision.untilEpochMillis),
    )

    is KeyboardDecision.RefuseSensitiveField,
    KeyboardDecision.InvalidPackage,
    -> stringResource(R.string.keyboard_rules_status_invalid)
}

@Composable
private fun sensitiveCategoryReason(category: SensitiveAppCategory): String = when (category) {
    SensitiveAppCategory.BANKING_AND_FINANCE -> stringResource(R.string.keyboard_rules_default_blocked_banking)
    SensitiveAppCategory.PASSWORD_MANAGER -> stringResource(R.string.keyboard_rules_default_blocked_passwords)
    SensitiveAppCategory.AUTHENTICATOR_2FA -> stringResource(R.string.keyboard_rules_default_blocked_2fa)
    SensitiveAppCategory.CRYPTO_AND_WALLET -> stringResource(R.string.keyboard_rules_default_blocked_crypto)
}

@Composable
private fun pauseDurationLabel(option: PauseDurationOption): String = when (option) {
    PauseDurationOption.ONE_HOUR -> stringResource(R.string.keyboard_rules_pause_1h)
    PauseDurationOption.EIGHT_HOURS -> stringResource(R.string.keyboard_rules_pause_8h)
    PauseDurationOption.TWENTY_FOUR_HOURS -> stringResource(R.string.keyboard_rules_pause_24h)
}

private fun formatEpochTime(epochMillis: Long): String {
    val formatter = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault())
    return Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(formatter)
}
