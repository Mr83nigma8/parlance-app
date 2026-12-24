package app.parlance.feature.dates

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.parlance.core.dates.Check
import app.parlance.core.dates.Interest
import app.parlance.core.dates.Suggestion

@Composable
internal fun PlanOverview(model: DatesViewModel, plan: Suggestion) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(plan.idea.title, style = MaterialTheme.typography.headlineSmall)
        val person = model.person
        person?.let { Text(stringResource(R.string.dates_for, it.label())) }
        Summary(plan)
        if (person != null && !model.profileFailed) {
            Hint(stringResource(R.string.dates_vault_note))
            when (model.detail) {
                DetailState.SAVED -> Text(stringResource(R.string.dates_saved_to, person.label()))
                DetailState.SAVING -> Hint(stringResource(R.string.dates_saving))
                else -> {
                    Button(onClick = { model.saveToPerson(person.id) }) {
                        Text(stringResource(R.string.dates_save_to, person.label()))
                    }
                    if (model.detail == DetailState.FAILED) ErrorText(stringResource(R.string.dates_save_failed))
                }
            }
        } else if (model.profileFailed) {
            Hint(stringResource(R.string.dates_profile_failed))
        }
        Heading(R.string.dates_topics)
        // Even without selected interests, the activity itself offers something to talk about.
        val topics = plan.topics.ifEmpty { plan.idea.interests.take(3) }
        topics.forEach { topic -> Text(stringResource(topic.question())) }
    }
}

@Composable
internal fun Checklist(model: DatesViewModel, plan: Suggestion) {
    Column(Modifier.fillMaxWidth()) {
        Heading(R.string.dates_checklist)
        plan.checklist.forEach { check ->
            val checked = check in model.checked
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = checked, role = Role.Checkbox, onValueChange = { model.tick(check) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = checked, onCheckedChange = null)
                Text(stringResource(check.label()), modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

@StringRes
private fun Check.label() = when (this) {
    Check.MEET_IN_PUBLIC -> R.string.dates_public
    Check.TELL_A_FRIEND -> R.string.dates_friend
    Check.OWN_WAY_HOME -> R.string.dates_home
    Check.WATCH_YOUR_DRINK -> R.string.dates_drink
    Check.CHECK_OPENING_HOURS -> R.string.dates_hours
    Check.CHECK_IF_BOOKING_NEEDED -> R.string.dates_booking
    Check.CHECK_WEATHER -> R.string.dates_forecast
    Check.CHECK_INGREDIENTS -> R.string.dates_ingredients
    Check.CONFIRM_PLAN -> R.string.dates_confirm
    Check.CHECK_SHARED_PREFERENCES -> R.string.dates_preferences
}

@StringRes
private fun Interest.question() = when (this) {
    Interest.FOOD -> R.string.dates_topic_food
    Interest.MUSIC -> R.string.dates_topic_music
    Interest.ART -> R.string.dates_topic_art
    Interest.OUTDOORS -> R.string.dates_topic_outdoors
    Interest.SPORTS -> R.string.dates_topic_sports
    Interest.GAMES -> R.string.dates_topic_games
    Interest.LEARNING -> R.string.dates_topic_learning
    Interest.NIGHTLIFE -> R.string.dates_topic_nightlife
    Interest.BOOKS -> R.string.dates_topic_books
    Interest.FILM -> R.string.dates_topic_film
    Interest.COMMUNITY -> R.string.dates_topic_community
    Interest.NATURE -> R.string.dates_topic_nature
    Interest.HISTORY -> R.string.dates_topic_history
    Interest.DANCE -> R.string.dates_topic_dance
}
