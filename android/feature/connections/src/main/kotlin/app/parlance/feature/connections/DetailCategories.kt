package app.parlance.feature.connections

import androidx.annotation.StringRes
import app.parlance.core.model.FactCategory

/** How the kinds of detail appear on a person's page. */
internal object DetailCategories {

    /** The order of a person's details on their page, and of the choices under Add a detail. */
    val ordered: List<FactCategory> = listOf(
        FactCategory.NICKNAME,
        FactCategory.BIRTHDAY,
        FactCategory.FAVORITE_COLOR,
        FactCategory.FAVORITE_FOOD,
        FactCategory.FAVORITE,
        FactCategory.INTEREST,
        FactCategory.HOBBY,
        FactCategory.ACTIVITY,
        FactCategory.DATE_IDEA,
        FactCategory.EVENT,
        FactCategory.PREFERENCE,
        FactCategory.GOAL,
        FactCategory.NOTE,
        FactCategory.OTHER,
    )

    /** Kinds that hold one detail: Add a detail stops offering them once there is one. */
    val single: Set<FactCategory> = setOf(FactCategory.BIRTHDAY)

    @StringRes
    fun title(category: FactCategory): Int = when (category) {
        FactCategory.NICKNAME -> R.string.people_category_nickname
        FactCategory.BIRTHDAY -> R.string.people_category_birthday
        FactCategory.FAVORITE_COLOR -> R.string.people_category_favorite_color
        FactCategory.FAVORITE_FOOD -> R.string.people_category_favorite_food
        FactCategory.FAVORITE -> R.string.people_category_favorite
        FactCategory.INTEREST -> R.string.people_category_interest
        FactCategory.HOBBY -> R.string.people_category_hobby
        FactCategory.ACTIVITY -> R.string.people_category_activity
        FactCategory.DATE_IDEA -> R.string.people_category_date_idea
        FactCategory.EVENT -> R.string.people_category_event
        FactCategory.PREFERENCE -> R.string.people_category_preference
        FactCategory.GOAL -> R.string.people_category_goal
        FactCategory.NOTE -> R.string.people_category_note
        FactCategory.OTHER -> R.string.people_category_other
    }

    @StringRes
    fun hint(category: FactCategory): Int = when (category) {
        FactCategory.NICKNAME -> R.string.people_hint_nickname
        FactCategory.BIRTHDAY -> R.string.people_hint_birthday
        FactCategory.FAVORITE_COLOR -> R.string.people_hint_favorite_color
        FactCategory.FAVORITE_FOOD -> R.string.people_hint_favorite_food
        FactCategory.FAVORITE -> R.string.people_hint_favorite
        FactCategory.INTEREST -> R.string.people_hint_interest
        FactCategory.HOBBY -> R.string.people_hint_hobby
        FactCategory.ACTIVITY -> R.string.people_hint_activity
        FactCategory.DATE_IDEA -> R.string.people_hint_date_idea
        FactCategory.EVENT -> R.string.people_hint_event
        FactCategory.PREFERENCE -> R.string.people_hint_preference
        FactCategory.GOAL -> R.string.people_hint_goal
        FactCategory.NOTE -> R.string.people_hint_note
        FactCategory.OTHER -> R.string.people_hint_other
    }
}
