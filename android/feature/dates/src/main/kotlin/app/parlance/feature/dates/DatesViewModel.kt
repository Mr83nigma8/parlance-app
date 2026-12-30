package app.parlance.feature.dates

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.dates.Check
import app.parlance.core.dates.DateIdea
import app.parlance.core.dates.DateIdeas
import app.parlance.core.dates.Preferences
import app.parlance.core.dates.Suggestion
import app.parlance.core.dates.dateCatalog
import app.parlance.core.gateway.AboutUser
import app.parlance.core.gateway.DateIdeaLimits
import app.parlance.core.gateway.DateIdeaMaker
import app.parlance.core.gateway.DateIdeaOutcome
import app.parlance.core.gateway.DateIdeaRequest
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.PersonalDateIdea
import app.parlance.core.model.ConnectionId
import app.parlance.core.vault.ConnectionVault
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal enum class DatesPage { CHOOSE, IDEAS, PLAN }
internal enum class DetailState { READY, SAVING, SAVED, FAILED }

private const val PAGE_SIZE = 3

/** Only the marks and explicitly requested Date idea details survive leaving the screen. */
@HiltViewModel
internal class DatesViewModel @Inject constructor(
    private val vault: ConnectionVault,
    private val store: IdeaStore,
    private val maker: DateIdeaMaker = DateIdeaMaker { DateIdeaOutcome.Failed(GeminiProblem.Unavailable) },
    private val aboutUser: AboutUser = AboutUser { emptyList() },
) : ViewModel() {
    var page by mutableStateOf(DatesPage.CHOOSE)
        private set
    var picking by mutableStateOf(false)
        private set
    var people by mutableStateOf<List<DatePerson>?>(null)
        private set
    var peopleFailed by mutableStateOf(false)
        private set
    var person by mutableStateOf<DatePerson?>(null)
        private set
    var sources by mutableStateOf<List<InterestSource>>(emptyList())
        private set
    var profileFailed by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var choices by mutableStateOf(Preferences())
        private set

    var marks by mutableStateOf<Marks?>(null)
        private set
    var marking by mutableStateOf(false)
        private set
    var markFailed by mutableStateOf(false)
        private set
    var list by mutableStateOf<Mark?>(null)
        private set
    var ideas by mutableStateOf<List<Suggestion>>(emptyList())
        private set
    var more by mutableStateOf(false)
        private set
    var refreshed by mutableStateOf(false)
        private set

    /** Their bio, or anything else he adds about them. Memory only. */
    var about by mutableStateOf("")
        private set
    var personal by mutableStateOf<List<PersonalDateIdea>>(emptyList())
        private set
    var thinking by mutableStateOf(false)
        private set
    var problem by mutableStateOf<GeminiProblem?>(null)
        private set

    /** Nothing about the person was there to go on. */
    var nothingKnown by mutableStateOf(false)
        private set
    private var asking: Job? = null
    private var given: List<String> = emptyList()
    private var started = false

    var plan by mutableStateOf<Suggestion?>(null)
        private set
    var checked by mutableStateOf<Set<Check>>(emptySet())
        private set
    var detail by mutableStateOf(DetailState.READY)
        private set

    private var selection: Job? = null
    private var saving: Job? = null
    private val seen = mutableSetOf<String>()
    private val ticks = mutableMapOf<String, Set<Check>>()

    init {
        loadPeople()
        choose(null)
    }

    fun loadPeople() {
        peopleFailed = false
        viewModelScope.launch {
            people = attempt { vault.datePeople() }
            peopleFailed = people == null
        }
    }

    /** Opened from a profile in Reply ideas. Once, so folding the phone keeps what he changed since. */
    fun start(from: DatesStart) {
        if (started || (people == null && !peopleFailed)) return
        started = true
        people?.firstOrNull { it.id == from.person }?.let(::choose)
        onAbout(from.about)
    }

    fun onAbout(text: String) {
        about = text.take(DateIdeaLimits.MAX_ABOUT_CHARS)
        nothingKnown = false
    }

    /**
     * Asks Gemini for dates that suit this person: their confirmed details, likes and dislikes alike, and
     * [about], with names hidden, and what he noted about himself. Asking again gives different ones. An answer for someone he has since
     * switched from is dropped.
     */
    fun askGemini(wishes: List<String>) {
        if (thinking || loading) return
        val target = person
        val pasted = about
        forgetPersonal(keepGiven = true)
        thinking = true
        page = DatesPage.IDEAS
        list = null
        asking = viewModelScope.launch {
            val known = if (target == null) KnownDetails(emptyList(), emptyList()) else attempt { vault.detailsFor(target.id) }
            ensureActive()
            if (known == null) {
                profileFailed = true
                thinking = false
                return@launch
            }
            val request = DateIdeaRequest.of(known.facts, pasted, wishes, given, known.names, attempt { aboutUser.notes() }.orEmpty())
            if (request == null) {
                nothingKnown = true
            } else {
                when (val result = maker.makeDateIdeas(request)) {
                    is DateIdeaOutcome.Failed -> problem = result.problem
                    is DateIdeaOutcome.Suggested -> {
                        ensureActive()
                        personal = result.ideas
                        given = given + result.ideas.map { it.title }
                    }
                }
            }
            thinking = false
        }
    }

    private fun forgetPersonal(keepGiven: Boolean = false) {
        asking?.cancel()
        personal = emptyList()
        thinking = false
        problem = null
        nothingKnown = false
        if (!keepGiven) given = emptyList()
    }

    fun togglePicker() {
        picking = !picking
    }

    /** Forget the previous person's interests, filters, history and plan before any suspension. */
    fun choose(target: DatePerson?) {
        if (marking || (target != null && people?.contains(target) != true)) return
        selection?.cancel()
        saving?.cancel()
        forgetPersonal()
        about = ""
        picking = false
        person = target
        sources = emptyList()
        profileFailed = false
        marks = null
        markFailed = false
        list = null
        plan = null
        checked = emptySet()
        ticks.clear()
        detail = DetailState.READY
        choices = Preferences()
        page = DatesPage.CHOOSE
        ideas = emptyList()
        loading = true
        selection = viewModelScope.launch {
            val id = target?.id
            val found = if (id == null) emptyList() else attempt { vault.interestsFor(id) }
            ensureActive()
            val saved = if (found != null) attempt { store.load(id) } else null
            ensureActive()
            sources = found.orEmpty()
            profileFailed = found == null
            marks = saved
            loading = false
            change(Preferences(shared = sources.map { it.tag }.toSet()))
        }
    }

    fun change(preferences: Preferences) {
        if (loading || page == DatesPage.PLAN) return
        if (preferences.stage != choices.stage) ticks.clear()
        page = DatesPage.CHOOSE
        choices = preferences
        seen.clear()
        list = null
        rank()
    }

    private fun rank() {
        val hidden = marks?.byTitle.orEmpty().filterValues { it != Mark.SAVED }.keys
        val skip = hidden + seen
        ideas = DateIdeas.top(choices.copy(avoid = skip), PAGE_SIZE)
        // The engine caps each kind per batch. Even a short page can have another match.
        val next = skip + ideas.map { it.idea.title }
        more = DateIdeas.top(choices.copy(avoid = next), 1).isNotEmpty()
        refreshed = seen.isNotEmpty()
    }

    fun refresh() {
        if (more) seen.addAll(ideas.map { it.idea.title }) else seen.clear()
        rank()
    }

    fun showIdeas(filter: Mark? = null) {
        page = DatesPage.IDEAS
        picking = false
        list = filter
    }

    fun back() {
        when {
            picking -> picking = false
            page == DatesPage.PLAN -> {
                saving?.cancel()
                plan = null
                page = DatesPage.IDEAS
            }
            else -> page = DatesPage.CHOOSE
        }
    }

    fun mark(idea: DateIdea, value: Mark?) {
        if (marking || marks == null || idea !in dateCatalog) return
        val id = person?.id
        marking = true
        markFailed = false
        viewModelScope.launch {
            val saved = attempt { store.set(id, idea.title, value) }
            marking = false
            markFailed = saved == null
            if (saved != null) {
                marks = saved
                rank()
            }
        }
    }

    /** A saved idea must still fit the current plan, especially the first-date restriction. */
    fun match(idea: DateIdea): Suggestion? = DateIdeas.top(choices, 1, listOf(idea)).singleOrNull()

    fun openPlan(idea: DateIdea) {
        if (loading || idea !in dateCatalog) return
        plan = match(idea) ?: return
        checked = ticks[idea.title].orEmpty()
        detail = DetailState.READY
        picking = false
        page = DatesPage.PLAN
    }

    fun tick(item: Check) {
        val current = plan ?: return
        if (item !in current.checklist) return
        checked = if (item in checked) checked - item else checked + item
        ticks[current.idea.title] = checked
    }

    /** Capture the person shown on the button. Never redirect a write or its result on a switch. */
    fun saveToPerson(id: ConnectionId) {
        val current = plan ?: return
        if (id != person?.id || profileFailed || detail == DetailState.SAVING || detail == DetailState.SAVED) return
        detail = DetailState.SAVING
        saving = viewModelScope.launch {
            val result = attempt { vault.addDateIdea(id, current.idea.title) }
            ensureActive()
            if (person?.id == id && plan === current) {
                detail = if (result == null) DetailState.FAILED else DetailState.SAVED
            }
        }
    }
}

/** Errors can carry private data. Use a fixed message and keep the rest of the screen usable. */
private suspend fun <T : Any> attempt(block: suspend () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
} catch (_: LinkageError) {
    // SQLCipher unavailable.
    null
}
