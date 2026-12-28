package app.parlance.feature.connections

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.ChannelLinkId
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.Fact
import app.parlance.core.model.FactCategory
import app.parlance.core.model.FactId
import app.parlance.core.model.ListedApps
import app.parlance.core.model.Provenance
import app.parlance.core.vault.ChannelAlreadyLinkedException
import app.parlance.core.vault.ChannelLinkedElsewhereException
import app.parlance.core.vault.ConnectionNotFoundException
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.LinkProposal
import app.parlance.core.vault.MergeProposal
import app.parlance.core.vault.NotInThisConnectionException
import app.parlance.core.vault.ProposalExpiredException
import app.parlance.core.vault.ProposalNotFoundException
import app.parlance.core.vault.ProposalOutdatedException
import app.parlance.core.vault.SplitProposal
import app.parlance.core.vault.VaultKeyUnavailableException
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The People screens' state and actions, on top of X Vault.
 *
 * Wrong-person protection: every read for a page happens in one [ConnectionVault.withConnection]
 * request bound to that person, and the page, its dialogs and its flows each name the person they
 * belong to, so the screen shows them only while that person is open. Opening someone else closes
 * them and cancels any proposal. Linking, merging and splitting happen only through the vault's
 * proposals, confirmed by the owner's tap on a screen that shows both sides.
 *
 * Privacy: [SavedStateHandle] gets the open person's ID and nothing else. Names, details,
 * searches, typed text and proposals stay in memory and go when this ViewModel is cleared, which
 * happens when People leaves the back stack. Nothing here is logged.
 */
@HiltViewModel
class PeopleViewModel @Inject constructor(
    private val vault: ConnectionVault,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    internal var list: ListState by mutableStateOf<ListState>(ListState.Loading)
        private set

    /** Personal text: what's typed in the search box. Memory only. */
    internal var query: String by mutableStateOf("")
        private set

    /** The open person. The only thing in saved state. */
    internal var selectedId: ConnectionId? by mutableStateOf<ConnectionId?>(savedState.get<String>(KEY_SELECTED)?.let(::connectionIdOrNull))
        private set

    internal var page: PageState? by mutableStateOf<PageState?>(null)
        private set

    internal var dialog: PeopleDialog? by mutableStateOf<PeopleDialog?>(null)
        private set

    internal var flow: PeopleFlow? by mutableStateOf<PeopleFlow?>(null)
        private set

    internal var notice: Notice? by mutableStateOf<Notice?>(null)
        private set

    /** Add person, while it's open. What's typed in it stays in memory only. */
    internal var adding: AddPersonForm? by mutableStateOf<AddPersonForm?>(null)
        private set

    /** A change is being made: its buttons wait until it's done. */
    internal var busy: Boolean by mutableStateOf(false)
        private set

    private var listJob: Job? = null
    private var pageJob: Job? = null

    init {
        refreshList()
        selectedId?.let { loadPage(it, showLoading = true) }
    }

    /** Everyone in the list, or those matching the search. */
    internal val visiblePeople: List<PersonRow>
        get() = (list as? ListState.Ready)?.people.orEmpty().filter { PeopleSearch.matches(it, query) }

    /** How many people there are, whatever the search. */
    internal val peopleCount: Int
        get() = (list as? ListState.Ready)?.people?.size ?: 0

    // Back

    /**
     * Whether Back closes something inside People: an open step, or the open person when only one
     * pane shows. With two panes the list and the page show together, so Back leaves People.
     */
    internal fun handlesBack(twoPanes: Boolean): Boolean =
        adding != null || flow != null || (!twoPanes && selectedId != null)

    /** Back: returns false when there's nothing to close inside People, so the caller leaves it. */
    internal fun onBack(twoPanes: Boolean): Boolean {
        val current = flow
        when {
            adding != null -> onCloseAddPerson()
            current != null -> stepBack(current)
            !twoPanes && selectedId != null -> select(null)
            else -> return false
        }
        return true
    }

    /** Cancel on a step: a confirm screen goes back to its choices, and choices close. */
    internal fun onCancelFlow() {
        flow?.let(::stepBack)
    }

    private fun stepBack(current: PeopleFlow) {
        if (busy) return
        cancelProposal(current)
        flow = when (current) {
            is PeopleFlow.ConfirmLink -> current.form
            is PeopleFlow.ConfirmMerge -> PeopleFlow.ChooseMerge(current.personId)
            is PeopleFlow.ConfirmSplit -> current.choice
            is PeopleFlow.LinkHandle, is PeopleFlow.ChooseMerge, is PeopleFlow.ChooseSplit, is PeopleFlow.EditText -> null
        }
    }

    // The list

    internal fun onQueryChange(text: String) {
        query = text.take(MAX_QUERY_LENGTH)
    }

    internal fun onSelect(id: ConnectionId) {
        if (busy || id == selectedId) return
        select(id)
    }

    internal fun onRetry() {
        list = ListState.Loading
        refreshList()
        selectedId?.let { loadPage(it, showLoading = true) }
    }

    /** The recording screen may add details to the open person: read them again on the way back. */
    private var leftToRecord = false

    internal fun onLeavingToRecord() {
        leftToRecord = true
    }

    internal fun onScreenResumed() {
        if (!leftToRecord) return
        leftToRecord = false
        refreshList()
        selectedId?.let { loadPage(it, showLoading = false) }
    }

    internal fun onDismissNotice() {
        notice = null
    }

    // Add person

    internal fun onAddPerson() {
        if (!busy) adding = AddPersonForm()
    }

    internal fun onCloseAddPerson() {
        if (!busy) adding = null
    }

    internal fun onAddNameChange(text: String) = editAdding { it.copy(name = text.take(Connection.MAX_NAME_LENGTH), error = null) }

    internal fun onAddHandleChange(text: String) = editAdding { it.copy(handle = text.take(ChannelLink.MAX_HANDLE_LENGTH), error = null) }

    internal fun onAddPlatform(channel: Channel) = editAdding { it.copy(platform = PlatformChoice(listed = channel), error = null) }

    internal fun onAddOtherPlatform() = editAdding { it.copy(platform = it.platform.copy(listed = null, other = true), error = null) }

    internal fun onAddOtherPlatformName(text: String) =
        editAdding { it.copy(platform = it.platform.copy(otherName = text.take(MAX_PLATFORM_NAME_LENGTH)), error = null) }

    private inline fun editAdding(change: (AddPersonForm) -> AddPersonForm) {
        val form = adding ?: return
        if (!busy) adding = change(form)
    }

    /**
     * Adds the person: with a real name, a username in an app, or both. A username isn't linked
     * yet: the new person's page opens on the confirm screen for it, as for any other link. A
     * username that's already someone's in X Vault is refused before anyone is added.
     */
    internal fun onConfirmAddPerson() {
        val form = adding ?: return
        if (busy) return
        val name = form.name.trim()
        val handle = form.handle.trim()
        val channel = form.platform.channel
        if (handle.isNotEmpty() && channel == null) {
            adding = form.copy(error = LinkError.NO_PLATFORM)
            return
        }
        val withHandle = channel != null && handle.isNotEmpty()
        // Without a username there's nothing to link, so where he knows them from is kept as a detail.
        val knownFrom = channel?.takeIf { !withHandle && it != Channel.SMS }?.let(ListedApps::knownFrom)
        if (!withHandle && name.isEmpty()) return
        if (withHandle && runCatching { ChannelLink.keyOf(handle) }.isFailure) {
            adding = form.copy(error = LinkError.INVALID)
            return
        }
        busy = true
        viewModelScope.launch {
            val result = attempt {
                if (withHandle && ownerOf(channel!!, handle) != null) {
                    null // Already someone's: nobody is added.
                } else {
                    val person = vault.createConnection(name.ifEmpty { handle })
                    if (knownFrom != null) {
                        vault.withConnection(person.id) { it.facts.add(FactCategory.NOTE, knownFrom, Provenance.USER_ENTERED) }
                    }
                    val proposal = if (withHandle) vault.proposeLink(person.id, channel!!, handle) else null
                    Triple(person, proposal, if (proposal != null) summaryOf(person.id) else null)
                }
            }
            busy = false
            val error = result.exceptionOrNull()
            val added = result.getOrNull()
            when {
                error != null -> {
                    adding = null
                    showFailure(error)
                    refreshList()
                }
                added == null -> {
                    adding = form.copy(error = LinkError.TAKEN)
                }
                else -> {
                    val (person, proposal, summary) = added
                    adding = null
                    query = ""
                    select(person.id)
                    if (proposal != null && summary != null) {
                        val linkForm = PeopleFlow.LinkHandle(person.id, form.platform, handle)
                        flow = PeopleFlow.ConfirmLink(person.id, proposal, summary, linkForm)
                    }
                    refreshList()
                }
            }
        }
    }

    /** Who has this username there already, also when it was saved before that place was on the list. */
    private suspend fun ownerOf(channel: Channel, handle: String): ConnectionId? =
        ListedApps.everyChannelOf(channel).firstNotNullOfOrNull { vault.findByChannel(it, handle) }

    // A person's page

    internal fun onRename() = withPage { page -> flow = PeopleFlow.EditText(page.id, EditTarget.Name, page.name) }

    internal fun onAddDetail(category: FactCategory) = withPage { page ->
        flow = PeopleFlow.EditText(page.id, EditTarget.NewDetail(category), "")
    }

    internal fun onEditDetail(factId: FactId) = withPage { page ->
        page.facts.firstOrNull { it.id == factId }?.let { fact ->
            flow = PeopleFlow.EditText(page.id, EditTarget.Detail(fact.id, fact.category, fact.provenance, fact.text), fact.text)
        }
    }

    // Typing a name or a detail

    internal fun onEditTextChange(text: String) {
        val edit = flow as? PeopleFlow.EditText ?: return
        if (busy) return
        val limit = if (edit.target == EditTarget.Name) Connection.MAX_NAME_LENGTH else Fact.MAX_TEXT_LENGTH
        flow = edit.copy(text = text.take(limit))
    }

    internal fun onSaveEdit() {
        val edit = flow as? PeopleFlow.EditText ?: return
        if (busy || edit.personId != selectedId || edit.text.isBlank()) return
        val id = edit.personId
        when (val target = edit.target) {
            EditTarget.Name -> change(block = { vault.withConnection(id) { it.rename(edit.text) } }) { flow = null }
            is EditTarget.NewDetail -> change(block = {
                vault.withConnection(id) { it.facts.add(target.category, edit.text, Provenance.USER_ENTERED) }
            }) { flow = null }
            is EditTarget.Detail -> if (edit.text.trim() == target.original.trim()) {
                // Nothing changed: a suggestion stays as it was, and Confirm is beside it.
                flow = null
            } else {
                change(block = { vault.withConnection(id) { it.facts.correct(target.factId, edit.text) } }) { flow = null }
            }
        }
    }

    internal fun onDeleteDetail(factId: FactId) = withPage { page ->
        page.facts.firstOrNull { it.id == factId }?.let { fact -> dialog = PeopleDialog.DeleteDetail(page.id, fact.id, fact.text) }
    }

    internal fun onConfirmDetail(factId: FactId) = withPage { page ->
        change(block = { vault.withConnection(page.id) { it.facts.confirm(factId) } }, onDone = {})
    }

    internal fun onUnlink(linkId: ChannelLinkId) = withPage { page ->
        page.links.firstOrNull { it.id == linkId }?.let { link ->
            dialog = PeopleDialog.Unlink(page.id, link.id, link.channel, link.handle)
        }
    }

    internal fun onDeletePerson() = withPage { page ->
        dialog = PeopleDialog.DeletePerson(page.id, page.name, page.facts.size, page.links.size, page.sessionCount)
    }

    // Dialogs

    internal fun onDismissDialog() {
        if (!busy) dialog = null
    }

    internal fun onConfirmDialog() {
        val current = dialog ?: return
        if (busy) return
        val personId = current.personId
        if (personId != null && personId != selectedId) {
            dialog = null
            return
        }
        when (current) {
            is PeopleDialog.DeleteDetail ->
                change(block = { vault.withConnection(current.person) { it.facts.delete(current.factId) } }) { dialog = null }
            is PeopleDialog.Unlink ->
                change(block = { vault.withConnection(current.person) { it.links.unlink(current.linkId) } }) { dialog = null }
            is PeopleDialog.DeletePerson ->
                change(block = { vault.deleteConnection(current.person) }) { deleted ->
                    select(null)
                    notice = if (deleted) Notice.DELETED else Notice.PERSON_GONE
                }
        }
    }

    // Linking a handle

    internal fun onStartLink() = withPage { page -> flow = PeopleFlow.LinkHandle(page.id) }

    internal fun onLinkChannel(channel: Channel) = editLink { it.copy(platform = PlatformChoice(listed = channel), error = null) }

    internal fun onLinkOtherPlatform() = editLink { it.copy(platform = it.platform.copy(listed = null, other = true), error = null) }

    internal fun onLinkOtherPlatformName(text: String) =
        editLink { it.copy(platform = it.platform.copy(otherName = text.take(MAX_PLATFORM_NAME_LENGTH)), error = null) }

    private inline fun editLink(change: (PeopleFlow.LinkHandle) -> PeopleFlow.LinkHandle) {
        val form = flow as? PeopleFlow.LinkHandle ?: return
        if (!busy) flow = change(form)
    }

    internal fun onLinkHandleChange(text: String) = editLink { it.copy(handle = text.take(ChannelLink.MAX_HANDLE_LENGTH), error = null) }

    internal fun onProposeLink() {
        val form = flow as? PeopleFlow.LinkHandle ?: return
        if (busy || form.personId != selectedId) return
        val channel = form.platform.channel
        if (channel == null) {
            flow = form.copy(error = LinkError.NO_PLATFORM)
            return
        }
        if (runCatching { ChannelLink.keyOf(form.handle) }.isFailure) {
            flow = form.copy(error = LinkError.INVALID)
            return
        }
        propose<Pair<PersonSummary, LinkProposal>>(
            started = form,
            block = {
                val owner = ownerOf(channel, form.handle)
                if (owner == form.personId) throw ChannelAlreadyLinkedException()
                if (owner != null) throw ChannelLinkedElsewhereException()
                summaryOf(form.personId) to vault.proposeLink(form.personId, channel, form.handle)
            },
            cancel = { vault.cancel(it.second) },
            onDone = { flow = PeopleFlow.ConfirmLink(form.personId, it.second, it.first, form) },
            onFailed = { linkFailed(form, it) },
        )
    }

    /** The form says why the handle can't be linked, without saying who else has it. */
    private fun linkFailed(form: PeopleFlow.LinkHandle, error: Throwable) {
        val reason = when (error) {
            is ChannelAlreadyLinkedException -> LinkError.ALREADY_HERE
            is ChannelLinkedElsewhereException -> LinkError.ELSEWHERE
            is IllegalArgumentException -> LinkError.INVALID
            else -> null
        }
        if (reason != null) flow = form.copy(error = reason) else showFailure(error)
    }

    // Merging

    internal fun onStartMerge() = withPage { page -> if (peopleCount > 1) flow = PeopleFlow.ChooseMerge(page.id) }

    internal fun onChooseMergePartner(otherId: ConnectionId) {
        val choose = flow as? PeopleFlow.ChooseMerge ?: return
        if (otherId == choose.personId) return
        proposeMerge(choose, keepId = choose.personId, removeId = otherId)
    }

    /** Keeps the other person instead: the same two people, the other way round. */
    internal fun onSwapMerge() {
        val current = flow as? PeopleFlow.ConfirmMerge ?: return
        if (busy) return
        vault.cancel(current.proposal)
        val choose = PeopleFlow.ChooseMerge(current.personId)
        flow = choose
        proposeMerge(choose, keepId = current.remove.id, removeId = current.keep.id)
    }

    private fun proposeMerge(choose: PeopleFlow.ChooseMerge, keepId: ConnectionId, removeId: ConnectionId) {
        if (busy || choose.personId != selectedId) return
        propose<Triple<PersonSummary, PersonSummary, MergeProposal>>(
            started = choose,
            // Each person is read in their own request. The proposal comes last and is refused if
            // either of them changes before the owner confirms.
            block = { Triple(summaryOf(keepId), summaryOf(removeId), vault.proposeMerge(sourceId = removeId, targetId = keepId)) },
            cancel = { vault.cancel(it.third) },
            onDone = { flow = PeopleFlow.ConfirmMerge(choose.personId, it.third, it.first, it.second) },
            onFailed = { error ->
                showFailure(error)
                refreshAfterChange()
            },
        )
    }

    // Splitting

    internal fun onStartSplit() = withPage { page ->
        if (page.facts.isNotEmpty() || page.links.isNotEmpty()) flow = PeopleFlow.ChooseSplit(page.id)
    }

    internal fun onToggleSplitFact(factId: FactId) {
        val choice = flow as? PeopleFlow.ChooseSplit ?: return
        if (!busy) flow = choice.copy(facts = choice.facts.toggled(factId))
    }

    internal fun onToggleSplitLink(linkId: ChannelLinkId) {
        val choice = flow as? PeopleFlow.ChooseSplit ?: return
        if (!busy) flow = choice.copy(links = choice.links.toggled(linkId))
    }

    internal fun onSplitNameChange(text: String) {
        val choice = flow as? PeopleFlow.ChooseSplit ?: return
        if (!busy) flow = choice.copy(newName = text.take(Connection.MAX_NAME_LENGTH))
    }

    internal fun onProposeSplit() {
        val choice = flow as? PeopleFlow.ChooseSplit ?: return
        if (busy || choice.personId != selectedId) return
        if (choice.newName.isBlank() || (choice.facts.isEmpty() && choice.links.isEmpty())) return
        propose<SplitProposal>(
            started = choice,
            block = { vault.proposeSplit(choice.personId, choice.newName, facts = choice.facts, links = choice.links) },
            cancel = { vault.cancel(it) },
            onDone = { flow = PeopleFlow.ConfirmSplit(choice.personId, it, choice) },
            onFailed = { error ->
                showFailure(error)
                refreshAfterChange()
            },
        )
    }

    // Confirming

    /** The owner's tap on a confirm screen: the only place a link, merge or split is carried out. */
    internal fun onConfirmFlow() {
        when (val current = flow) {
            is PeopleFlow.ConfirmLink -> change(block = { vault.confirmLink(current.proposal) }) {
                flow = null
                notice = Notice.LINKED
            }
            is PeopleFlow.ConfirmMerge -> change(block = { vault.confirmMerge(current.proposal) }) { kept ->
                flow = null
                notice = Notice.MERGED
                if (kept.id != selectedId) select(kept.id)
            }
            is PeopleFlow.ConfirmSplit -> change(block = { vault.confirmSplit(current.proposal) }) {
                flow = null
                notice = Notice.SPLIT
            }
            else -> Unit
        }
    }

    override fun onCleared() {
        flow?.let(::cancelProposal)
    }

    // Reading

    private fun refreshList() {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            val result = attempt { readList() }
            list = result.fold(onSuccess = { ListState.Ready(it) }, onFailure = { ListState.Problem(problemFor(it)) })
        }
    }

    private fun loadPage(id: ConnectionId, showLoading: Boolean) {
        pageJob?.cancel()
        if (showLoading || page?.id != id) page = PageState.Loading(id)
        pageJob = viewModelScope.launch {
            val result = attempt { readPage(id) }
            // An answer for someone who is no longer open is dropped.
            if (selectedId != id) return@launch
            val error = result.exceptionOrNull()
            if (error == null) {
                page = PageState.Ready(result.getOrThrow())
            } else if (error is ConnectionNotFoundException) {
                select(null)
                notice = Notice.PERSON_GONE
                refreshList()
            } else {
                page = PageState.Problem(id, problemFor(error))
            }
        }
    }

    private fun refreshAfterChange() {
        refreshList()
        selectedId?.let { loadPage(it, showLoading = false) }
    }

    /** Everyone, most recently updated first, each read in a request bound to that person alone. */
    private suspend fun readList(): List<PersonRow> =
        vault.connections().mapNotNull { person ->
            try {
                vault.withConnection(person.id) { scope ->
                    val facts = scope.facts.all()
                    val links = scope.links.all()
                    check(facts.all { it.connectionId == person.id } && links.all { it.connectionId == person.id }) {
                        "A vault request returned another Connection's data."
                    }
                    PersonRow(
                        id = person.id,
                        name = person.displayName,
                        nicknames = confirmedNicknames(facts),
                        links = links,
                        updatedAt = person.updatedAt,
                    )
                }
            } catch (gone: ConnectionNotFoundException) {
                null // Deleted while the list was being read.
            }
        }.sortedWith(compareByDescending<PersonRow> { it.updatedAt }.thenBy { it.id.value })

    private suspend fun readPage(id: ConnectionId): PersonPage = vault.withConnection(id) { scope ->
        val person = scope.connection()
        val facts = scope.facts.all()
        val links = scope.links.all()
        val sessions = scope.sessions.all()
        // The vault already binds every read to [id]; this checks it once more before anything shows.
        check(
            person.id == id && facts.all { it.connectionId == id } && links.all { it.connectionId == id } &&
                sessions.all { it.connectionId == id },
        ) { "A vault request returned another Connection's data." }
        PersonPage(id, person.displayName, person.updatedAt, facts, links, sessions.size)
    }

    private suspend fun summaryOf(id: ConnectionId): PersonSummary = vault.withConnection(id) { scope ->
        val person = scope.connection()
        val facts = scope.facts.all()
        val links = scope.links.all()
        check(person.id == id && facts.all { it.connectionId == id } && links.all { it.connectionId == id }) {
            "A vault request returned another Connection's data."
        }
        PersonSummary(id, person.displayName, confirmedNicknames(facts), links, facts.size, scope.sessions.all().size)
    }

    // Changing

    private fun select(id: ConnectionId?) {
        // A dialog or step about the person who was open closes, and its proposal is cancelled.
        dialog = null
        flow?.let(::cancelProposal)
        flow = null
        selectedId = id
        savedState[KEY_SELECTED] = id?.value
        pageJob?.cancel()
        page = null
        if (id != null) loadPage(id, showLoading = true)
    }

    /** Runs [action] with the open person's page, once it has loaded and while nothing else is being changed. */
    private inline fun withPage(action: (PersonPage) -> Unit) {
        if (busy) return
        val ready = (page as? PageState.Ready)?.page ?: return
        if (ready.id != selectedId) return
        action(ready)
    }

    /** One change to the vault: buttons wait while it runs, and the list and page reload after it. */
    private fun <T> change(block: suspend () -> T, onDone: (T) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val result = attempt { block() }
            busy = false
            result.fold(onSuccess = onDone, onFailure = ::showFailure)
            refreshAfterChange()
        }
    }

    /**
     * Asks the vault for a proposal while the step [started] is open. If the owner left that step
     * in the meantime, the proposal is cancelled instead of shown.
     */
    private fun <T> propose(
        started: PeopleFlow,
        block: suspend () -> T,
        cancel: (T) -> Unit,
        onDone: (T) -> Unit,
        onFailed: (Throwable) -> Unit,
    ) {
        busy = true
        viewModelScope.launch {
            val result = attempt { block() }
            busy = false
            if (flow != started) {
                result.getOrNull()?.let(cancel)
                return@launch
            }
            result.fold(onSuccess = onDone, onFailure = onFailed)
        }
    }

    private fun showFailure(error: Throwable) {
        dialog = null
        notice = noticeFor(error)
        if (error is ProposalExpiredException || error is ProposalOutdatedException || error is ProposalNotFoundException) {
            flow = null
        }
    }

    private fun cancelProposal(current: PeopleFlow) {
        when (current) {
            is PeopleFlow.ConfirmLink -> vault.cancel(current.proposal)
            is PeopleFlow.ConfirmMerge -> vault.cancel(current.proposal)
            is PeopleFlow.ConfirmSplit -> vault.cancel(current.proposal)
            is PeopleFlow.LinkHandle, is PeopleFlow.ChooseMerge, is PeopleFlow.ChooseSplit, is PeopleFlow.EditText -> Unit
        }
    }

    internal companion object {
        /** The saved-state key for the open person's ID: the only thing these screens save. */
        const val KEY_SELECTED = "people_open_person_id"
        const val MAX_QUERY_LENGTH = 100
        const val MAX_PLATFORM_NAME_LENGTH = 60
    }
}

private fun connectionIdOrNull(value: String): ConnectionId? = runCatching { ConnectionId(value) }.getOrNull()

private fun confirmedNicknames(facts: List<Fact>): List<String> =
    facts.filter { it.category == FactCategory.NICKNAME && it.confirmed }.map { it.text }

private fun <T> Set<T>.toggled(item: T): Set<T> = if (item in this) this - item else this + item

/**
 * Runs [block] and returns how it went, so no vault failure crashes the screens. Cancellation
 * still cancels. A LinkageError means SQLCipher's native library couldn't load: X Vault reports
 * that it can't open instead of closing the app.
 */
private inline fun <T> attempt(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    } catch (failure: LinkageError) {
        Result.failure(failure)
    }

private fun problemFor(error: Throwable): VaultProblem =
    if (error is VaultKeyUnavailableException) VaultProblem.LOCKED else VaultProblem.UNAVAILABLE

private fun noticeFor(error: Throwable): Notice = when (error) {
    is VaultKeyUnavailableException -> Notice.LOCKED
    is ConnectionNotFoundException -> Notice.PERSON_GONE
    is NotInThisConnectionException -> Notice.DETAIL_GONE
    is ProposalExpiredException -> Notice.EXPIRED
    is ProposalOutdatedException -> Notice.OUTDATED
    is ProposalNotFoundException -> Notice.ALREADY_DONE
    is ChannelLinkedElsewhereException -> Notice.LINKED_ELSEWHERE
    is IllegalArgumentException -> Notice.NOT_SAVED
    else -> Notice.FAILED
}
