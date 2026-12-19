package app.parlance.feature.connections

import androidx.annotation.StringRes
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ChannelLinkId
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.FactId
import app.parlance.core.model.Provenance
import app.parlance.core.vault.LinkProposal
import app.parlance.core.vault.MergeProposal
import app.parlance.core.vault.SplitProposal
import java.time.Instant

// What the People screens show. All of it lives in memory only, in PeopleViewModel; saved state
// gets the open person's ID and nothing else. Every toString() below shows IDs only, so nothing
// about a person can reach a log even by accident.

/** One person in the list. */
internal data class PersonRow(
    val id: ConnectionId,
    /** Personal text: their real name, or the username they were added with until it's known. */
    val name: String,
    /** Personal text: confirmed nicknames only. */
    val nicknames: List<String>,
    /** Their confirmed usernames, each in one app, in the order they were linked. */
    val links: List<ChannelLink>,
    val updatedAt: Instant,
) {
    override fun toString(): String = "PersonRow(id=${id.value})"
}

internal sealed interface ListState {
    data object Loading : ListState

    data class Ready(val people: List<PersonRow>) : ListState {
        override fun toString(): String = "ListState.Ready(${people.size} people)"
    }

    data class Problem(val problem: VaultProblem) : ListState
}

/** Why X Vault can't show anything. */
internal enum class VaultProblem(@StringRes val text: Int) {
    /** Its key can't be read, so it stays locked rather than replace the key and lose everything. */
    LOCKED(R.string.people_problem_locked),
    UNAVAILABLE(R.string.people_problem_unavailable),
}

/** Everything on one person's page. All of it belongs to [id]: it's read in one vault request bound to [id]. */
internal data class PersonPage(
    val id: ConnectionId,
    /** Personal text. */
    val name: String,
    val updatedAt: Instant,
    val facts: List<Fact>,
    val links: List<ChannelLink>,
    val sessionCount: Int,
) {
    override fun toString(): String = "PersonPage(id=${id.value})"
}

/** The open person's page. Each state names the person it's for, and the screen shows it only while that person is open. */
internal sealed interface PageState {
    val id: ConnectionId

    data class Loading(override val id: ConnectionId) : PageState

    data class Ready(val page: PersonPage) : PageState {
        override val id: ConnectionId get() = page.id
        override fun toString(): String = "PageState.Ready(id=${id.value})"
    }

    data class Problem(override val id: ConnectionId, val problem: VaultProblem) : PageState
}

/** A person as the confirm screens show them, read in a vault request bound to [id]. */
internal data class PersonSummary(
    val id: ConnectionId,
    /** Personal text. */
    val name: String,
    /** Personal text: confirmed nicknames only. */
    val nicknames: List<String>,
    val links: List<ChannelLink>,
    val detailCount: Int,
    val conversationCount: Int,
) {
    override fun toString(): String = "PersonSummary(id=${id.value})"
}

/** A question over the People screens, always about the open person: deleting or unlinking something. */
internal sealed interface PeopleDialog {
    /** The person it's about. */
    val personId: ConnectionId?

    data class DeleteDetail(val person: ConnectionId, val factId: FactId, val text: String) : PeopleDialog {
        override val personId: ConnectionId? get() = person
        override fun toString(): String = "PeopleDialog.DeleteDetail(personId=${person.value}, factId=${factId.value})"
    }

    data class Unlink(val person: ConnectionId, val linkId: ChannelLinkId, val channel: Channel, val handle: String) : PeopleDialog {
        override val personId: ConnectionId? get() = person
        override fun toString(): String = "PeopleDialog.Unlink(personId=${person.value}, linkId=${linkId.value})"
    }

    data class DeletePerson(
        val person: ConnectionId,
        val name: String,
        val details: Int,
        val handles: Int,
        val conversations: Int,
    ) : PeopleDialog {
        override val personId: ConnectionId? get() = person
        override fun toString(): String = "PeopleDialog.DeletePerson(personId=${person.value})"
    }
}

/**
 * A step that fills the window, started from [personId]'s page: linking a handle, merging or
 * splitting, and confirming the vault's proposal side by side. Proposals live only here, in memory.
 */
internal sealed interface PeopleFlow {
    val personId: ConnectionId

    data class LinkHandle(
        override val personId: ConnectionId,
        val platform: PlatformChoice = PlatformChoice(),
        val handle: String = "",
        val error: LinkError? = null,
    ) : PeopleFlow {
        override fun toString(): String = "PeopleFlow.LinkHandle(personId=${personId.value})"
    }

    data class ConfirmLink(
        override val personId: ConnectionId,
        val proposal: LinkProposal,
        val person: PersonSummary,
        /** The form to go back to on Cancel. */
        val form: LinkHandle,
    ) : PeopleFlow {
        override fun toString(): String = "PeopleFlow.ConfirmLink(personId=${personId.value})"
    }

    data class ChooseMerge(override val personId: ConnectionId) : PeopleFlow

    /** Typing the person's name or one of their details, filling the window. */
    data class EditText(
        override val personId: ConnectionId,
        val target: EditTarget,
        /** Personal text: what's typed so far. */
        val text: String,
    ) : PeopleFlow {
        override fun toString(): String = "PeopleFlow.EditText(personId=${personId.value})"
    }

    data class ConfirmMerge(
        override val personId: ConnectionId,
        val proposal: MergeProposal,
        /** The person who stays. */
        val keep: PersonSummary,
        /** The person whose details move to [keep] and who is then removed. */
        val remove: PersonSummary,
    ) : PeopleFlow {
        override fun toString(): String = "PeopleFlow.ConfirmMerge(personId=${personId.value})"
    }

    data class ChooseSplit(
        override val personId: ConnectionId,
        val facts: Set<FactId> = emptySet(),
        val links: Set<ChannelLinkId> = emptySet(),
        /** Personal text: the other person's name. */
        val newName: String = "",
    ) : PeopleFlow {
        override fun toString(): String = "PeopleFlow.ChooseSplit(personId=${personId.value})"
    }

    data class ConfirmSplit(
        override val personId: ConnectionId,
        val proposal: SplitProposal,
        /** The choices to go back to on Cancel. */
        val choice: ChooseSplit,
    ) : PeopleFlow {
        override fun toString(): String = "PeopleFlow.ConfirmSplit(personId=${personId.value})"
    }
}

/**
 * Where a username is: one of the listed apps, or Other with a name the owner types (a site or an
 * app that isn't listed). [channel] is the one it stands for, or null while nothing usable is chosen.
 */
internal data class PlatformChoice(
    val listed: Channel? = null,
    val other: Boolean = false,
    /** What's typed for Other: the name of an app or a site, never anything about a person. */
    val otherName: String = "",
) {
    val channel: Channel?
        get() = if (other) Platforms.channelForName(otherName) else listed

    override fun toString(): String = "PlatformChoice"
}

/** Add person: a real name, or a username in an app, or both. Typed text stays in memory only. */
internal data class AddPersonForm(
    /** Personal text. */
    val name: String = "",
    val platform: PlatformChoice = PlatformChoice(),
    /** Personal text. */
    val handle: String = "",
    val error: LinkError? = null,
) {
    override fun toString(): String = "AddPersonForm"
}

/** What an [PeopleFlow.EditText] step changes. */
internal sealed interface EditTarget {
    /** The person's real name. */
    data object Name : EditTarget

    /** A new detail of this kind. */
    data class NewDetail(val category: FactCategory) : EditTarget

    /** An existing detail: saving a change makes it the owner's own. */
    data class Detail(
        val factId: FactId,
        val category: FactCategory,
        val provenance: Provenance,
        /** Personal text: the detail before the change. */
        val original: String,
    ) : EditTarget {
        override fun toString(): String = "EditTarget.Detail(factId=${factId.value})"
    }
}

/** Why a username can't be linked or added. None of them says who else has it. */
internal enum class LinkError(@StringRes val text: Int) {
    ALREADY_HERE(R.string.people_link_error_here),
    ELSEWHERE(R.string.people_link_error_elsewhere),
    INVALID(R.string.people_link_error_invalid),
    /** Add person: the username is already someone's in X Vault. */
    TAKEN(R.string.people_link_error_taken),
    /** A username was typed, but no app or site was chosen for it. */
    NO_PLATFORM(R.string.people_link_error_no_platform),
}

/** A short message after a change. None of them names anyone. */
internal enum class Notice(@StringRes val text: Int) {
    DELETED(R.string.people_notice_deleted),
    MERGED(R.string.people_notice_merged),
    SPLIT(R.string.people_notice_split),
    LINKED(R.string.people_notice_linked),
    LINKED_ELSEWHERE(R.string.people_notice_linked_elsewhere),
    PERSON_GONE(R.string.people_notice_person_gone),
    DETAIL_GONE(R.string.people_notice_detail_gone),
    EXPIRED(R.string.people_notice_expired),
    OUTDATED(R.string.people_notice_outdated),
    ALREADY_DONE(R.string.people_notice_already_done),
    NOT_SAVED(R.string.people_notice_not_saved),
    FAILED(R.string.people_notice_failed),
    LOCKED(R.string.people_notice_locked),
}
