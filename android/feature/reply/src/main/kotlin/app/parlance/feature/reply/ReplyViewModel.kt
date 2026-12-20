package app.parlance.feature.reply

import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.common.ChatAreaFrames
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.MyUsernames
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.common.Usernames
import app.parlance.core.gateway.ChatLine
import app.parlance.core.gateway.ChatReadLimits
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ChatReader
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.PreparedSortRequest
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.ReplyRequestBuilder
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.gateway.ScreenshotReading
import app.parlance.core.gateway.SenderSortOutcome
import app.parlance.core.gateway.SenderSortRequestBuilder
import app.parlance.core.gateway.Speaker
import app.parlance.feature.keyboard.KeyboardReadiness
import app.parlance.feature.keyboard.KeyboardSetup
import app.parlance.feature.keyboard.readiness
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the screen is busy with. Only one thing at a time, so nothing is sent twice. */
enum class ChatWork {
    /** Reading the picked pictures into memory and downscaling them, on the phone. */
    PREPARING_SCREENSHOTS,

    /** Gemini is reading the screenshots. */
    READING_SCREENSHOTS,

    /** Gemini is working out who sent each message of pasted text. */
    SORTING_SENDERS,

    /** Gemini is writing reply ideas. */
    GETTING_IDEAS,
}

/** Why reading the chat gave nothing, shown beside the chat rather than with the reply ideas. */
sealed interface ChatNotice {
    data class Failed(val problem: GeminiProblem) : ChatNotice

    /** Gemini found no chat messages in the screenshots. */
    data object NothingFound : ChatNotice
}

/** A username found in a chat read from the screen (issue #61), and who it is: null until the owner says. [toString] leaves the name out. */
data class NameChip(val name: String, val role: Speaker?) {
    override fun toString(): String = "NameChip(role=$role)"
}

/** What became of the owner's username after That's me (issue #61). */
sealed interface UsernameNote {
    /** Saved, encrypted, as his username on [platform]. [toString] leaves the platform out. */
    data class Saved(val platform: String) : UsernameNote {
        override fun toString(): String = "Saved"
    }

    /** It couldn't be saved: he can add it in Settings. */
    data object NotSaved : UsernameNote
}

/** Pictures that weren't added: [unreadable] couldn't be opened, [overLimit] didn't fit one reading. */
data class PickNote(val unreadable: Int, val overLimit: Int, val pickerMissing: Boolean = false)

/** What the reply screen shows. [toString] leaves the conversation, the pictures and the suggestions out. */
data class ReplyUiState(
    val conversationText: String,
    val namesText: String,
    /** Every message as a bubble: the chat read from the screen or screenshots, then the text field's lines. */
    val messages: List<ChatBubble>,
    val leftOutMessages: Int,
    val goal: ReplyGoal,
    val tone: ReplyTone,
    val canAsk: Boolean,
    val isLoading: Boolean,
    val outcome: ReplyOutcome?,
    val copiedIndex: Int?,
    val savedForKeyboardIndex: Int?,
    val keyboardReadiness: KeyboardReadiness,
    /** Where the senders came from, when Parlance or Gemini guessed them; null when the owner typed them. */
    val origin: ChatOrigin? = null,
    val work: ChatWork? = null,
    /** Some messages have no sender yet: Gemini can work them out. */
    val needsSorting: Boolean = false,
    val chatNotice: ChatNotice? = null,
    /** Thumbnails of the picked screenshots, in order. */
    val screenshots: List<ImageBitmap> = emptyList(),
    /** Gemini has read the screenshots as they are now. */
    val screenshotsRead: Boolean = false,
    val pickNote: PickNote? = null,
    /** A message can be removed now: not while Gemini is reading the chat or working out its senders. */
    val canRemoveMessages: Boolean = true,
    /** The removal that Undo would reverse, by number, or null when there's nothing to undo. */
    val undoableRemoval: Int? = null,
    /** Usernames found in the chat read from the screen, with who each is (issue #61). */
    val names: List<NameChip> = emptyList(),
    val usernameNote: UsernameNote? = null,
    /** The chat was read from another app's screen, so its chat area can be adjusted (issue #61). */
    val canAdjustChatArea: Boolean = false,
) {
    val canClear: Boolean
        get() = conversationText.isNotEmpty() || namesText.isNotEmpty() || messages.isNotEmpty() ||
            screenshots.isNotEmpty() || outcome != null || work != null || chatNotice != null || pickNote != null

    /** No request is running, so another may start. */
    val canSend: Boolean get() = work == null

    override fun toString(): String =
        "ReplyUiState(${messages.size} messages, ${screenshots.size} screenshots, ${names.size} names, goal=$goal, " +
            "tone=$tone, work=$work, outcome=$outcome)"
}

/**
 * The reply screen's state. Everything here lives in memory only: it's never put in saved state,
 * written to disk or logged. Leaving the screen clears this ViewModel (it's scoped to the screen's
 * back-stack entry), and [onCleared] drops the conversation and the screenshots with it.
 *
 * The conversation is the chat read from the screen (the bubble) or from screenshots, then the
 * lines of the text field. Nobody has to type "Me:" or "Them:" (owner decision, 2026-12-18):
 * Gemini reads screenshots with their senders, and works out who sent each unlabelled line, but
 * only when the owner taps. Lines labelled by hand keep their labels. Every sender is fixed with a
 * tap, and reply ideas use the fixed conversation.
 *
 * A chat read from a website's screen (issue #61) can hold usernames: they're shown as chips, That's
 * me or That's them labels every message under one, and That's me saves it, encrypted, as the
 * owner's username there, so next time his messages are labelled by themselves. Working out senders
 * also drops lines the page put there, such as banners and menus.
 */
@HiltViewModel
class ReplyViewModel @Inject constructor(
    private val repository: ReplyRepository,
    private val chatReader: ChatReader,
    private val keyboardHandoff: ReplyHandoff,
    sharedConversations: SharedConversationInbox,
    capturedConversations: ConversationHandoff,
    private val keyboardSetup: KeyboardSetup,
    private val screenshotPreparer: ScreenshotPreparer,
    private val myUsernames: MyUsernames,
    private val chatAreas: ChatAreaFrames,
) : ViewModel() {

    /** The chat read from the screen or from screenshots. */
    private var readChat by mutableStateOf<List<ChatBubble>>(emptyList())
    private var origin by mutableStateOf<ChatOrigin?>(null)
    private var conversationText by mutableStateOf("")

    /**
     * Senders decided for unlabelled lines of the text field, by Gemini or a tap, by line number.
     * Each keeps its line's text, so a line that's since been edited is undecided again.
     */
    private var decidedLines by mutableStateOf<Map<Int, ChatBubble>>(emptyMap())
    private var linesSortedByGemini by mutableStateOf(false)

    private var screenshots by mutableStateOf<List<PreparedScreenshot>>(emptyList())
    private var screenshotsRead by mutableStateOf(false)
    private var pickNote by mutableStateOf<PickNote?>(null)
    private var chatNotice by mutableStateOf<ChatNotice?>(null)

    private var namesText by mutableStateOf("")
    private var goal by mutableStateOf(DEFAULT_GOAL)
    private var tone by mutableStateOf(DEFAULT_TONE)
    private var work by mutableStateOf<ChatWork?>(null)

    /** Senders are being worked out on the way to reply ideas, after Get reply ideas was tapped. */
    private var sortingForIdeas by mutableStateOf(false)
    private var outcome by mutableStateOf<ReplyOutcome?>(null)
    private var copiedIndex by mutableStateOf<Int?>(null)
    private var savedForKeyboardIndex by mutableStateOf<Int?>(null)
    private var keyboardReadiness by mutableStateOf(keyboardSetup.readiness())
    private var job: Job? = null

    /** The chat just before the last removal, while Undo can still bring it back (issue #57). */
    private var beforeRemoval by mutableStateOf<BeforeRemoval?>(null)
    private var removals = 0

    /** The app or website the chat was read from (issue #61). */
    private var chatSource by mutableStateOf<ChatSource?>(null)

    /** Usernames found in the chat, as it writes them, in order. */
    private var chatNames by mutableStateOf<List<String>>(emptyList())

    /** Who each username is, by [Usernames.key]: marked with a tap, known from Settings, or worked out. */
    private var nameRoles by mutableStateOf<Map<String, Speaker>>(emptyMap())

    /** Usernames the owner marked, or that Settings knows as his, by [Usernames.key]; the rest are guesses. */
    private var settledNames by mutableStateOf<Set<String>>(emptySet())

    /** The owner's usernames from Settings, once read. */
    private var ownUsernames by mutableStateOf<List<OwnUsername>>(emptyList())

    /** Usernames saved as the owner's from this chat, by [Usernames.key], so That's them can take one back. */
    private var savedHere by mutableStateOf<Set<String>>(emptySet())
    private var usernameNote by mutableStateOf<UsernameNote?>(null)

    private val parsed by derivedStateOf { ConversationParser.parse(conversationText) }

    /** The text field's lines with their senders: labels first, then decisions, else not known yet. */
    private val typedLines by derivedStateOf {
        val text = parsed
        text.lines.mapIndexed { index, line ->
            val decided = decidedLines[index]?.takeIf { it.text == line.text }?.speaker
            when {
                line.speaker != null -> line
                decided != null -> line.copy(speaker = decided)
                // Above the first label: the other person's, as before (issue #20).
                text.labelled -> line.copy(speaker = Speaker.THEM)
                else -> line
            }
        }
    }

    private val messages by derivedStateOf { readChat + typedLines }

    private val names by derivedStateOf { namesText.split(',') }

    /** Names hidden from Gemini: those typed in Names to hide, and the usernames found in the chat. */
    private val hiddenNames by derivedStateOf { names + chatNames }

    /**
     * The request that works out the missing senders, or null when every sender a reply needs is known.
     * Lines read from the screen may turn out not to be messages; the owner's usernames are hidden as his.
     */
    private val sortRequest by derivedStateOf {
        SenderSortRequestBuilder.build(
            lines = readChat.map { ChatLine(it.speaker, it.text, author = it.author, fromScreen = true) } +
                typedLines.map { ChatLine(it.speaker, it.text) },
            names = hiddenNames,
            ownNames = ownUsernames.map { it.username },
        )
    }

    /** Messages with a sender, as a reply request. Any without one are older than a reply uses. */
    private val request by derivedStateOf {
        ReplyRequestBuilder.build(
            messages = messages.mapNotNull { message -> message.speaker?.let { ConversationMessage(it, message.text) } },
            goal = goal,
            tone = tone,
            names = hiddenNames,
        )
    }

    /** Everything the screen shows, recomputed when any part of it changes. */
    val state: ReplyUiState by derivedStateOf {
        ReplyUiState(
            conversationText = conversationText,
            namesText = namesText,
            messages = messages,
            leftOutMessages = request?.leftOutMessages ?: 0,
            goal = goal,
            tone = tone,
            canAsk = (request != null || sortRequest != null) && work == null,
            isLoading = work == ChatWork.GETTING_IDEAS || (work == ChatWork.SORTING_SENDERS && sortingForIdeas),
            outcome = outcome,
            copiedIndex = copiedIndex,
            savedForKeyboardIndex = savedForKeyboardIndex,
            keyboardReadiness = keyboardReadiness,
            origin = origin ?: ChatOrigin.SORTED_TEXT.takeIf { linesSortedByGemini && decidedLines.isNotEmpty() },
            work = work,
            needsSorting = sortRequest != null,
            chatNotice = chatNotice,
            screenshots = screenshots.map { it.thumbnail },
            screenshotsRead = screenshotsRead,
            pickNote = pickNote,
            canRemoveMessages = canRemoveMessages,
            undoableRemoval = beforeRemoval?.id,
            names = chatNames.map { NameChip(it, nameRoles[Usernames.key(it)]) },
            usernameNote = usernameNote,
            canAdjustChatArea = chatSource != null && (origin == ChatOrigin.SCREEN_READING || origin == ChatOrigin.ASSIST_SCREENSHOT),
        )
    }

    /** Not while Gemini reads the chat or works out its senders: its answer is matched to the messages it got. */
    private val canRemoveMessages: Boolean
        get() = work != ChatWork.READING_SCREENSHOTS && work != ChatWork.SORTING_SENDERS

    // Below every property, because taking shared screenshots starts reading them at once.
    init {
        // Every hand-off is emptied, so no conversation lingers. What was shared wins: it's what
        // opened the screen, while a reading could only be one the screen never picked up.
        val shared = sharedConversations.take()
        val sharedScreenshots = sharedConversations.takeScreenshots()
        val captured = capturedConversations.take()
        when {
            shared != null -> conversationText = shared
            // Screenshots shared from another app (issue #57) are read into memory now, exactly as
            // if they'd been picked with Add screenshots, and nothing is sent until Read is tapped.
            sharedScreenshots.isNotEmpty() -> addScreenshots(sharedScreenshots)
            captured != null -> {
                // Usernames on lines of their own leave the chat and name the messages below them (issue #61).
                val found = captured.names.filter { it.isNotBlank() }
                readChat = ChatNames.attribute(ConversationParser.fromCapture(captured.messages), found).takeLast(MAX_MESSAGES)
                chatNames = ChatNames.inUse(found, readChat)
                chatSource = captured.source
                origin = captured.method.toOrigin()
                loadOwnUsernames()
            }
        }
    }

    fun onConversationChange(text: String) {
        if (text != conversationText) settleRemoval()
        conversationText = text
        if (text.isBlank()) {
            decidedLines = emptyMap()
            linesSortedByGemini = false
        }
    }

    /** Names to hide from Gemini, separated by commas. Kept in memory only, like the conversation. */
    fun onNamesChange(text: String) {
        namesText = text
    }

    /** Adds pasted text below what's already there. */
    fun onPaste(text: String) {
        settleRemoval()
        conversationText = if (conversationText.isBlank()) text else conversationText.trimEnd() + "\n" + text
    }

    /** Switches who sent message [index]. A message nobody knew the sender of becomes the owner's. */
    fun onSwitchSpeaker(index: Int) {
        settleRemoval()
        val read = readChat
        if (index in read.indices) {
            readChat = read.mapIndexed { i, message -> if (i == index) message.switched() else message }
            return
        }
        val line = index - read.size
        val lines = typedLines
        if (line !in lines.indices) return
        if (parsed.labelled) {
            // Labelled by hand: the labels are rewritten, so the text says the same as the bubbles.
            conversationText = ConversationParser.labelled(lines.mapIndexed { i, it -> if (i == line) it.switched() else it })
            decidedLines = emptyMap()
        } else {
            decidedLines = decidedLines + (line to lines[line].switched())
        }
    }

    /** Swaps Me and Them on every message whose sender is known: one tap when every guess is the wrong way round. */
    fun onSwapSpeakers() {
        settleRemoval()
        readChat = readChat.map { it.switched() }
        nameRoles = nameRoles.mapValues { (_, speaker) -> speaker.other }
        if (parsed.labelled) {
            conversationText = ConversationParser.labelled(typedLines.map { it.switched() })
            decidedLines = emptyMap()
        } else {
            decidedLines = decidedLines.mapValues { (_, line) -> line.switched() }
        }
    }

    /**
     * Removes message [index], such as a stray line that isn't part of the chat, so neither reply
     * ideas nor working out senders use it (issue #57). A line of the text field leaves the text
     * too, so the text and the bubbles agree. [onUndoRemoval] brings it back until the chat changes
     * in any other way or Gemini is asked something.
     */
    fun onRemoveMessage(index: Int) {
        if (!canRemoveMessages) return
        val read = readChat
        val text = conversationText
        val decided = decidedLines
        val before = BeforeRemoval(removals + 1, read, text, decided, linesSortedByGemini)
        if (index in read.indices) {
            readChat = read.filterIndexed { i, _ -> i != index }
        } else {
            val line = index - read.size
            val lines = typedLines
            if (line !in lines.indices) return
            if (parsed.labelled) {
                // Labelled by hand: the labels are rewritten, so every other line keeps its sender.
                conversationText = ConversationParser.labelled(lines.filterIndexed { i, _ -> i != line })
                decidedLines = emptyMap()
            } else {
                conversationText = ConversationParser.withoutLine(text, line)
                // Decisions follow their lines, which move up by one below the removed line.
                decidedLines = decided.filterKeys { it != line }.mapKeys { (key, _) -> if (key > line) key - 1 else key }
            }
        }
        removals = before.id
        beforeRemoval = before
    }

    /** Puts back the message removed last, where it was, with every sender as it was. */
    fun onUndoRemoval() {
        val before = beforeRemoval ?: return
        readChat = before.readChat
        conversationText = before.conversationText
        decidedLines = before.decidedLines
        linesSortedByGemini = before.linesSortedByGemini
        beforeRemoval = null
    }

    /** The offer to undo removal [id] went away untapped: the removal stays, and the removed text is forgotten. */
    fun onRemovalSettled(id: Int) {
        if (beforeRemoval?.id == id) beforeRemoval = null
    }

    /** The chat changes in another way, or goes to Gemini: the last removal can't be undone any more. */
    private fun settleRemoval() {
        beforeRemoval = null
    }

    /**
     * That's me or That's them on found username [index] (issue #61): every message under it gets that
     * sender. That's me also saves it, encrypted, as the owner's username on this app or website;
     * That's them takes back one saved from this chat by mistake. With his username known and one
     * other name left, that one is the other person's.
     */
    fun onMarkName(index: Int, speaker: Speaker) {
        val name = chatNames.getOrNull(index) ?: return
        settleRemoval()
        settledNames = settledNames + Usernames.key(name)
        mark(name, speaker)
        if (speaker == Speaker.ME) {
            rememberAsMine(name)
        } else if (Usernames.key(name) in savedHere) {
            forgetAsMine(name)
        }
        inferTheOtherPerson()
    }

    /**
     * Adjust chat area (issue #61): shows the chat-area frame over the app this chat was read from.
     * True once it shows, and the screen then closes so the app is under the frame.
     */
    fun onAdjustChatArea(): Boolean {
        val source = chatSource ?: return false
        return chatAreas.adjust(source)
    }

    private fun mark(name: String, speaker: Speaker) {
        nameRoles = nameRoles + (Usernames.key(name) to speaker)
        readChat = readChat.map { if (Usernames.same(it.author, name)) it.copy(speaker = speaker) else it }
    }

    /**
     * One username left that nobody has settled is worked out, as a guess a tap fixes: the other
     * person's when the owner's own is among the rest; with just two names, the opposite of the other.
     */
    private fun inferTheOtherPerson() {
        val open = chatNames.filter { Usernames.key(it) !in settledNames }
        if (open.size != 1) return
        val settled = chatNames.filter { Usernames.key(it) in settledNames }
        val role = when {
            settled.any { nameRoles[Usernames.key(it)] == Speaker.ME } -> Speaker.THEM
            settled.size == 1 && nameRoles[Usernames.key(settled.single())] == Speaker.THEM -> Speaker.ME
            else -> return
        }
        mark(open.single(), role)
    }

    /** Reads the owner's usernames from Settings, then labels his messages with them. */
    private fun loadOwnUsernames() {
        if (readChat.isEmpty()) return
        viewModelScope.launch {
            val loaded = try {
                myUsernames.load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (unreadable: Exception) {
                null
            }
            ownUsernames = loaded.orEmpty()
            applyOwnUsernames()
        }
    }

    /**
     * The owner's usernames label his messages: a line that's only one of them names the messages below
     * it, even when the reading didn't spot it as a name, and his names are marked as his.
     */
    private fun applyOwnUsernames() {
        val mine = ownUsernames.map { it.username }
        if (mine.isEmpty() || readChat.isEmpty()) return
        val unseen = mine.mapNotNull { own ->
            readChat.firstOrNull { Usernames.same(it.text, own) }?.text?.trim()
                ?.takeIf { written -> chatNames.none { Usernames.same(it, written) } }
        }
        if (unseen.isNotEmpty()) {
            readChat = ChatNames.attribute(readChat, unseen)
            chatNames = ChatNames.inUse(chatNames + unseen, readChat)
        }
        for (name in chatNames) {
            val key = Usernames.key(name)
            if (key !in settledNames && mine.any { Usernames.same(it, name) }) {
                settledNames = settledNames + key
                mark(name, Speaker.ME)
            }
        }
        inferTheOtherPerson()
    }

    /** Saves [name] as the owner's username where this chat was read, unless it's saved already. */
    private fun rememberAsMine(name: String) {
        val platform = chatSource?.platform ?: return
        if (ownUsernames.any { Usernames.same(it.username, name) }) return
        val username = OwnUsername(platform, name.trim())
        viewModelScope.launch {
            val saved = try {
                val stored = myUsernames.load()
                // Saved ones that can't be read are never written over.
                stored != null && myUsernames.save(stored + username)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                false
            }
            if (saved) {
                ownUsernames = ownUsernames + username
                savedHere = savedHere + Usernames.key(name)
                usernameNote = UsernameNote.Saved(platform)
            } else {
                usernameNote = UsernameNote.NotSaved
            }
        }
    }

    /** Takes back [name], saved as the owner's from this chat a moment ago. */
    private fun forgetAsMine(name: String) {
        val platform = chatSource?.platform ?: return
        val isIt = { entry: OwnUsername -> entry.platform == platform && Usernames.same(entry.username, name) }
        savedHere = savedHere - Usernames.key(name)
        ownUsernames = ownUsernames.filterNot(isIt)
        usernameNote = null
        viewModelScope.launch {
            try {
                val stored = myUsernames.load() ?: return@launch
                myUsernames.save(stored.filterNot(isIt))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                // It stays saved; Settings can remove it.
            }
        }
    }

    /** Asks Gemini who sent each message that has no sender yet. Sends the text only, and counts toward the daily cap. */
    fun onSortSenders() {
        val sorting = sortRequest ?: return
        if (work != null) return
        settleRemoval()
        chatNotice = null
        work = ChatWork.SORTING_SENDERS
        job = viewModelScope.launch {
            sort(sorting)?.let { chatNotice = ChatNotice.Failed(it) }
            work = null
        }
    }

    /** Works out the missing senders and keeps them. The problem when it didn't work, or null. */
    private suspend fun sort(sorting: PreparedSortRequest): GeminiProblem? {
        return when (val result = chatReader.sortSenders(sorting)) {
            is SenderSortOutcome.Failed -> result.problem
            is SenderSortOutcome.Sorted -> {
                val read = readChat
                val firstLine = read.size
                val lines = typedLines
                val decided = decidedLines.toMutableMap()
                val readSpeakers = HashMap<Int, Speaker>()
                val notMessages = HashSet<Int>()
                val nameLines = ArrayList<String>()
                result.speakers.forEachIndexed { offset, speaker ->
                    val sent = sorting.lines[offset]
                    if (sent.speaker != null) return@forEachIndexed
                    val index = sorting.firstIndex + offset
                    if (index < firstLine) {
                        // A line read from the screen (issue #61), still waiting and holding the text Gemini saw.
                        val bubble = read.getOrNull(index)
                        if (bubble == null || bubble.speaker != null || bubble.text != sent.text) return@forEachIndexed
                        when {
                            offset in result.names -> nameLines += bubble.text.trim()
                            speaker == null -> notMessages += index
                            else -> readSpeakers[index] = speaker
                        }
                        return@forEachIndexed
                    }
                    val line = index - firstLine
                    // Only lines still waiting, and still holding the text Gemini saw.
                    if (speaker != null && lines.getOrNull(line)?.let { it.speaker == null && it.text == sent.text } == true) {
                        decided[line] = ChatBubble(speaker, sent.text)
                    }
                }
                decidedLines = decided
                linesSortedByGemini = true
                if (readSpeakers.isNotEmpty() || notMessages.isNotEmpty() || nameLines.isNotEmpty()) {
                    // The page's own text leaves the chat; a username names the messages below it.
                    readChat = read.mapIndexedNotNull { index, bubble ->
                        if (index in notMessages) null else readSpeakers[index]?.let { bubble.copy(speaker = it) } ?: bubble
                    }
                    val newNames = nameLines.distinctBy { Usernames.key(it) }.filter { line -> chatNames.none { Usernames.same(it, line) } }
                    if (newNames.isNotEmpty()) {
                        readChat = ChatNames.attribute(readChat, newNames)
                        chatNames = ChatNames.inUse(chatNames + newNames, readChat)
                        applyOwnUsernames()
                    }
                }
                null
            }
        }
    }

    /** Pictures picked in Android's photo picker: read into memory and downscaled, never saved. Nothing is sent yet. */
    fun onScreenshotsPicked(uris: List<Uri>) {
        addScreenshots(uris)
    }

    /**
     * Reads pictures into memory, picked or shared from another app, and downscales them, in order,
     * up to [ChatReadLimits.MAX_SCREENSHOTS] in all. Nothing is saved, and nothing is sent yet. The
     * addresses are forgotten once read.
     */
    private fun addScreenshots(uris: List<Uri>) {
        if (uris.isEmpty() || work != null) return
        pickNote = null
        chatNotice = null
        work = ChatWork.PREPARING_SCREENSHOTS
        job = viewModelScope.launch {
            val added = ArrayList<PreparedScreenshot>()
            var bytes = screenshots.sumOf { it.byteCount.toLong() }
            var unreadable = 0
            var overLimit = 0
            for ((position, uri) in uris.withIndex()) {
                if (screenshots.size + added.size >= ChatReadLimits.MAX_SCREENSHOTS) {
                    overLimit = uris.size - position
                    break
                }
                val prepared = screenshotPreparer.prepare(uri)
                when {
                    prepared == null || prepared.pictures.isEmpty() -> unreadable++
                    bytes + prepared.byteCount > ChatReadLimits.MAX_PICTURE_BYTES -> {
                        overLimit = uris.size - position
                        break
                    }
                    else -> {
                        added += prepared
                        bytes += prepared.byteCount
                    }
                }
            }
            if (added.isNotEmpty()) {
                screenshots = screenshots + added
                screenshotsRead = false
            }
            pickNote = PickNote(unreadable, overLimit).takeIf { unreadable > 0 || overLimit > 0 }
            work = null
        }
    }

    /** Android has no photo picker to open. */
    fun onPickerMissing() {
        pickNote = PickNote(unreadable = 0, overLimit = 0, pickerMissing = true)
    }

    /** Leaves screenshot [index] out. It's forgotten at once. */
    fun onRemoveScreenshot(index: Int) {
        if (index !in screenshots.indices || work == ChatWork.PREPARING_SCREENSHOTS || work == ChatWork.READING_SCREENSHOTS) return
        screenshots = screenshots.filterIndexed { i, _ -> i != index }
        screenshotsRead = false
        pickNote = null
    }

    /**
     * Sends every picked screenshot to Gemini in one request, which counts toward the daily cap.
     * The messages it reads replace any chat read before; the text field's lines stay below them.
     */
    fun onReadScreenshots() {
        if (work != null) return
        val reading = ScreenshotReading.of(screenshots.map { it.pictures }) ?: return
        settleRemoval()
        chatNotice = null
        work = ChatWork.READING_SCREENSHOTS
        job = viewModelScope.launch {
            when (val result = chatReader.readScreenshots(reading)) {
                is ChatReadOutcome.Read -> {
                    readChat = result.messages.map { ChatBubble(it.speaker, it.text) }.takeLast(MAX_MESSAGES)
                    // Usernames found on the screen belonged to the chat this reading replaces.
                    chatNames = emptyList()
                    nameRoles = emptyMap()
                    settledNames = emptySet()
                    origin = ChatOrigin.SCREENSHOTS
                    screenshotsRead = true
                    // Ideas for the chat read before don't fit this one.
                    outcome = null
                    copiedIndex = null
                    savedForKeyboardIndex = null
                }
                ChatReadOutcome.NothingFound -> chatNotice = ChatNotice.NothingFound
                is ChatReadOutcome.Failed -> chatNotice = ChatNotice.Failed(result.problem)
            }
            work = null
        }
    }

    fun onGoalChange(goal: ReplyGoal) {
        this.goal = goal
    }

    fun onToneChange(tone: ReplyTone) {
        this.tone = tone
    }

    /**
     * Asks for reply ideas with the conversation as it's shown, senders fixed by taps included. If
     * some senders aren't known yet, Gemini works them out first (one more request), so one tap is
     * enough.
     */
    fun onGetReplies() {
        if (work != null) return
        val sorting = sortRequest
        if (sorting == null && request == null) return
        settleRemoval()
        outcome = null
        copiedIndex = null
        savedForKeyboardIndex = null
        chatNotice = null
        sortingForIdeas = sorting != null
        work = if (sorting != null) ChatWork.SORTING_SENDERS else ChatWork.GETTING_IDEAS
        job = viewModelScope.launch {
            if (sorting != null) {
                val problem = sort(sorting)
                sortingForIdeas = false
                if (problem != null) {
                    outcome = problem.toReplyOutcome()
                    work = null
                    return@launch
                }
            }
            val prepared = request
            if (prepared == null) {
                work = null
                return@launch
            }
            work = ChatWork.GETTING_IDEAS
            outcome = repository.suggestReplies(prepared)
            work = null
        }
    }

    fun onCopied(index: Int) {
        copiedIndex = index
    }

    /**
     * Keeps the chosen suggestion for Parlance Keyboard, in memory for 10 minutes (see
     * [ReplyHandoff]), and checks whether the keyboard is ready, so the screen says what to do next.
     */
    fun onUseWithKeyboard(index: Int) {
        val suggestion = (outcome as? ReplyOutcome.Suggestions)?.suggestions?.getOrNull(index) ?: return
        keyboardHandoff.offer(suggestion.text)
        savedForKeyboardIndex = index
        keyboardReadiness = keyboardSetup.readiness()
    }

    /**
     * The screen is showing again, perhaps after the owner turned on Parlance Keyboard or chose a
     * main keyboard in Settings: check again.
     */
    fun onScreenResumed() {
        keyboardReadiness = keyboardSetup.readiness()
    }

    /** Forgets the conversation, the screenshots, the names, the suggestions and any reply waiting for the keyboard. */
    fun onClear() {
        job?.cancel()
        job = null
        work = null
        sortingForIdeas = false
        forgetConversation()
        copiedIndex = null
        savedForKeyboardIndex = null
        keyboardHandoff.clear()
    }

    override fun onCleared() {
        // The person left the screen: drop the conversation, the screenshots and the suggestions. A
        // reply they handed to the keyboard stays until it's used or expires, because that's why
        // they chose it.
        forgetConversation()
    }

    private fun forgetConversation() {
        readChat = emptyList()
        origin = null
        chatSource = null
        chatNames = emptyList()
        nameRoles = emptyMap()
        settledNames = emptySet()
        savedHere = emptySet()
        usernameNote = null
        conversationText = ""
        decidedLines = emptyMap()
        linesSortedByGemini = false
        screenshots = emptyList()
        screenshotsRead = false
        pickNote = null
        chatNotice = null
        namesText = ""
        outcome = null
        beforeRemoval = null
    }

    companion object {
        /** Starting choices for this test build; the person can change both. */
        val DEFAULT_GOAL = ReplyGoal.KEEP_IT_GOING
        val DEFAULT_TONE = ReplyTone.WARM

        /** Messages kept from one reading of the screen or screenshots: the latest ones. */
        const val MAX_MESSAGES = 200
    }
}

private fun ChatBubble.switched(): ChatBubble = copy(speaker = speaker?.other ?: Speaker.ME)

/**
 * The chat as it was just before removal [id], for Undo. Memory only, like the chat itself, and
 * forgotten once Undo can't be tapped any more. [toString] shows only the number.
 */
private class BeforeRemoval(
    val id: Int,
    val readChat: List<ChatBubble>,
    val conversationText: String,
    val decidedLines: Map<Int, ChatBubble>,
    val linesSortedByGemini: Boolean,
) {
    override fun toString(): String = "BeforeRemoval($id)"
}

/** A problem reading the chat, shown where reply ideas go, after Get reply ideas was tapped. */
internal fun GeminiProblem.toReplyOutcome(): ReplyOutcome = when (this) {
    GeminiProblem.NoKey -> ReplyOutcome.NoKey
    GeminiProblem.KeyUnreadable -> ReplyOutcome.KeyUnreadable
    GeminiProblem.KeyRejected -> ReplyOutcome.KeyRejected
    is GeminiProblem.DailyLimitReached -> ReplyOutcome.DailyLimitReached(limit)
    GeminiProblem.QuotaExhausted -> ReplyOutcome.QuotaExhausted
    GeminiProblem.NoConnection -> ReplyOutcome.NoConnection
    GeminiProblem.NeedsUpdate -> ReplyOutcome.NeedsUpdate
    GeminiProblem.Blocked -> ReplyOutcome.Blocked
    GeminiProblem.Unavailable -> ReplyOutcome.Unavailable
}
