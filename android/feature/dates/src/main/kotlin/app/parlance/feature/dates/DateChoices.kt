package app.parlance.feature.dates

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.parlance.core.dates.Cost
import app.parlance.core.dates.Daypart
import app.parlance.core.dates.Diet
import app.parlance.core.dates.Energy
import app.parlance.core.dates.Interest
import app.parlance.core.dates.Setting
import app.parlance.core.dates.Stage
import app.parlance.core.dates.TimeWindow
import app.parlance.core.dates.Weather
import app.parlance.core.model.FactCategory
import app.parlance.core.model.ListedApps
import app.parlance.core.model.Provenance
import java.time.LocalTime

@Composable
internal fun Heading(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoicesRow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
internal fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(text) })
}

@Composable
internal fun DatePerson.label(): String {
    val name = connection.displayName
    return when {
        link != null -> stringResource(R.string.dates_handle, name, link.handle, ListedApps.shortName(link.channel))
        number != null -> stringResource(R.string.dates_duplicate, name, number)
        else -> name
    }
}

@Composable
private fun Who(model: DatesViewModel) {
    Heading(R.string.dates_who)
    val people = model.people
    val person = model.person
    when {
        model.peopleFailed -> {
            Hint(stringResource(R.string.dates_people_failed))
            TextButton(onClick = model::loadPeople) { Text(stringResource(R.string.dates_try_again)) }
        }
        people == null -> Hint(stringResource(R.string.dates_loading))
        people.isEmpty() -> Hint(stringResource(R.string.dates_no_people))
        else -> {
            Text(person?.label() ?: stringResource(R.string.dates_nobody))
            OutlinedButton(onClick = model::togglePicker, enabled = !model.marking) {
                val label = when {
                    model.picking -> R.string.dates_cancel
                    person == null -> R.string.dates_pick
                    else -> R.string.dates_change
                }
                Text(stringResource(label))
            }
            if (model.picking) {
                TextButton(onClick = { model.choose(null) }) { Text(stringResource(R.string.dates_no_person)) }
                people.forEach { option ->
                    OutlinedButton(onClick = { model.choose(option) }, modifier = Modifier.fillMaxWidth()) {
                        Text(option.label())
                    }
                }
            }
            if (model.profileFailed) Hint(stringResource(R.string.dates_profile_failed))
        }
    }
}

@Composable
internal fun DateChoices(model: DatesViewModel) {
    val p = model.choices
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Who(model)
        if (model.loading) return@Column
        AskForPerson(model)
        Heading(R.string.dates_stage)
        ChoicesRow {
            Stage.entries.forEach { stage ->
                val text = when (stage) {
                    Stage.FIRST_DATE -> R.string.dates_first
                    Stage.EARLY -> R.string.dates_early
                    Stage.ESTABLISHED -> R.string.dates_established
                }
                Choice(stringResource(text), stage == p.stage) { model.change(p.copy(stage = stage)) }
            }
        }
        Heading(R.string.dates_budget)
        ChoicesRow {
            Cost.entries.forEach { cost ->
                val text = when (cost) {
                    Cost.FREE -> R.string.dates_free
                    Cost.LOW -> R.string.dates_low
                    Cost.MEDIUM -> R.string.dates_medium
                    Cost.HIGH -> R.string.dates_high
                }
                Choice(stringResource(text), cost == p.maxCost) { model.change(p.copy(maxCost = cost)) }
            }
        }
        Heading(R.string.dates_setting)
        ChoicesRow {
            Setting.entries.forEach { setting ->
                val values = if (setting == Setting.EITHER) Setting.entries.toSet() else setOf(setting)
                Choice(stringResource(setting.label()), p.settings == values) { model.change(p.copy(settings = values)) }
            }
        }
        Heading(R.string.dates_energy)
        ChoicesRow {
            val any = Energy.entries.toSet()
            Choice(stringResource(R.string.dates_any), p.energies == any) { model.change(p.copy(energies = any)) }
            Energy.entries.forEach { energy ->
                Choice(stringResource(energy.label()), p.energies == setOf(energy)) {
                    model.change(p.copy(energies = setOf(energy)))
                }
            }
        }
        Heading(R.string.dates_time)
        ChoicesRow {
            Choice(stringResource(R.string.dates_any), p.window == null) { model.change(p.copy(window = null)) }
            Daypart.entries.forEach { part ->
                val window = TimeWindow(LocalTime.of(part.from, 0), LocalTime.of(part.until % 24, 0))
                val text = when (part) {
                    Daypart.MORNING -> R.string.dates_morning
                    Daypart.AFTERNOON -> R.string.dates_afternoon
                    Daypart.EVENING -> R.string.dates_evening
                    Daypart.NIGHT -> R.string.dates_night
                }
                Choice(stringResource(text), p.window == window) { model.change(p.copy(window = window)) }
            }
        }
        Heading(R.string.dates_duration)
        ChoicesRow {
            listOf(30, 45, 60, 90, 120, 180, 1440).forEach { minutes ->
                val text = if (minutes == 1440) stringResource(R.string.dates_unlimited) else stringResource(R.string.dates_minutes, minutes)
                Choice(text, p.maxMinutes == minutes) { model.change(p.copy(maxMinutes = minutes)) }
            }
        }
        Heading(R.string.dates_diet)
        ChoicesRow {
            Diet.entries.forEach { diet ->
                val text = when (diet) {
                    Diet.VEGETARIAN -> R.string.dates_vegetarian
                    Diet.VEGAN -> R.string.dates_vegan
                    Diet.GLUTEN_FREE -> R.string.dates_gluten_free
                    Diet.HALAL -> R.string.dates_halal
                    Diet.KOSHER -> R.string.dates_kosher
                    Diet.NO_ALCOHOL -> R.string.dates_no_alcohol
                }
                Choice(stringResource(text), diet in p.diets) { model.change(p.copy(diets = p.diets.toggled(diet))) }
            }
        }
        if (p.diets.isNotEmpty()) Hint(stringResource(R.string.dates_diet_note))
        Heading(R.string.dates_weather)
        ChoicesRow {
            Choice(stringResource(R.string.dates_any), p.weather == null) { model.change(p.copy(weather = null)) }
            Weather.entries.forEach { weather ->
                val text = when (weather) {
                    Weather.RAIN -> R.string.dates_rain
                    Weather.HOT -> R.string.dates_hot
                    Weather.COLD -> R.string.dates_cold
                }
                Choice(stringResource(text), p.weather == weather) { model.change(p.copy(weather = weather)) }
            }
        }
        Heading(R.string.dates_interests)
        Hint(stringResource(R.string.dates_interest_hint))
        ChoicesRow {
            Interest.entries.forEach { tag ->
                Choice(stringResource(tag.label()), tag in p.shared) { model.change(p.copy(shared = p.shared.toggled(tag))) }
            }
        }
        if (model.sources.isNotEmpty()) {
            Text(stringResource(R.string.dates_sources), style = MaterialTheme.typography.labelLarge)
            model.sources.forEach { source -> Source(source) }
        }
        Hint(stringResource(R.string.dates_private))
    }
}

private fun <T> Set<T>.toggled(value: T) = if (value in this) this - value else this + value

@Composable
private fun Source(source: InterestSource) {
    val category = when (source.category) {
        FactCategory.INTEREST -> R.string.dates_interest
        FactCategory.HOBBY -> R.string.dates_hobby
        FactCategory.ACTIVITY -> R.string.dates_activity
        FactCategory.FAVORITE -> R.string.dates_favorite
        FactCategory.FAVORITE_FOOD -> R.string.dates_favorite_food
        FactCategory.PREFERENCE -> R.string.dates_preference
        else -> return
    }
    val origin = when (source.provenance) {
        Provenance.USER_ENTERED -> R.string.dates_entered
        Provenance.IMPORTED -> R.string.dates_imported
        Provenance.INFERRED -> R.string.dates_inferred
    }
    Hint(stringResource(R.string.dates_source, stringResource(source.tag.label()), stringResource(category), stringResource(origin)))
}

@StringRes
internal fun Energy.label() = when (this) {
    Energy.CALM -> R.string.dates_calm
    Energy.MODERATE -> R.string.dates_moderate
    Energy.ACTIVE -> R.string.dates_active
}

@StringRes
internal fun Setting.label() = when (this) {
    Setting.INDOOR -> R.string.dates_inside
    Setting.OUTDOOR -> R.string.dates_outside
    Setting.EITHER -> R.string.dates_either
}

@StringRes
internal fun Interest.label() = when (this) {
    Interest.FOOD -> R.string.dates_food
    Interest.MUSIC -> R.string.dates_music
    Interest.ART -> R.string.dates_art
    Interest.OUTDOORS -> R.string.dates_outside
    Interest.SPORTS -> R.string.dates_sports
    Interest.GAMES -> R.string.dates_games
    Interest.LEARNING -> R.string.dates_learning
    Interest.NIGHTLIFE -> R.string.dates_nightlife
    Interest.BOOKS -> R.string.dates_books
    Interest.FILM -> R.string.dates_film
    Interest.COMMUNITY -> R.string.dates_community
    Interest.NATURE -> R.string.dates_nature
    Interest.HISTORY -> R.string.dates_history
    Interest.DANCE -> R.string.dates_dance
}
