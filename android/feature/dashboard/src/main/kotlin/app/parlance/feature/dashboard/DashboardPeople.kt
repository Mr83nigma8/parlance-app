package app.parlance.feature.dashboard

import app.parlance.core.model.FactCategory
import app.parlance.core.vault.ConnectionNotFoundException
import app.parlance.core.vault.ConnectionVault
import java.time.Instant
import java.time.MonthDay
import kotlin.coroutines.cancellation.CancellationException

/** An event detail with a date in it. [text] is personal, so [toString] leaves it out. */
internal class PersonEvent(val id: String, val text: String, val date: WrittenDate, val writtenAt: Instant) {
    override fun toString(): String = "PersonEvent"
}

/**
 * What the dashboard needs about one person, read when it's needed and kept in memory only.
 *
 * @property birthdayUnclear they have a birthday saved, but Parlance can't tell which day it is.
 */
internal class DashboardPerson(
    val id: String,
    val name: String,
    val birthday: MonthDay? = null,
    val birthdayUnclear: Boolean = false,
    val events: List<PersonEvent> = emptyList(),
) {
    override fun toString(): String = "DashboardPerson($id)"
}

/** Reads people, birthdays and events from X Vault: confirmed details only, one person at a time. */
internal class DashboardPeople(private val vault: ConnectionVault) {

    /** Everyone, or null when X Vault can't be read. Nobody's name is ever used to match them. */
    suspend fun load(): List<DashboardPerson>? = try {
        vault.connections().mapNotNull { connection ->
            val facts = try {
                vault.withConnection(connection.id) { it.facts.forAssistance() }
            } catch (deleted: ConnectionNotFoundException) {
                return@mapNotNull null
            }
            val birthdays = facts.filter { it.category == FactCategory.BIRTHDAY }.map { WrittenDates.birthday(it.text) }.distinct()
            DashboardPerson(
                id = connection.id.value,
                name = connection.displayName,
                birthday = birthdays.singleOrNull(),
                birthdayUnclear = birthdays.isNotEmpty() && birthdays.singleOrNull() == null,
                events = facts.filter { it.category == FactCategory.EVENT }.mapNotNull { fact ->
                    WrittenDates.event(fact.text)?.let { PersonEvent(fact.id.value, fact.text, it, fact.updatedAt) }
                },
            )
        }
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (locked: Exception) {
        // A locked or damaged vault. Its errors never reach a log from here.
        null
    } catch (unavailable: LinkageError) {
        // SQLCipher's native library couldn't load. The rest of the dashboard still works.
        null
    }
}
