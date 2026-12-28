package app.parlance.feature.recording

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ProfileHandoff
import app.parlance.core.common.ProfileLine
import app.parlance.core.common.RecordedProfile
import app.parlance.core.common.StyleHandoff
import app.parlance.core.factmerge.ExistingFact
import app.parlance.core.factmerge.FactCandidate
import app.parlance.core.factmerge.FactMerger
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ChatReader
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.DailyRequestCap
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.ProfileDetail
import app.parlance.core.gateway.ProfileDetailKind
import app.parlance.core.gateway.ProfileReadOutcome
import app.parlance.core.gateway.ProfileReader
import app.parlance.core.gateway.ScreenshotReading
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.ageIn
import app.parlance.core.gateway.showUnder18
import app.parlance.core.gateway.toProfileFacts
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.FactId
import app.parlance.core.model.ListedApps
import app.parlance.core.model.Provenance
import app.parlance.core.stitch.ConversationStitcher
import app.parlance.core.stitch.ReadBatch
import app.parlance.core.stitch.ReadMessage
import app.parlance.core.stitch.StitchResult
import app.parlance.core.stitch.StitchSender
import app.parlance.core.vault.ChannelAlreadyLinkedException
import app.parlance.core.vault.ChannelLinkedElsewhereException
import app.parlance.core.vault.ConnectionVault
import app.parlance.feature.connections.Platforms
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Which part of the recording screen shows. */
internal enum class RecordingStep { PICK, FINDING_FRAMES, REVIEW, READING, CHAT_READY, CHOOSE_PERSON, NEW_PERSON, DETAILS }

/** Why something didn't work, or what it did, in words the screen picks. */
internal sealed interface RecordingNotice {
    data object TooLong : RecordingNotice
    data object TooLongForStyle : RecordingNotice
    data object NothingClear : RecordingNotice
    data object Unreadable : RecordingNotice
    data object NoPicker : RecordingNotice
    data object NoMessages : RecordingNotice
    data object NoMessagesForStyle : RecordingNotice
    data object NoDetails : RecordingNotice
    data object NothingNew : RecordingNotice
    data object Under18 : RecordingNotice
    data object VaultUnavailable : RecordingNotice
    data class Gemini(val problem: GeminiProblem) : RecordingNotice
    data class Saved(val saved: Int, val asked: Int) : RecordingNotice

    /** Someone new was added, and the pictures say nothing more about them. */
    data class Added(val name: String) : RecordingNotice {
        override fun toString(): String = "Added"
    }

    /** He said it's someone new, but their username is on this person's page already. */
    data class AlreadyInPeople(val name: String) : RecordingNotice {
        override fun toString(): String = "AlreadyInPeople"
    }
}

internal enum class DetailStatus { OFFERED, SAVING, SAVED, DISMISSED }

internal enum class DetailError { NEEDS_PLATFORM, TAKEN, FAILED }

/**
 * One detail Gemini read, waiting for the owner. [toString] leaves its text and platform out.
 *
 * @property category what it's saved as; null for a name or a username.
 * @property frames which kept frames show it, counted from 0.
 * @property replaces the saved detail it disagrees with, when only one can be right.
 */
internal data class DetailOffer(
    val id: Int,
    val kind: ProfileDetailKind,
    val category: FactCategory?,
    val text: String,
    val frames: List<Int>,
    val platform: String = "",
    val replaces: FactId? = null,
    val status: DetailStatus = DetailStatus.OFFERED,
    val error: DetailError? = null,
) {
    override fun toString(): String = "DetailOffer($id, $kind, ${text.length} characters, $status, error=$error)"
}

/** The chat read from a recording. [gapsAfter] quotes the message before each place that may miss or repeat some. */
internal class RecordedChat(
    val messages: List<CapturedMessage>,
    val gapsAfter: List<String>,
    val unsureSenders: Int,
    val person: String? = null,
) {
    override fun toString(): String = "RecordedChat(${messages.size} messages, ${gapsAfter.size} gaps)"
}

/** The person details are for. [toString] leaves the name out. */
internal data class RecordingPerson(val id: ConnectionId, val name: String) {
    override fun toString(): String = "RecordingPerson(${id.value})"
}

/** Whether the bubble's pictures are read as soon as they arrive, because he chose not to check them first. */
fun interface GoesStraightToIdeas {
    fun now(): Boolean
}

/**
 * Screen recordings (issue #118). The phone picks clear frames, the owner checks them, and only the
 * frames he leaves ticked go to Gemini, when he taps. Then a chat goes to the reply screen, or a
 * profile goes there for first messages, or details are offered for one person, each saved only when
 * he accepts it, in a request bound to that person. The pictures Parlance's bubble takes while he
 * scrolls ([LiveRecording]) come here too, already chosen, and work the same way. Everything is in
 * memory: nothing is put in saved state, written to disk or logged, and leaving the screen forgets it
 * all. Folding the phone keeps this ViewModel, so work carries on.
 */
@HiltViewModel
class RecordingViewModel @Inject constructor(
    private val recordingFrames: RecordingFrames,
    private val chatReader: ChatReader,
    private val profileReader: ProfileReader,
    private val cap: DailyRequestCap,
    private val vault: ConnectionVault,
    private val conversations: ConversationHandoff,
    private val style: StyleHandoff,
    private val gallery: GallerySaver,
    private val inbox: RecordingInbox,
    private val live: LiveRecording,
    private val profiles: ProfileHandoff,
    private val straight: GoesStraightToIdeas = GoesStraightToIdeas { false },
) : ViewModel() {

    internal var step by mutableStateOf(RecordingStep.PICK)
        private set
    internal var notice by mutableStateOf<RecordingNotice?>(null)
        private set

    /** 0 to 1 while frames are being found. */
    internal var progress by mutableStateOf(0f)
        private set

    /** Rough seconds left while frames are being found, or null until enough looks complete. */
    internal var findingSecondsLeft by mutableStateOf<Long?>(null)
        private set
    internal var frames by mutableStateOf<List<RecordedFrame>>(emptyList())
        private set
    internal var leftOut by mutableStateOf(0)
        private set
    internal var ticked by mutableStateOf<Set<Int>>(emptySet())
        private set

    /** Requests done and in all, while Gemini reads. */
    internal var reading by mutableStateOf(0 to 0)
        private set
    internal var chat by mutableStateOf<RecordedChat?>(null)
        private set
    internal var person by mutableStateOf<RecordingPerson?>(null)
        private set
    internal var people by mutableStateOf<List<RecordingPerson>>(emptyList())
        private set
    internal var details by mutableStateOf<List<DetailOffer>>(emptyList())
        private set
    internal var savingToGallery by mutableStateOf(false)
        private set

    /** Opened from a person's page, so the recording is for their profile. */
    internal var forPerson by mutableStateOf(false)
        private set

    /** Opened from Your style, so the recording is for learning how he writes. */
    internal var forStyle by mutableStateOf(false)
        private set

    /** The bubble took these pictures, so there's no recording to choose again. */
    internal var fromBubble by mutableStateOf(false)
        private set

    /** What was read is waiting for the reply screen, which should open now. */
    internal var handedOver by mutableStateOf(false)
        private set

    /** What someone new will be called: the name in the pictures, until he changes it. */
    internal var newName by mutableStateOf("")
        private set
    internal var addingPerson by mutableStateOf(false)
        private set

    /** What the pictures say about someone new, until they're added. */
    private var readAboutNew: List<ProfileDetail> = emptyList()

    /** The app or website the bubble's pictures show. */
    private var source: ChatSource? = null

    /** Going straight to ideas: nobody has said yet whether it's a chat or a profile. */
    private var unchecked = false

    /** Gemini had the two sides the wrong way round, and the owner said so. */
    private var sidesSwapped by mutableStateOf(false)

    private var opened = false
    private var job: Job? = null

    /** What Gemini already read for the frames ticked now, by request, so trying again after a problem pays only for the rest. */
    private val chatRead = HashMap<List<Int>, ChatReadOutcome.Read>()
    private val profileRead = HashMap<List<Int>, List<ProfileDetail>>()

    /** The first time the screen shows: whose page it was opened from, and any video shared in. */
    internal fun open(personId: String?, forStyle: Boolean = false) {
        if (opened) return
        opened = true
        this.forStyle = forStyle
        val id = personId?.let { runCatching { ConnectionId(it) }.getOrNull() }
        if (id != null) {
            forPerson = true
            viewModelScope.launch { person = attempt { personNamed(id) }.getOrNull() }
        }
        val shared = inbox.take()
        if (shared != null) return onPicked(shared)
        if (id == null && !forStyle) live.take()?.let(::showLive)
    }

    /** The bubble's pictures are chosen already, so he checks them straight away. */
    private fun showLive(pictures: LivePictures) {
        fromBubble = true
        source = pictures.source
        review(pictures.frames, more = 0)
        if (straight.now()) {
            unchecked = true
            onReadChat()
        }
    }

    private fun review(found: List<RecordedFrame>, more: Int) {
        frames = found
        leftOut = more
        ticked = found.indices.toSet()
        step = RecordingStep.REVIEW
    }

    /** The video he picked; null when he backed out of the picker. */
    internal fun onPicked(video: Uri?) {
        if (video == null || step != RecordingStep.PICK) return
        notice = null
        progress = 0f
        findingSecondsLeft = null
        step = RecordingStep.FINDING_FRAMES
        job = viewModelScope.launch {
            val limits = if (forStyle) FrameLimits.WHOLE_CONVERSATION else FrameLimits.USUAL
            val result = recordingFrames.from(
                video = video,
                limits = limits,
                onProgress = { progress = it },
                onSecondsLeft = { findingSecondsLeft = it },
            )
            findingSecondsLeft = null
            when (result) {
                is FramesResult.Found -> review(result.frames, result.leftOut)
                FramesResult.TooLong -> backToPick(if (forStyle) RecordingNotice.TooLongForStyle else RecordingNotice.TooLong)
                FramesResult.NothingClear -> backToPick(RecordingNotice.NothingClear)
                FramesResult.Unreadable -> backToPick(RecordingNotice.Unreadable)
            }
        }
    }

    internal fun onPickerMissing() {
        notice = RecordingNotice.NoPicker
    }

    private fun backToPick(why: RecordingNotice?) {
        findingSecondsLeft = null
        forgetFrames()
        notice = why
        step = RecordingStep.PICK
    }

    internal fun onTick(index: Int) {
        if (step != RecordingStep.REVIEW || index !in frames.indices) return
        ticked = if (index in ticked) ticked - index else ticked + index
        notice = null
        chatRead.clear()
        profileRead.clear()
    }

    internal val chatRequests: Int get() = requests(repeatLast = true).size
    internal val profileRequests: Int get() = requests(repeatLast = false).size

    /** Requests left today, from the phone's own daily limit. */
    internal val requestsLeft: Int get() = cap.status().let { maxOf(0, it.limit - it.used) }

    /** The ticked frames, by index, as requests that fit Gemini's limits. */
    private fun requests(repeatLast: Boolean): List<List<Int>> {
        val chosen = ticked.sorted()
        return requestsFor(chosen.map { frames[it].picture.bytes.size }, repeatLast).map { request -> request.map { chosen[it] } }
    }

    private fun readingOf(request: List<Int>): ScreenshotReading =
        checkNotNull(ScreenshotReading.of(request.map { listOf(frames[it].picture) })) { "The request doesn't fit." }

    /** What came of one request. */
    private sealed interface Part<out T> {
        class Read<T>(val what: T) : Part<T>

        class Failed(val problem: GeminiProblem) : Part<Nothing>
    }

    /**
     * Has Gemini read [requests], up to [AT_ONCE] together: a long chat takes several, and each can take
     * many seconds. Every answer goes into [kept], so trying again after a problem pays only for the rest.
     * After a problem nothing new is sent, but what's on its way is waited for, because it's paid for.
     */
    private suspend fun <T> readAll(
        requests: List<List<Int>>,
        kept: MutableMap<List<Int>, T>,
        read: suspend (List<Int>) -> Part<T>,
    ): GeminiProblem? = coroutineScope {
        var problem: GeminiProblem? = null
        val places = Semaphore(AT_ONCE)
        fun showProgress() {
            reading = requests.count { it in kept } to requests.size
        }
        showProgress()
        requests.filter { it !in kept }.map { request ->
            launch {
                places.withPermit {
                    if (problem != null) return@withPermit
                    val part = read(request)
                    if (part is Part.Read) {
                        kept[request] = part.what
                        showProgress()
                    } else if (part is Part.Failed) {
                        problem = problem ?: part.problem
                    }
                }
            }
        }.joinAll()
        problem
    }

    // A chat

    internal fun onReadChat() {
        val requests = requests(repeatLast = true)
        if (step != RecordingStep.REVIEW || requests.isEmpty()) return
        startReading(requests.size)
        job = viewModelScope.launch {
            val problem = readAll(requests, chatRead) { request ->
                when (val outcome = chatReader.readScreenshots(readingOf(request))) {
                    is ChatReadOutcome.Read -> Part.Read(outcome)
                    ChatReadOutcome.NothingFound -> Part.Read(ChatReadOutcome.Read(emptyList()))
                    is ChatReadOutcome.Failed -> Part.Failed(outcome.problem)
                }
            }
            if (problem != null) return@launch backToReview(RecordingNotice.Gemini(problem))
            val joined = ConversationStitcher.stitch(requests.map { toBatch(chatRead.getValue(it).messages) })
            if (joined.messages.isEmpty() && unchecked) {
                // Not a chat, so it's someone's profile.
                unchecked = false
                step = RecordingStep.REVIEW
                return@launch onWriteFirstMessages()
            }
            if (joined.messages.isEmpty()) return@launch backToReview(if (forStyle) RecordingNotice.NoMessagesForStyle else RecordingNotice.NoMessages)
            val read = toChat(joined, requests.firstNotNullOfOrNull { chatRead.getValue(it).person })
            // With nothing to point out, it opens in Reply ideas at once.
            if (!forStyle && read.gapsAfter.isEmpty() && read.unsureSenders == 0) {
                offer(read)
                forgetFrames()
                handedOver = true
            } else {
                chat = read
                step = RecordingStep.CHAT_READY
            }
        }
    }

    private fun offer(read: RecordedChat) =
        conversations.offer(CapturedConversation(read.messages, CaptureMethod.RECORDING, source = source, person = read.person))

    /** The first and last message of a request may be cut off by the screen's edge: a fuller reading of them wins. */
    private fun toBatch(messages: List<ConversationMessage>) = ReadBatch(
        messages.mapIndexed { index, message ->
            ReadMessage(
                sender = if (message.speaker == Speaker.ME) StitchSender.ME else StitchSender.THEM,
                text = message.text,
                cutTop = index == 0,
                cutBottom = index == messages.lastIndex,
            )
        },
    )

    private fun toChat(joined: StitchResult, person: String?) = RecordedChat(
        messages = joined.messages.map { message ->
            val sender = when (message.sender) {
                StitchSender.ME -> CapturedSender.ME
                StitchSender.THEM -> CapturedSender.THEM
                StitchSender.UNKNOWN -> CapturedSender.UNKNOWN
            }
            CapturedMessage(message.text, sender)
        },
        gapsAfter = joined.gaps.map { joined.messages[it - 1].text.take(MAX_QUOTE) },
        unsureSenders = joined.conflicts.size,
        person = person,
    )

    /** Hands the chat to the reply screen and forgets it here. False when there's none. */
    internal fun onUseChat(): Boolean {
        offer(chat ?: return false)
        backToPick(null)
        return true
    }

    // Your style

    /**
     * What he wrote, each message once. Scrolling up through a chat, or a place read twice, repeats
     * messages; only a short one, such as "haha", can really have been sent more than once.
     */
    internal val ownMessages: List<String>
        get() {
            val mine = if (sidesSwapped) CapturedSender.THEM else CapturedSender.ME
            val seen = HashSet<String>()
            return chat?.messages.orEmpty()
                .filter { it.sender == mine && it.text.isNotBlank() }
                .map { it.text.trim() }
                .filter { seen.add(it) || it.length <= SHORT_MESSAGE }
        }

    /** A few to check, taken from the whole chat: the sides can be mixed up in only one part of it. */
    internal val ownExamples: List<String>
        get() {
            val mine = ownMessages
            return mine.chunked(maxOf(1, (mine.size + STYLE_EXAMPLES - 1) / STYLE_EXAMPLES)).map { part -> part.maxBy { it.length } }
        }

    internal fun onSwapSides() {
        sidesSwapped = !sidesSwapped
    }

    /** Hands only his own messages to Your style and forgets the chat here. False when there are none. */
    internal fun onLearnStyle(): Boolean {
        val mine = ownMessages
        if (mine.isEmpty()) return false
        style.offer(mine)
        backToPick(null)
        return true
    }

    // A profile

    /**
     * First messages about the profile in the ticked pictures (owner request, 2026-12-27), written in
     * Reply ideas. Nobody has to be in People for it, and nothing is saved.
     */
    internal fun onWriteFirstMessages() {
        if (step != RecordingStep.REVIEW || ticked.isEmpty() || forStyle) return
        readDetails { read ->
            val facts = read.toProfileFacts()
            if (facts.isEmpty()) return@readDetails backToReview(RecordingNotice.NoDetails)
            val username = read.firstOrNull { it.kind == ProfileDetailKind.USERNAME }
            profiles.offer(
                RecordedProfile(
                    lines = facts.map { ProfileLine(it.category, it.text) },
                    personId = person?.id?.value,
                    username = username?.text,
                    platform = username?.platform ?: takenIn,
                    source = source,
                ),
            )
            forgetFrames()
            handedOver = true
        }
    }

    /** The app or website the bubble's pictures show, as People names it. */
    private val takenIn: String?
        get() {
            val from = source ?: return null
            val place = from.site?.let(Platforms::channelForName) ?: runCatching { Channel.forApp(from.app) }.getOrNull()
            return place?.let(Platforms::appName) ?: from.platform
        }

    internal fun onBuildProfile() {
        if (step != RecordingStep.REVIEW || ticked.isEmpty()) return
        notice = null
        val chosen = person
        if (chosen != null) return readProfile(chosen)
        job = viewModelScope.launch {
            val everyone = attempt { vault.connections().map { RecordingPerson(it.id, it.displayName) } }.getOrNull()
            if (everyone == null) {
                notice = RecordingNotice.VaultUnavailable
            } else {
                people = everyone.sortedBy { it.name.lowercase(Locale.ROOT) }
                step = RecordingStep.CHOOSE_PERSON
            }
        }
    }

    internal fun onChoosePerson(id: ConnectionId) {
        val chosen = people.firstOrNull { it.id == id } ?: return
        if (step != RecordingStep.CHOOSE_PERSON) return
        person = chosen
        readProfile(chosen)
    }

    /** Someone new: the pictures say what they're called, so they're read before anyone is added. */
    internal fun onSomeoneNew() {
        if (step != RecordingStep.CHOOSE_PERSON) return
        readDetails { read ->
            val owner = attempt { ownerOf(read) }.getOrNull()
            if (owner != null) {
                person = owner
                offerDetails(owner, read)
                if (step == RecordingStep.DETAILS) notice = RecordingNotice.AlreadyInPeople(owner.name)
                return@readDetails
            }
            readAboutNew = read
            val called = read.firstOrNull { it.kind == ProfileDetailKind.NAME } ?: read.firstOrNull { it.kind == ProfileDetailKind.USERNAME }
            newName = called?.text.orEmpty().take(Connection.MAX_NAME_LENGTH)
            step = RecordingStep.NEW_PERSON
        }
    }

    /** Whose page has one of these usernames already, on the same app or website. */
    private suspend fun ownerOf(read: List<ProfileDetail>): RecordingPerson? {
        for (detail in read) {
            if (detail.kind != ProfileDetailKind.USERNAME || keyOf(detail.text) == null) continue
            val channel = (detail.platform ?: takenIn)?.let(Platforms::channelForName) ?: continue
            val id = ListedApps.everyChannelOf(channel).firstNotNullOfOrNull { vault.findByChannel(it, detail.text) }
            if (id != null) return personNamed(id)
        }
        return null
    }

    internal fun onNewNameChange(name: String) {
        newName = name.take(Connection.MAX_NAME_LENGTH)
        notice = null
    }

    /** Adds them to People, then offers what the pictures say about them. */
    internal fun onAddPerson() {
        val name = newName.trim()
        if (step != RecordingStep.NEW_PERSON || name.isEmpty() || addingPerson) return
        addingPerson = true
        job = viewModelScope.launch {
            val added = attempt { vault.createConnection(name) }.getOrNull()
            addingPerson = false
            if (added == null) {
                notice = RecordingNotice.VaultUnavailable
                return@launch
            }
            val chosen = RecordingPerson(added.id, added.displayName)
            person = chosen
            offerDetails(chosen, readAboutNew, nothingMore = RecordingNotice.Added(chosen.name))
        }
    }

    private fun readProfile(chosen: RecordingPerson) = readDetails { read -> offerDetails(chosen, read) }

    private suspend fun offerDetails(chosen: RecordingPerson, read: List<ProfileDetail>, nothingMore: RecordingNotice = RecordingNotice.NothingNew) {
        val offers = attempt { offersFor(chosen.id, read) }.getOrNull() ?: return backToReview(RecordingNotice.VaultUnavailable)
        if (offers.isEmpty()) return backToReview(nothingMore)
        notice = null
        readAboutNew = emptyList()
        details = offers
        step = RecordingStep.DETAILS
    }

    /** Reads the ticked pictures as one person's profile. [use] gets each detail with the picture that shows it. */
    private fun readDetails(use: suspend (List<ProfileDetail>) -> Unit) {
        val requests = requests(repeatLast = false)
        startReading(requests.size)
        job = viewModelScope.launch {
            val problem = readAll(requests, profileRead) { request ->
                when (val outcome = profileReader.readProfile(readingOf(request))) {
                    is ProfileReadOutcome.Read -> Part.Read(outcome.details)
                    ProfileReadOutcome.NothingFound -> Part.Read(emptyList())
                    is ProfileReadOutcome.Failed -> Part.Failed(outcome.problem)
                }
            }
            if (problem != null) return@launch backToReview(RecordingNotice.Gemini(problem))
            // Each detail with the frame that shows it, rather than its place in a request.
            val read = requests.flatMap { request ->
                profileRead.getValue(request).map { it.copy(screenshot = request[it.screenshot]) }
            }
            if (read.isEmpty()) return@launch backToReview(RecordingNotice.NoDetails)
            if (read.showUnder18()) {
                profileRead.clear()
                return@launch backToReview(RecordingNotice.Under18)
            }
            use(read)
        }
    }

    /** What's new about this person, compared with their page alone. */
    private suspend fun offersFor(id: ConnectionId, read: List<ProfileDetail>): List<DetailOffer> {
        val page = vault.withConnection(id) { scope ->
            Triple(scope.connection().displayName, scope.links.all(), scope.facts.all())
        }
        val (name, links, facts) = page
        val offers = ArrayList<DetailOffer>()

        read.filter { it.kind == ProfileDetailKind.NAME && it.text.length <= Connection.MAX_NAME_LENGTH && !it.text.equals(name, ignoreCase = true) }
            .groupBy { it.text.lowercase(Locale.ROOT) }.values
            .forEach { same -> offers += offer(offers.size, same.first(), null, same.map { it.screenshot }) }

        val known = links.mapNotNull { keyOf(it.handle) }.toSet()
        read.filter { it.kind == ProfileDetailKind.USERNAME }.groupBy { keyOf(it.text) }.forEach { (key, same) ->
            if (key != null && key !in known) {
                val best = same.firstOrNull { it.platform != null } ?: same.first()
                offers += offer(offers.size, best, null, same.map { it.screenshot })
            }
        }

        // A profile's own text stays whole, so it skips the merger, which shortens long values.
        read.filter { bio -> bio.kind == ProfileDetailKind.BIO && facts.none { it.text.trim() == bio.text } }
            .groupBy { it.text }.values
            .forEach { same -> offers += offer(offers.size, same.first(), FactCategory.NOTE, same.map { it.screenshot }) }

        val apart = setOf(ProfileDetailKind.NAME, ProfileDetailKind.USERNAME, ProfileDetailKind.BIO)
        val rest = read.filter { it.kind !in apart }
        val candidates = rest.mapNotNull { detail ->
            val value = if (detail.kind == ProfileDetailKind.AGE) ageIn(detail.text)?.let(::ageNow) else detail.text
            value?.let { FactCandidate(categoryOf(detail.kind).key, it, detail.screenshot) }
        }
        val merged = FactMerger().merge(candidates, facts.map { ExistingFact(it.id.value, it.category.key, it.text, it.confirmed) })
        for (fact in merged.suggestions + merged.conflicts) {
            val category = FactCategory.fromKey(fact.category.key) ?: FactCategory.OTHER
            val kind = rest.firstOrNull { categoryOf(it.kind) == category }?.kind ?: ProfileDetailKind.AGE
            offers += DetailOffer(
                id = offers.size,
                kind = kind,
                category = category,
                text = fact.value,
                frames = fact.sourceIndices.distinct().sorted(),
                replaces = fact.conflictingIds.firstOrNull()?.let(::FactId),
            )
        }
        return offers
    }

    private fun offer(id: Int, detail: ProfileDetail, category: FactCategory?, shownIn: List<Int>) =
        DetailOffer(
            id, detail.kind, category, detail.text, shownIn.distinct().sorted(),
            platform = detail.platform ?: takenIn.takeIf { detail.kind == ProfileDetailKind.USERNAME }.orEmpty(),
        )

    private fun keyOf(handle: String): String? = runCatching { ChannelLink.keyOf(handle) }.getOrNull()

    internal fun onPlatformChange(id: Int, text: String) =
        update(id) { it.copy(platform = text.take(MAX_PLATFORM_LENGTH), error = null) }

    internal fun onDismissDetail(id: Int) = update(id) { if (it.status == DetailStatus.OFFERED) it.copy(status = DetailStatus.DISMISSED) else it }

    /**
     * He checked the detail beside its frame and accepted it: save it to the person named on the
     * screen, confirmed. The card for a username shows the person, the username and the app it's for,
     * and that tap is what confirms the vault's link proposal.
     */
    internal fun onSaveDetail(id: Int) {
        val chosen = person ?: return
        val offer = details.firstOrNull { it.id == id && it.status == DetailStatus.OFFERED } ?: return
        val channel = if (offer.kind == ProfileDetailKind.USERNAME) Platforms.channelForName(offer.platform) else null
        if (offer.kind == ProfileDetailKind.USERNAME && channel == null) {
            update(id) { it.copy(error = DetailError.NEEDS_PLATFORM) }
            return
        }
        update(id) { it.copy(status = DetailStatus.SAVING, error = null) }
        viewModelScope.launch {
            val saved = attempt {
                if (channel != null) {
                    vault.confirmLink(vault.proposeLink(chosen.id, channel, offer.text))
                } else {
                    vault.withConnection(chosen.id) { scope ->
                        val category = offer.category
                        when {
                            category == null -> scope.rename(offer.text)
                            offer.replaces != null -> scope.facts.correct(offer.replaces, offer.text)
                            else -> scope.facts.confirm(scope.facts.add(category, offer.text, Provenance.INFERRED).id)
                        }
                    }
                }
            }
            // He may have moved on to someone else, whose details have the same numbers.
            if (person?.id != chosen.id) return@launch
            update(id) {
                if (it.text != offer.text) return@update it
                when (saved.exceptionOrNull()) {
                    null -> it.copy(status = DetailStatus.SAVED)
                    is ChannelLinkedElsewhereException, is ChannelAlreadyLinkedException ->
                        it.copy(status = DetailStatus.OFFERED, error = DetailError.TAKEN)
                    else -> it.copy(status = DetailStatus.OFFERED, error = DetailError.FAILED)
                }
            }
            if (saved.isSuccess && offer.kind == ProfileDetailKind.NAME) {
                person = chosen.copy(name = offer.text)
            }
        }
    }

    private fun update(id: Int, change: (DetailOffer) -> DetailOffer) {
        details = details.map { if (it.id == id) change(it) else it }
    }

    // The gallery

    internal fun onSaveToGallery() {
        if (step != RecordingStep.REVIEW || ticked.isEmpty() || savingToGallery) return
        val chosen = ticked.sorted().map { frames[it].picture }
        savingToGallery = true
        notice = null
        viewModelScope.launch {
            val saved = gallery.save(chosen)
            savingToGallery = false
            notice = RecordingNotice.Saved(saved, chosen.size)
        }
    }

    // Moving around

    private fun startReading(requests: Int) {
        notice = null
        reading = 0 to requests
        step = RecordingStep.READING
    }

    private fun backToReview(why: RecordingNotice?) {
        notice = why
        if (!forPerson) person = null
        readAboutNew = emptyList()
        details = emptyList()
        chat = null
        sidesSwapped = false
        step = RecordingStep.REVIEW
    }

    /** Cancel, or Back: one step back. False when there's nothing left to go back to here. */
    internal fun onBack(): Boolean {
        when (step) {
            RecordingStep.PICK, RecordingStep.REVIEW -> return false
            RecordingStep.FINDING_FRAMES -> {
                job?.cancel()
                backToPick(null)
            }
            RecordingStep.READING, RecordingStep.CHAT_READY, RecordingStep.CHOOSE_PERSON, RecordingStep.NEW_PERSON,
            RecordingStep.DETAILS,
            -> {
                job?.cancel()
                backToReview(null)
            }
        }
        return true
    }

    internal fun onStartOver() {
        if (step == RecordingStep.REVIEW) backToPick(null)
    }

    override fun onCleared() {
        forgetFrames()
        person = null
        people = emptyList()
    }

    private fun forgetFrames() {
        frames = emptyList()
        ticked = emptySet()
        leftOut = 0
        chatRead.clear()
        profileRead.clear()
        chat = null
        sidesSwapped = false
        details = emptyList()
        readAboutNew = emptyList()
        newName = ""
    }

    private suspend fun personNamed(id: ConnectionId): RecordingPerson =
        vault.withConnection(id) { RecordingPerson(id, it.connection().displayName) }

    /** Vault problems become values. SQLCipher reports a missing library as a LinkageError. */
    private inline fun <T> attempt(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    } catch (failure: LinkageError) {
        Result.failure(failure)
    }

    internal companion object {
        private const val MAX_QUOTE = 60

        /** Requests on their way to Gemini at once. */
        private const val AT_ONCE = 3
        private const val SHORT_MESSAGE = 12
        private const val STYLE_EXAMPLES = 6
        private const val MAX_PLATFORM_LENGTH = 60

        /** An age goes stale, so it's saved with when it was seen. */
        fun ageNow(age: Int): String =
            "Age $age in ${LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))}"

        fun categoryOf(kind: ProfileDetailKind): FactCategory = when (kind) {
            ProfileDetailKind.BIRTHDAY -> FactCategory.BIRTHDAY
            ProfileDetailKind.BIO -> FactCategory.NOTE
            ProfileDetailKind.INTEREST -> FactCategory.INTEREST
            ProfileDetailKind.HOBBY -> FactCategory.HOBBY
            ProfileDetailKind.FAVORITE -> FactCategory.FAVORITE
            ProfileDetailKind.PREFERENCE -> FactCategory.PREFERENCE
            ProfileDetailKind.GOAL -> FactCategory.GOAL
            ProfileDetailKind.AGE, ProfileDetailKind.NAME, ProfileDetailKind.USERNAME -> FactCategory.OTHER
        }
    }
}
