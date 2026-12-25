package app.parlance.feature.dates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.parlance.core.dates.Setting
import app.parlance.core.gateway.GeminiProblem

/** Where he adds their bio and asks Gemini, among the choices. */
@Composable
internal fun AskForPerson(model: DatesViewModel) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading(R.string.dates_personal_title)
        Hint(stringResource(R.string.dates_personal_note))
        OutlinedTextField(
            value = model.about,
            onValueChange = model::onAbout,
            label = { Text(stringResource(R.string.dates_about)) },
            minLines = 2,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth().testTag("dates_about"),
        )
        Button(
            onClick = { model.askGemini(model.wishes()) },
            enabled = !model.thinking && !model.loading && (model.person != null || model.about.isNotBlank()),
            modifier = Modifier.testTag("dates_ask"),
        ) { Text(stringResource(R.string.dates_ask)) }
    }
}

/** What he picked on this screen, in Parlance's own words. Nothing he typed is in it. */
internal fun DatesViewModel.wishes(): List<String> = buildList {
    add("how well they know each other: ${choices.stage.words()}")
    add("cost at most: ${choices.maxCost.words()}")
    choices.settings.singleOrNull { it != Setting.EITHER }?.let { add("place: ${it.words()}") }
    choices.energies.singleOrNull()?.let { add("energy: ${it.words()}") }
    choices.weather?.let { add("weather: ${it.words()}") }
    choices.diets.forEach { add("food and drink: ${it.words()}") }
}

private fun Enum<*>.words(): String = name.lowercase().replace('_', ' ')

/** Gemini's ideas, above the ones Parlance knows by itself. */
@Composable
internal fun PersonalIdeas(model: DatesViewModel, onSuggest: ((String) -> Unit)?) {
    if (model.thinking) {
        Hint(stringResource(R.string.dates_thinking))
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    if (model.nothingKnown) ErrorText(stringResource(R.string.dates_nothing_known))
    model.problem?.let { ErrorText(problemText(it)) }
    if (model.personal.isEmpty()) return
    Heading(R.string.dates_personal_title)
    model.personal.forEachIndexed { index, idea ->
        OutlinedCard(Modifier.fillMaxWidth().testTag("dates_personal_$index")) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(idea.title, style = MaterialTheme.typography.titleMedium)
                if (idea.why.isNotEmpty()) Text(idea.why, style = MaterialTheme.typography.bodyMedium)
                ChoicesRow {
                    idea.search?.let { FindPlacesButton(it, "dates_personal_places_$index") }
                    if (onSuggest != null) {
                        TextButton(onClick = { onSuggest(idea.title) }, modifier = Modifier.testTag("dates_suggest_$index")) {
                            Text(stringResource(R.string.dates_suggest))
                        }
                    }
                }
            }
        }
    }
    TextButton(onClick = { model.askGemini(model.wishes()) }) { Text(stringResource(R.string.dates_ask_again)) }
}

@Composable
private fun problemText(problem: GeminiProblem): String = when (problem) {
    GeminiProblem.NoKey, GeminiProblem.KeyUnreadable, GeminiProblem.KeyRejected -> stringResource(R.string.dates_problem_key)
    is GeminiProblem.DailyLimitReached -> stringResource(R.string.dates_problem_limit, problem.limit)
    GeminiProblem.QuotaExhausted -> stringResource(R.string.dates_problem_credit)
    GeminiProblem.NoConnection -> stringResource(R.string.dates_problem_offline)
    GeminiProblem.Blocked -> stringResource(R.string.dates_problem_blocked)
    GeminiProblem.NeedsUpdate, GeminiProblem.Unavailable -> stringResource(R.string.dates_problem)
}
