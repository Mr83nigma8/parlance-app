package app.parlance.feature.setup

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.parlance.core.designsystem.adaptive.AdaptivePanes
import app.parlance.core.onboarding.*

@Composable
fun SetupScreen(
    onBack: () -> Unit,
    status: SetupStatus,
    onKeySettings: () -> Unit,
    onOverlay: () -> Unit,
    onAccessibility: () -> Unit,
    onKeyboardList: () -> Unit,
    onMainKeyboard: () -> Unit,
    onPeople: () -> Unit,
    onNotifications: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = hiltViewModel<SetupViewModel>()
    LifecycleResumeEffect(status) {
        model.refresh(status)
        onPauseOrDispose { }
    }
    SetupContent(
        model.readiness, model.prefs, model.temporary, model::toggle, onBack, onNotifications,
        go = { requirement ->
            when (requirement) {
                StepRequirement.ADD_GEMINI_KEY -> onKeySettings()
                StepRequirement.ALLOW_OVERLAY -> onOverlay()
                StepRequirement.ENABLE_ACCESSIBILITY -> onAccessibility()
                StepRequirement.ENABLE_PARLANCE_KEYBOARD -> onKeyboardList()
                StepRequirement.CHOOSE_MAIN_KEYBOARD -> onMainKeyboard()
                StepRequirement.ADD_FIRST_PERSON -> onPeople()
            }
        },
        modifier = modifier,
    )
}

@Composable
internal fun SetupContent(
    live: Readiness?, prefs: OnboardingPrefs, temporary: Boolean, toggle: (OnboardingStep) -> Unit,
    onBack: () -> Unit, onNotifications: () -> Unit, go: (StepRequirement) -> Unit, modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.setup_back)) }
            Text(stringResource(R.string.setup_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        if (live == null) {
            Text(stringResource(R.string.setup_loading), Modifier.padding(16.dp))
            return@Column
        }
        val plan = OnboardingEngine.evaluate(live.capabilities, prefs)
        AdaptivePanes(
            modifier = Modifier.weight(1f),
            onePaneModifier = Modifier.testTag("single"),
            secondPaneModifier = Modifier.testTag("detail"),
            contentPadding = PaddingValues(16.dp), spacing = 12.dp,
            first = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.setup_summary, plan.doneCount, plan.steps.size))
                    if (temporary) Text(stringResource(R.string.setup_temporary), color = MaterialTheme.colorScheme.error)
                    plan.steps.take(2).forEach { StepCard(it, it.step in live.unavailable, toggle, go) }
                }
            },
            second = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    plan.steps.drop(2).forEach { StepCard(it, it.step in live.unavailable, toggle, go) }
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.setup_tips), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.setup_fold))
                            Text(stringResource(R.string.setup_permissions))
                            val alerts = when (live.notifications) {
                                true -> R.string.setup_alerts_on
                                false -> R.string.setup_alerts_off
                                null -> R.string.setup_alerts_unknown
                            }
                            Text(stringResource(alerts))
                            OutlinedButton(onClick = onNotifications) { Text(stringResource(R.string.setup_go_alerts)) }
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun StepCard(state: OnboardingStepState, unknown: Boolean, toggle: (OnboardingStep) -> Unit, go: (StepRequirement) -> Unit) {
    val (title, why, links) = when (state.step) {
        OnboardingStep.GEMINI_KEY -> Triple(
            R.string.setup_key, R.string.setup_key_why, listOf(StepRequirement.ADD_GEMINI_KEY),
        )
        OnboardingStep.ASSIST_BUBBLE -> Triple(
            R.string.setup_assist, R.string.setup_assist_why,
            listOf(StepRequirement.ALLOW_OVERLAY, StepRequirement.ENABLE_ACCESSIBILITY),
        )
        OnboardingStep.PARLANCE_KEYBOARD -> Triple(
            R.string.setup_keyboard, R.string.setup_keyboard_why,
            listOf(StepRequirement.ENABLE_PARLANCE_KEYBOARD, StepRequirement.CHOOSE_MAIN_KEYBOARD),
        )
        OnboardingStep.FIRST_PERSON -> Triple(
            R.string.setup_people, R.string.setup_people_why, listOf(StepRequirement.ADD_FIRST_PERSON),
        )
    }
    val status = when (state.status) {
        StepStatus.DONE -> R.string.setup_done
        StepStatus.NEEDS_ACTION -> R.string.setup_needs
        StepStatus.PARTIAL -> R.string.setup_partial
        StepStatus.SKIPPED -> R.string.setup_skipped
    }
    OutlinedCard(Modifier.fillMaxWidth().testTag(state.step.name)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(why))
            if (!unknown || state.status == StepStatus.SKIPPED) {
                Text(stringResource(status), color = MaterialTheme.colorScheme.primary)
            }
            if (unknown) Text(stringResource(R.string.setup_unavailable))
            for (requirement in links) {
                val (missing, action) = when (requirement) {
                    StepRequirement.ADD_GEMINI_KEY -> R.string.setup_add_key to R.string.setup_go_key
                    StepRequirement.ALLOW_OVERLAY -> R.string.setup_overlay to R.string.setup_go_overlay
                    StepRequirement.ENABLE_ACCESSIBILITY -> R.string.setup_accessibility to R.string.setup_go_access
                    StepRequirement.ENABLE_PARLANCE_KEYBOARD -> R.string.setup_enable_keyboard to R.string.setup_go_keyboard
                    StepRequirement.CHOOSE_MAIN_KEYBOARD -> R.string.setup_main_keyboard to R.string.setup_go_main
                    StepRequirement.ADD_FIRST_PERSON -> R.string.setup_add_person to R.string.setup_go_people
                }
                if (!unknown && requirement in state.missingRequirements) Text(stringResource(missing))
                OutlinedButton(onClick = { go(requirement) }) { Text(stringResource(action)) }
            }
            if (!unknown && state.restrictedSettingsHintNeeded) Text(stringResource(R.string.setup_restricted))
            if (state.status != StepStatus.DONE) {
                TextButton(onClick = { toggle(state.step) }, modifier = Modifier.testTag("toggle_" + state.step.name)) {
                    Text(stringResource(if (state.status == StepStatus.SKIPPED) R.string.setup_resume else R.string.setup_skip))
                }
            }
        }
    }
}
