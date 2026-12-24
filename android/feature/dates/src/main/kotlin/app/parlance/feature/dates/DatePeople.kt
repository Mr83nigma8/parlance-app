package app.parlance.feature.dates

import app.parlance.core.model.ChannelLink
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.vault.ConnectionNotFoundException
import app.parlance.core.vault.ConnectionScope
import app.parlance.core.vault.ConnectionVault

internal data class DatePerson(val connection: Connection, val number: Int?, val link: ChannelLink?) {
    val id get() = connection.id
    override fun toString() = "DatePerson()"
}

/** Same-name people stay separate. Show a confirmed handle when possible and keep the list order. */
internal suspend fun ConnectionVault.datePeople(): List<DatePerson> {
    val all = connections()
    val counts = all.groupingBy { it.displayName.lowercase() }.eachCount()
    return all.mapIndexedNotNull { index, person ->
        if (counts[person.displayName.lowercase()] == 1) return@mapIndexedNotNull DatePerson(person, null, null)
        try {
            withConnection(person.id) { scope ->
                check(scope.connectionId == person.id)
                val link = scope.links.all().firstOrNull { it.connectionId == person.id }
                DatePerson(person, index + 1, link)
            }
        } catch (_: ConnectionNotFoundException) {
            null
        }
    }
}

private suspend fun ConnectionScope.confirmed(id: ConnectionId): List<Fact> {
    check(connectionId == id && connection().id == id)
    return facts.forAssistance().also { facts -> check(facts.all { it.connectionId == id && it.confirmed }) }
}

internal suspend fun ConnectionVault.interestsFor(id: ConnectionId): List<InterestSource> =
    withConnection(id) { scope -> scope.confirmed(id).flatMap(::interestSources).distinct() }

/** A separate, explicit action. Save only the catalog title, at most once per person. */
internal suspend fun ConnectionVault.addDateIdea(id: ConnectionId, title: String) {
    withConnection(id) { scope ->
        val existing = scope.confirmed(id)
        if (existing.none { it.category == FactCategory.DATE_IDEA && it.text.equals(title, ignoreCase = true) }) {
            val added = scope.facts.add(FactCategory.DATE_IDEA, title, Provenance.USER_ENTERED)
            check(added.connectionId == id)
        }
    }
}
