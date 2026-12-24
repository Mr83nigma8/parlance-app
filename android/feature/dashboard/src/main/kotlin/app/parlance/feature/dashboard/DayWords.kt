package app.parlance.feature.dashboard

import android.content.res.Resources
import androidx.annotation.StringRes
import app.parlance.core.occasions.OccasionKind
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** "Today", "Tomorrow", "In 5 days", or "2 days ago" for a birthday the daily limit held back. */
internal fun daysAway(resources: Resources, day: LocalDate, today: LocalDate): String {
    val days = ChronoUnit.DAYS.between(today, day).toInt()
    return when {
        days == 0 -> resources.getString(R.string.dashboard_today)
        days == 1 -> resources.getString(R.string.dashboard_tomorrow)
        days > 1 -> resources.getQuantityString(R.plurals.dashboard_in_days, days, days)
        else -> resources.getQuantityString(R.plurals.dashboard_days_ago, -days, -days)
    }
}

@StringRes
internal fun holidayName(kind: OccasionKind): Int = when (kind) {
    OccasionKind.NEW_YEARS_DAY -> R.string.dashboard_new_years_day
    OccasionKind.MARTIN_LUTHER_KING_JR_DAY -> R.string.dashboard_mlk_day
    OccasionKind.VALENTINES_DAY -> R.string.dashboard_valentines_day
    OccasionKind.EASTER -> R.string.dashboard_easter
    OccasionKind.MOTHERS_DAY -> R.string.dashboard_mothers_day
    OccasionKind.MEMORIAL_DAY -> R.string.dashboard_memorial_day
    OccasionKind.FATHERS_DAY -> R.string.dashboard_fathers_day
    OccasionKind.INDEPENDENCE_DAY -> R.string.dashboard_independence_day
    OccasionKind.LABOR_DAY -> R.string.dashboard_labor_day
    OccasionKind.HALLOWEEN -> R.string.dashboard_halloween
    OccasionKind.THANKSGIVING -> R.string.dashboard_thanksgiving
    OccasionKind.CHRISTMAS_EVE -> R.string.dashboard_christmas_eve
    OccasionKind.CHRISTMAS_DAY -> R.string.dashboard_christmas_day
    OccasionKind.NEW_YEARS_EVE -> R.string.dashboard_new_years_eve
    OccasionKind.ONE_MONTH, OccasionKind.THREE_MONTHS, OccasionKind.SIX_MONTHS, OccasionKind.ANNIVERSARY ->
        error("Milestones aren't offered")
}
