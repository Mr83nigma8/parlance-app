package app.parlance.feature.reply

import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.ChatAreaFrames
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.FreeTime
import app.parlance.core.common.MyUsernames
import app.parlance.core.common.NoTurnLog
import app.parlance.core.common.NoUseLearning
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.ProfileHandoff
import app.parlance.core.common.RecordedProfile
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.common.TurnLog
import app.parlance.core.common.UseLearning
import app.parlance.core.common.Usernames
import app.parlance.core.common.freeTimes
import app.parlance.core.gateway.AboutNote
import app.parlance.core.gateway.AboutUser
import app.parlance.core.gateway.ChatGptProblem
import app.parlance.core.gateway.ChatLine
import app.parlance.core.gateway.ChatReadLimits
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ChatReader
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.GeminiOnly
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.PreparedReplyRequest
import app.parlance.core.gateway.PreparedSortRequest
import app.parlance.core.gateway.ProfileFact
import app.parlance.core.gateway.ProfileReadOutcome
import app.parlance.core.gateway.ProfileReader
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyLimits
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.ReplyRequestBuilder
import app.parlance.core.gateway.ReplySpice
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.gateway.RewriteTurn
import app.parlance.core.gateway.ScreenshotReading
import app.parlance.core.gateway.SenderSortOutcome
import app.parlance.core.gateway.SenderSortRequestBuilder
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.Writer
import app.parlance.core.gateway.Writers
import app.parlance.core.gateway.WritingStyle
import app.parlance.core.gateway.profileFactsOf
import app.parlance.core.gateway.showUnder18
import app.parlance.core.gateway.toProfileFacts
import app.parlance.core.model.Channel
import app.parlance.core.model.ChannelLink
import app.parlance.core.model.Connection
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.ListedApps
import app.parlance.core.model.Provenance
import app.parlance.core.replycheck.ReplyTip
import app.parlance.core.replycheck.ReplyTipKind
import app.parlance.core.similarity.ReplySimilarity
import app.parlance.core.vault.ChannelAlreadyLinkedException
import app.parlance.core.vault.ChannelLinkedElsewhereException
import app.parlance.core.vault.ConnectionVault
import app.parlance.core.vault.VaultKeyUnavailableException
import app.parlance.feature.keyboard.KeyboardReadiness
import app.parlance.feature.keyboard.KeyboardSetup
import app.parlance.feature.keyboard.readiness
import dagger.hilt.android.lifecycle.HiltViewModel
import java.security.SecureRandom
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.crypto.spec.SecretKeySpec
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

    /** Gemini is reading screenshots of someone's profile. */
    READING_PROFILE,

    /** Gemini is working out who sent each message of pasted text. */
    SORTING_SENDERS,

    /** Gemini is writing reply ideas. */
    GETTING_IDEAS,

    /** Gemini is rewriting the owner's own message. */
    REWRITING,
}

/** Why reading the chat gave nothing, shown beside the chat rather than with the reply ideas. */
sealed interface ChatNotice {
    data class Failed(val problem: GeminiProblem) : ChatNotice

    /** Gemini found no chat messages in the screenshots. */
    data object NothingFound : ChatNotice

    /** Gemini found nothing written about the person in screenshots of their profile. */
    data object NoProfile : ChatNotice

    /** None of the lines read from the screen is a chat message. They stay, in case they're a profile. */
    data object NoMessages : ChatNotice

    /** The profile gives an age under 18, so nothing from it is used. */
    data object Under18 : ChatNotice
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

/** What the reply screen shows. [toString] leaves the conversation, person details, pictures and suggestions out. */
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
    /** The person from X Vault whose confirmed profile is in use, or null (issue #62). */
    val selectedPerson: ReplyPerson? = null,
    /** Whether the chosen person's name/nicknames/usernames are masked before going to Gemini (default true). */
    val maskPersonName: Boolean = true,
    /** Auto-detected match by confirmed username from Who's who; waits for owner confirmation. */
    val detectedPerson: DetectedPersonMatch? = null,
    /** Open in-window person picker / quick-create flow, or null when showing the reply screen. */
    val personPicker: PersonPickerStep? = null,
    /** Vault error when loading the chosen person's profile. */
    val personError: PersonVaultError? = null,
    /** True when the chat is empty and a person is chosen: offers Start the conversation (issue #62). */
    val isOpenerMode: Boolean = false,
    /** Something to bring up, chosen in Things to talk about (issue #166). */
    val topic: String? = null,
    /** True when the chat, senders, goal, tone, names or person changed since the shown suggestions were made. */
    val ideasAreStale: Boolean = false,
    /** How many entries in Names to hide exceed 60 characters and won't be hidden. */
    val namesTooLongCount: Int = 0,
    /** How many extra entries in Names to hide exceed the 10-name limit and won't be hidden. */
    val namesOverLimitCount: Int = 0,
    /** New details Gemini noticed in the chat, offered to save as unconfirmed suggestions for [selectedPerson]. */
    val learnedFacts: List<LearnedFactItem> = emptyList(),
    /** Owner's own draft in "Check my own message" (issue #188). Memory only, never saved or sent. */
    val draftCheckText: String = "",
    /** Active on-device `:core:replycheck` tips for [draftCheckText]. */
    val draftCheckTips: List<ReplyTip> = emptyList(),
    /** True right after copying [draftCheckText]. */
    val draftCheckCopied: Boolean = false,
    /** Active on-device `:core:replycheck` tips per suggestion index (omitted when empty). */
    val suggestionTips: Map<Int, List<ReplyTip>> = emptyMap(),
    /** The tone in the owner's own words, for [ReplyTone.CUSTOM]. */
    val customTone: String = "",
    /** Other ways to say [draftCheckText], from Gemini. */
    val draftRewrites: List<ReplySuggestion> = emptyList(),
    /** Why there are no rewrites, or null. */
    val draftProblem: ReplyOutcome? = null,
    /** [draftCheckText] can go to Gemini to be rewritten. */
    val canRewrite: Boolean = false,
    /** The rewrite he copied last, or null. */
    val copiedRewrite: Int? = null,
    /** Parlance has no notes about him yet, so ideas can't say anything true about him. */
    val knowsNothingAboutHim: Boolean = false,
    /** What the other person's profile says, line by line, to write first messages about. Memory only. */
    val profile: List<String> = emptyList(),
    /** The text he added is being used as a profile, and can be a chat again. */
    val textIsProfile: Boolean = false,
    /** When he's free this week, once he asked for it; null before. */
    val freeTimes: List<FreeTime>? = null,
    /** The calendar couldn't be read, or he didn't allow it. */
    val calendarFailed: Boolean = false,
    /** How much heat he chose. */
    val spice: ReplySpice = ReplySpice.OFF,
    /** How much of it fits this goal and this chat: see [ReplyRequestBuilder.spiceThatFits]. */
    val spiceUsed: ReplySpice = ReplySpice.OFF,
    /** The ideas on screen could be asked for again, one step hotter. */
    val canMakeSpicier: Boolean = false,
    /** Gemini wouldn't go as hot as he asked, so these are cooler. */
    val cooledDown: Boolean = false,
    /** Ideas were asked for from further away, so they should come into view. */
    val jumpToIdeas: Boolean = false,
    /** The ideas come first and the chat is folded away, because Parlance read it for him. */
    val tucked: Boolean = false,
    /** The name or username the chat or profile shows for the other person. */
    val theirName: String? = null,
    /** The app or website it came from, such as "SDC". */
    val place: String? = null,
    /** He came from that app with the bubble, so there's a chat to go back to. */
    val canGoBack: Boolean = false,
    /** Ideas come once he has said whose profile to use, or that it's nobody he saved. */
    val waitsForPerson: Boolean = false,
    /** The goal, tone and spice are the ones he used last there. */
    val sameAsLastTime: Boolean = false,
    /** Who writes the ideas. */
    val writer: Writer = Writer.GEMINI,
    /** ChatGPT is connected, so he can switch. */
    val canChooseWriter: Boolean = false,
    /** Why ChatGPT couldn't, when Gemini did the rewrites in its place. */
    val rewrittenInsteadOf: ChatGptProblem? = null,
) {
    /** Nothing in the chat is from him, so it could be someone's profile instead. */
    val couldBeProfile: Boolean get() = messages.isNotEmpty() && messages.none { it.speaker == Speaker.ME }

    val canClear: Boolean
        get() = conversationText.isNotEmpty() || namesText.isNotEmpty() || messages.isNotEmpty() ||
            screenshots.isNotEmpty() || topic != null || outcome != null || work != null || chatNotice != null ||
            pickNote != null || profile.isNotEmpty() || textIsProfile || selectedPerson != null || detectedPerson != null || learnedFacts.isNotEmpty() ||
            draftCheckText.isNotEmpty()

    /** No request is running, so another may start. */
    val canSend: Boolean get() = work == null

    /** There are ideas, so everything that led to them can be folded away. */
    val canFoldAway: Boolean get() = !tucked && outcome is ReplyOutcome.Suggestions && (messages.isNotEmpty() || profile.isNotEmpty())

    override fun toString(): String =
        "ReplyUiState(${messages.size} messages, ${screenshots.size} screenshots, ${names.size} names, " +
            "personSelected=${selectedPerson != null}, opener=$isOpenerMode, stale=$ideasAreStale, " +
            "learned=${learnedFacts.size}, profile=${profile.size}, goal=$goal, tone=$tone, spice=$spice, work=$work, outcome=$outcome)"
}

/**
 * The reply screen's state. Everything here lives in memory only: it's never put in saved state,
 * written to disk or logged. Leaving the screen clears this ViewModel (it's scoped to the screen's
 * back-stack entry), and [onCleared] drops the conversation, profile snapshot and screenshots with it.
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
 *
 * Choosing a person from X Vault (issue #62) reads only that person's confirmed details through
 * [ConnectionVault.withConnection], keeps their name visible at the top, offers profile-based
 * openers when the chat is empty, and offers to save newly mentioned details as unconfirmed
 * suggestions. Any change to the chat, senders, person or settings marks shown ideas as out of date.
 */
@HiltViewModel
class ReplyViewModel @Inject constructor(
    private val repository: ReplyRepository,
    private val chatReader: ChatReader,
    private val keyboardHandoff: ReplyHandoff,
    sharedConversations: SharedConversationInbox,
    private val capturedConversations: ConversationHandoff,
    private val keyboardSetup: KeyboardSetup,
    private val screenshotPreparer: ScreenshotPreparer,
    private val myUsernames: MyUsernames,
    private val chatAreas: ChatAreaFrames,
    private val vault: ConnectionVault,
    private val writingStyle: WritingStyle = WritingStyle { null },
    private val profileReader: ProfileReader = ProfileReader { ProfileReadOutcome.NothingFound },
    private val calendar: PhoneCalendar = PhoneCalendar { _, _ -> null },
    private val learning: UseLearning = NoUseLearning,
    private val profiles: ProfileHandoff = ProfileHandoff(),
    private val lastChoices: LastChoices = NoLastChoices,
    private val turns: TurnLog = NoTurnLog,
    private val aboutUser: AboutUser = AboutUser { emptyList() },
    private val writers: Writers = GeminiOnly,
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
    private var customTone by mutableStateOf("")

    /** How much heat he wants (owner request, 2026-12-27). It stays until he changes it or clears the screen. */
    private var spice by mutableStateOf(ReplySpice.OFF)

    /** Gemini or his own ChatGPT. The switch shows once he has connected it in Settings. */
    private var writer by mutableStateOf(writers.chosen)
    private var canChooseWriter by mutableStateOf(false)
    private var jumpToIdeas by mutableStateOf(false)

    /** Gemini wouldn't write them as hot as he asked, so the ideas on screen are cooler. */
    private var cooledDown by mutableStateOf(false)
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

    /** The name or username the chat shows for the other person, as Gemini read it from its pictures. */
    private var theirName by mutableStateOf<String?>(null)

    /** The ideas come first, and the rest is folded away until he opens it. */
    private var tucked by mutableStateOf(false)

    /** Ideas wait until he has answered whose profile to use. */
    private var waitsForPerson by mutableStateOf(false)

    /** The goal, tone and spice came from last time in this app. */
    private var sameAsLastTime by mutableStateOf(false)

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

    // X Vault person & profile state (issue #62). Memory only.
    private var selectedPerson by mutableStateOf<ReplyPerson?>(null)
    private var topic by mutableStateOf<String?>(null)
    private var maskPersonName by mutableStateOf(true)

    /** What screenshots of their profile say, as Gemini read them. Memory only, like the chat. */
    private var readProfile by mutableStateOf<List<ProfileFact>>(emptyList())

    /** The username on that profile, and the app or website it's for, when a recording showed them. */
    private var profileUsername by mutableStateOf<String?>(null)
    private var profilePlatform: String? = null

    /** The text he added is their profile rather than a chat. */
    private var textIsProfile by mutableStateOf(false)

    /** When he's free, only while this chat is open. */
    private var freeTimes by mutableStateOf<List<FreeTime>?>(null)
    private var calendarFailed by mutableStateOf(false)

    /** He chose a tone himself, so his usual one doesn't replace it. */
    private var toneChosen = false

    /** The rewrite in the box, which is Gemini's wording and not his. */
    private var takenRewrite: String? = null

    /** Lines of the profile he took out. */
    private var leftOutOfProfile by mutableStateOf<Set<String>>(emptySet())
    private var detectedPerson by mutableStateOf<DetectedPersonMatch?>(null)
    private var dismissedDetectedIds by mutableStateOf<Set<ConnectionId>>(emptySet())
    private var personPicker by mutableStateOf<PersonPickerStep?>(null)
    private var personError by mutableStateOf<PersonVaultError?>(null)
    private var personJob: Job? = null

    /** Snapshot of the inputs used when the current suggestions were generated (issue #62 staleness check). */
    private var ideasSignature by mutableStateOf<RequestSignature?>(null)

    /** Learned details offered after the latest reply ideas, bound strictly to [learnedFactsPersonId]. */
    private var learnedFacts by mutableStateOf<List<LearnedFactItem>>(emptyList())
    private var learnedFactsPersonId by mutableStateOf<ConnectionId?>(null)
    private var learnedFactSeq = 0

    // On-device draft & suggestion tips (issue #188). Memory only, never saved or sent.
    private var draftCheckText by mutableStateOf("")
    private var draftCheckCopied by mutableStateOf(false)
    private var draftRewrites by mutableStateOf<List<ReplySuggestion>>(emptyList())
    private var draftProblem by mutableStateOf<ReplyOutcome?>(null)
    private var rewrittenInsteadOf by mutableStateOf<ChatGptProblem?>(null)
    private var copiedRewrite by mutableStateOf<Int?>(null)

    /** Every rewrite of the message as it is now, so tapping again gives different ones. */
    private var seenRewrites: List<String> = emptyList()

    /** Whether About you has anything in it, once looked up. */
    private var knowsNothingAboutHim by mutableStateOf(false)

    /** Every idea shown for the chat as it is now, so asking again gives different ones. */
    private var seenIdeas: List<String> = emptyList()
    private var dismissedDraftTips by mutableStateOf<Set<ReplyTipKind>>(emptySet())
    private var dismissedSuggestionTips by mutableStateOf<Map<Int, Set<ReplyTipKind>>>(emptyMap())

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

    private val lines by derivedStateOf { readChat + typedLines }

    private val messages by derivedStateOf { if (textIsProfile) emptyList() else lines }

    private val profile by derivedStateOf {
        val fromText = if (textIsProfile) profileFactsOf(lines.map { it.text }) else emptyList()
        (readProfile + fromText).distinctBy { it.text }.filter { it.text !in leftOutOfProfile }
    }

    private val names by derivedStateOf { namesText.split(',') }

    private val namesInspection by derivedStateOf { ReplyRequestBuilder.inspectNames(names) }

    /** Names hidden from Gemini: chosen person's names (when masking is on), Names to hide, and chat usernames. */
    private val hiddenNames by derivedStateOf {
        effectiveHiddenNames(selectedPerson, maskPersonName)
    }

    private val currentSignature by derivedStateOf { signatureFor(selectedPerson?.id, maskPersonName) }

    private fun signatureFor(personId: ConnectionId?, mask: Boolean) = RequestSignature(
        messages = messages.map { it.speaker to it.text },
        goal = goal,
        tone = tone,
        namesText = namesText,
        personId = personId,
        maskPersonName = mask,
        topic = topic,
        customTone = customTone.takeIf { tone == ReplyTone.CUSTOM },
        profile = profile,
        freeTimes = timesToOffer,
        spice = spiceUsed,
        writer = writer,
    )

    /** What he chose, or less where that much doesn't fit. */
    private val spiceUsed by derivedStateOf {
        ReplyRequestBuilder.spiceThatFits(spice, goal, theyWrote = messages.any { it.speaker == Speaker.THEM })
    }

    /** One step hotter than the ideas on screen, or null when that's as far as this goal and chat go. */
    private val nextSpice: ReplySpice?
        get() {
            val next = ReplySpice.entries.getOrNull(spiceUsed.ordinal + 1) ?: return null
            return next.takeIf { ReplyRequestBuilder.spiceThatFits(it, goal, theyWrote = messages.any { it.speaker == Speaker.THEM }) == it }
        }

    /** Only a message about meeting has use for them. */
    private val timesToOffer: List<FreeTime> get() = if (goal in PLANNING_GOALS) freeTimes.orEmpty() else emptyList()

    private val isOpenerMode by derivedStateOf {
        messages.isEmpty() && (selectedPerson != null || topic != null || profile.isNotEmpty())
    }

    /**
     * The request that works out the missing senders, or null when every sender a reply needs is known.
     * Lines read from the screen may turn out not to be messages; the owner's usernames are hidden as his.
     */
    private val sortRequest by derivedStateOf {
        if (textIsProfile) null else SenderSortRequestBuilder.build(
            lines = readChat.map { ChatLine(it.speaker, it.text, author = it.author, fromScreen = true) } +
                typedLines.map { ChatLine(it.speaker, it.text) },
            names = hiddenNames,
            ownNames = ownUsernames.map { it.username },
        )
    }

    /** Messages with a sender (or an opener when a person is chosen and chat is empty), as a reply request. */
    private val request by derivedStateOf {
        buildRequestFor(selectedPerson, maskPersonName)
    }

    private val ideasAreStale by derivedStateOf {
        outcome is ReplyOutcome.Suggestions && ideasSignature != null && ideasSignature != currentSignature
    }

    private val draftCheckTips by derivedStateOf {
        ReplyTipsBridge.checkText(draftCheckText, messages)
            .filterNot { it.kind in dismissedDraftTips }
    }

    private val suggestionTips by derivedStateOf {
        val currentOutcome = outcome as? ReplyOutcome.Suggestions ?: return@derivedStateOf emptyMap()
        buildMap {
            currentOutcome.suggestions.forEachIndexed { index, suggestion ->
                val dismissed = dismissedSuggestionTips[index].orEmpty()
                val active = ReplyTipsBridge.checkText(suggestion.text, messages)
                    .filterNot { it.kind in dismissed }
                if (active.isNotEmpty()) put(index, active)
            }
        }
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
            origin = if (textIsProfile) null else origin ?: ChatOrigin.SORTED_TEXT.takeIf { linesSortedByGemini && decidedLines.isNotEmpty() },
            work = work,
            needsSorting = sortRequest != null,
            chatNotice = chatNotice,
            screenshots = screenshots.map { it.thumbnail },
            screenshotsRead = screenshotsRead,
            pickNote = pickNote,
            canRemoveMessages = canRemoveMessages,
            undoableRemoval = beforeRemoval?.id,
            names = if (textIsProfile) emptyList() else chatNames.map { NameChip(it, nameRoles[Usernames.key(it)]) },
            usernameNote = usernameNote,
            canAdjustChatArea = chatSource != null && (origin == ChatOrigin.SCREEN_READING || origin == ChatOrigin.ASSIST_SCREENSHOT),
            selectedPerson = selectedPerson,
            maskPersonName = maskPersonName,
            detectedPerson = detectedPerson.takeIf { selectedPerson == null },
            personPicker = personPicker,
            personError = personError,
            isOpenerMode = isOpenerMode,
            topic = topic,
            ideasAreStale = ideasAreStale,
            namesTooLongCount = namesInspection.tooLongCount,
            namesOverLimitCount = namesInspection.overLimitCount,
            learnedFacts = if (selectedPerson != null && selectedPerson?.id == learnedFactsPersonId) {
                learnedFacts.filter { it.status != LearnedFactStatus.DISMISSED }
            } else {
                emptyList()
            },
            draftCheckText = draftCheckText,
            draftCheckTips = draftCheckTips,
            draftCheckCopied = draftCheckCopied,
            suggestionTips = suggestionTips,
            customTone = customTone,
            draftRewrites = draftRewrites,
            draftProblem = draftProblem,
            canRewrite = work == null && draftCheckText.isNotBlank() && draftCheckText.trim().length <= ReplyLimits.MAX_MESSAGE_LENGTH,
            copiedRewrite = copiedRewrite,
            knowsNothingAboutHim = knowsNothingAboutHim,
            profile = profile.map { it.text },
            textIsProfile = textIsProfile,
            freeTimes = freeTimes,
            calendarFailed = calendarFailed,
            spice = spice,
            spiceUsed = spiceUsed,
            canMakeSpicier = outcome is ReplyOutcome.Suggestions && !ideasAreStale && !cooledDown && work == null && nextSpice != null,
            cooledDown = cooledDown && outcome is ReplyOutcome.Suggestions && !ideasAreStale,
            jumpToIdeas = jumpToIdeas,
            tucked = tucked,
            theirName = theirName ?: profileUsername,
            place = chatSource?.let(ReplyPlatforms::placeName),
            canGoBack = chatSource != null,
            waitsForPerson = waitsForPerson,
            sameAsLastTime = sameAsLastTime,
            writer = writer,
            canChooseWriter = canChooseWriter,
            rewrittenInsteadOf = rewrittenInsteadOf,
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
        val recordedProfile = profiles.take()
        val start = sharedConversations.takeStart()
        val startingTone = viewModelScope.launch {
            val usual = learning.favoriteTone()?.let { name -> ReplyTone.entries.firstOrNull { it.name == name } }
            if (usual != null && usual != ReplyTone.CUSTOM && !toneChosen) tone = usual
        }
        when {
            shared != null -> conversationText = shared
            // Screenshots shared from another app (issue #57) are read into memory now, exactly as
            // if they'd been picked with Add screenshots, and nothing is sent until Read is tapped.
            sharedScreenshots.isNotEmpty() -> addScreenshots(sharedScreenshots)
            captured?.method == CaptureMethod.RECORDING -> showRecordedChat(captured, startingTone)
            captured != null -> {
                // Usernames on lines of their own leave the chat and name the messages below them (issue #61).
                val found = captured.names.filter { it.isNotBlank() }
                readChat = ChatNames.attribute(ConversationParser.fromCapture(captured.messages), found).takeLast(MAX_MESSAGES)
                chatNames = ChatNames.inUse(found, readChat)
                chatSource = captured.source
                origin = captured.method.toOrigin()
                loadOwnUsernames()
            }
            recordedProfile != null -> showProfile(recordedProfile, startingTone)
            start != null -> {
                topic = start.topic
                start.person?.let(::onSelectPerson)
            }
        }
    }

    /**
     * A profile from a screen recording (owner request, 2026-12-27). He tapped Write first messages
     * there, so they're written at once, unless there's a chat here to answer instead.
     */
    private fun showProfile(recorded: RecordedProfile, startingTone: Job? = null) {
        readProfile = recorded.lines.map { ProfileFact(it.category, it.text) }
        leftOutOfProfile = emptySet()
        profileUsername = recorded.username
        profilePlatform = recorded.platform
        chatNotice = null
        forgetRewrites()
        recorded.personId?.let { id -> runCatching { ConnectionId(id) }.getOrNull() }?.let(::onSelectPerson)
        if (messages.isNotEmpty() || work != null) return
        chatSource = recorded.source
        recallChoices(forProfile = true)
        writeAtOnce(startingTone)
    }

    /** Starts where he left off in this app: the same goal, tone and spice. A first message keeps its own goal. */
    private fun recallChoices(forProfile: Boolean) {
        val last = chatSource?.let(lastChoices::on) ?: return
        if (!forProfile) goal = last.goal
        tone = last.tone
        toneChosen = true
        spice = last.spice
        sameAsLastTime = true
    }

    /** Keeps the choices behind ideas that worked. A goal for one awkward chat, or his own words, isn't a habit. */
    private fun rememberChoices() {
        val place = chatSource ?: return
        val before = lastChoices.on(place)
        lastChoices.remember(
            place,
            LastChoice(
                goal = goal.takeIf { it in LASTING_GOALS && messages.isNotEmpty() } ?: before?.goal ?: DEFAULT_GOAL,
                tone = tone.takeIf { it != ReplyTone.CUSTOM } ?: before?.tone ?: DEFAULT_TONE,
                spice = spice,
            ),
        )
    }

    /**
     * He just had this chat or profile read, so its ideas come without another tap (owner-delegated,
     * 2026-12-28). When it could be someone he saved, his answer to that comes first: their details make
     * the ideas better, and only he can say it's them.
     */
    private fun writeAtOnce(startingTone: Job? = null) {
        tucked = true
        viewModelScope.launch {
            // His usual tone, and what he knows about the person, are still on their way.
            startingTone?.join()
            personJob?.join()
            if (work != null) return@launch
            if (selectedPerson == null) {
                val match = profileFor(listOfNotNull(theirName ?: profileUsername))
                if (match != null && selectedPerson == null) {
                    detectedPerson = match
                    waitsForPerson = true
                    return@launch
                }
            }
            if (state.canAsk) onGetReplies()
        }
    }

    /** He has said whose chat it is: now the ideas can be written. */
    private fun writeAfterAnswer() {
        if (!waitsForPerson) return
        waitsForPerson = false
        viewModelScope.launch {
            personJob?.join()
            if (state.canAsk) onGetReplies()
        }
    }

    /** Opens the chat and every setting, or folds them away again. */
    fun onToggleTucked() {
        tucked = !tucked
    }

    /** Leaves out what he meant to bring up. */
    fun onRemoveTopic() {
        topic = null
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
        detectPersonFromChat()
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
        detectPersonFromChat()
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
                if (lines.isEmpty() && notMessages.isNotEmpty() && readSpeakers.isEmpty() && read.none { it.speaker != null }) {
                    // Not one message. It may be someone's profile, so nothing he added disappears.
                    chatNotice = ChatNotice.NoMessages
                    return null
                }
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
                    setProfileTextAside()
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

    /**
     * Sends the picked screenshots to Gemini as someone's profile instead of a chat, in one request that
     * counts toward the daily cap. What it says is only for the messages written here: it isn't saved.
     */
    fun onReadProfile() {
        if (work != null) return
        val reading = ScreenshotReading.of(screenshots.map { it.pictures }) ?: return
        settleRemoval()
        chatNotice = null
        work = ChatWork.READING_PROFILE
        job = viewModelScope.launch {
            when (val result = profileReader.readProfile(reading)) {
                is ProfileReadOutcome.Read -> {
                    val facts = result.details.toProfileFacts()
                    if (result.details.showUnder18()) {
                        chatNotice = ChatNotice.Under18
                    } else if (facts.isEmpty()) {
                        chatNotice = ChatNotice.NoProfile
                    } else {
                        readProfile = facts
                        leftOutOfProfile = emptySet()
                        screenshotsRead = true
                    }
                }
                ProfileReadOutcome.NothingFound -> chatNotice = ChatNotice.NoProfile
                is ProfileReadOutcome.Failed -> chatNotice = ChatNotice.Failed(result.problem)
            }
            work = null
        }
    }

    /** What he added, pasted or read from the screen, is someone's profile: write to them about it. */
    fun onTextIsProfile() {
        if (work != null || messages.isEmpty()) return
        settleRemoval()
        chatNotice = null
        usernameNote = null
        textIsProfile = true
    }

    /** It's a chat after all: the same messages again, with their senders as they were. */
    fun onTextIsChat() {
        if (work == null) textIsProfile = false
    }

    /** Leaves out one thing their profile says. */
    fun onRemoveProfileLine(index: Int) {
        val line = profile.getOrNull(index) ?: return
        if (work == null) leftOutOfProfile = leftOutOfProfile + line.text
    }

    /** A chat is taking the text's place, so what the text says about them moves in with the profile. */
    private fun setProfileTextAside() {
        if (!textIsProfile) return
        readProfile = profile
        textIsProfile = false
        readChat = emptyList()
        conversationText = ""
        decidedLines = emptyMap()
        linesSortedByGemini = false
    }

    fun onGoalChange(goal: ReplyGoal) {
        sameAsLastTime = false
        this.goal = goal
        askAgainAfterChoice()
    }

    fun onToneChange(tone: ReplyTone) {
        toneChosen = true
        sameAsLastTime = false
        this.tone = tone
        // His own words for a tone come first.
        if (tone != ReplyTone.CUSTOM) askAgainAfterChoice()
    }

    fun onSpiceChange(spice: ReplySpice) {
        sameAsLastTime = false
        this.spice = spice
        askAgainAfterChoice()
    }

    /** Gemini or ChatGPT writes from now on, whichever chat it is. */
    fun onWriterChange(writer: Writer) {
        if (writer == this.writer) return
        writers.choose(writer)
        this.writer = writer
        askAgainAfterChoice()
    }

    /** With the chat folded away, a new goal, tone, spice or writer is all there is to say, so its ideas come without another tap. */
    private fun askAgainAfterChoice() {
        if (!tucked) return
        if (work == ChatWork.GETTING_IDEAS) {
            job?.cancel()
            work = null
        } else if (!ideasAreStale) {
            return
        }
        onGetReplies()
    }

    /** The same again, one step hotter. */
    fun onMakeSpicier() {
        if (!state.canMakeSpicier) return
        spice = nextSpice ?: return
        sameAsLastTime = false
        jumpToIdeas = true
        onGetReplies()
    }

    /** The ideas he asked for are in view. */
    fun onIdeasInView() {
        jumpToIdeas = false
    }

    /** He allowed the calendar: work out when he's free this week, on the phone. */
    fun onUseFreeTimes() {
        calendarFailed = false
        viewModelScope.launch {
            val now = ZonedDateTime.now()
            val busy = calendar.busy(now.toInstant(), now.plusDays(FREE_DAYS + 1L).toInstant())
            if (busy == null) calendarFailed = true else freeTimes = freeTimes(busy, now, FREE_DAYS).take(ReplyLimits.MAX_FREE_TIMES)
        }
    }

    fun onCalendarDenied() {
        calendarFailed = true
    }

    fun onRemoveFreeTime(index: Int) {
        freeTimes = freeTimes?.filterIndexed { i, _ -> i != index }
    }

    /** How he'd like it to sound, in his own words. Memory only. */
    fun onCustomToneChange(text: String) {
        customTone = text.take(ReplyLimits.MAX_CUSTOM_TONE_LENGTH)
    }

    // ---- Who is this? — X Vault person & profile integration (issue #62) ----

    /** Opens the in-window person picker to choose someone from X Vault or add a new person. */
    fun onOpenPersonPicker() {
        cancelPickerProposal()
        personError = null
        personPicker = PersonPickerStep.ListPeople(loading = true)
        loadPeopleList()
    }

    fun onRetryPeopleList() {
        personPicker = PersonPickerStep.ListPeople(loading = true)
        loadPeopleList()
    }

    fun onPickerQueryChange(query: String) {
        val step = personPicker as? PersonPickerStep.ListPeople ?: return
        personPicker = step.copy(query = query.take(MAX_PICKER_QUERY_LENGTH))
    }

    /** Closes the person picker (cancelling any unconfirmed link proposal). */
    fun onClosePersonPicker() {
        val current = personPicker ?: return
        if (current is PersonPickerStep.CreatePerson && current.busy) return
        if (current is PersonPickerStep.ConfirmLink && current.busy) return
        cancelPickerProposal()
        personPicker = null
    }

    /** Step back inside the picker: ConfirmLink -> CreatePerson -> ListPeople -> Reply screen. */
    fun onPickerBack(): Boolean {
        val current = personPicker ?: return false
        when (current) {
            is PersonPickerStep.ConfirmLink -> {
                if (current.busy) return true
                vault.cancel(current.proposal)
                personPicker = PersonPickerStep.ListPeople(loading = true)
                loadPeopleList()
            }
            is PersonPickerStep.CreatePerson -> {
                if (current.busy) return true
                personPicker = PersonPickerStep.ListPeople(loading = true)
                loadPeopleList()
            }
            is PersonPickerStep.ListPeople -> personPicker = null
        }
        return true
    }

    /** Selects [id] from X Vault, reading ONLY their confirmed details inside `withConnection(id)`. */
    fun onSelectPerson(id: ConnectionId) {
        cancelPickerProposal()
        personPicker = null
        detectedPerson = null
        personError = null
        if (selectedPerson?.id != id) {
            clearLearnedFacts()
            // They hold what someone else's profile says.
            forgetRewrites()
        }
        loadSelectedPerson(id, resetMask = true)
        writeAfterAnswer()
    }

    /** Stops using a profile on this reply screen. */
    fun onClearPerson() {
        cancelPickerProposal()
        personJob?.cancel()
        personJob = null
        personPicker = null
        selectedPerson = null
        detectedPerson = null
        personError = null
        maskPersonName = true
        clearLearnedFacts()
        forgetRewrites()
    }

    /** Turns name masking on or off for the currently chosen person. */
    fun onToggleMaskPersonName(mask: Boolean) {
        maskPersonName = mask
    }

    /** Confirms an auto-detected person match from a captured chat's username. */
    fun onConfirmDetectedPerson() {
        val match = detectedPerson ?: return
        detectedPerson = null
        onSelectPerson(match.id)
    }

    /** Dismisses an auto-detected match without selecting them. */
    fun onDismissDetectedPerson() {
        val match = detectedPerson ?: return
        dismissedDetectedIds = dismissedDetectedIds + match.id
        detectedPerson = null
        writeAfterAnswer()
    }

    /** Starts creating a new person on the spot, prefilled with the chat's platform and THEM username when present. */
    fun onStartCreatePerson() {
        cancelPickerProposal()
        val theirUsername = chatNames.firstOrNull { nameRoles[Usernames.key(it)] == Speaker.THEM }
            ?: chatNames.firstOrNull { nameRoles[Usernames.key(it)] == null }
            ?: theirName?.takeUnless { goesByFirstName }
        val onTheirProfile = theirUsername == null && (profileUsername != null || profilePlatform != null)
        val shownName = theirName?.takeIf { goesByFirstName } ?: readProfile.firstOrNull { it.category == "nickname" }?.text
        personPicker = PersonPickerStep.CreatePerson(
            name = shownName.orEmpty().take(Connection.MAX_NAME_LENGTH),
            platform = profilePlatform?.takeIf { onTheirProfile }?.let(ReplyPlatforms::choiceFor) ?: ReplyPlatforms.defaultChoiceFor(chatSource),
            handle = theirUsername ?: profileUsername.orEmpty().take(ChannelLink.MAX_HANDLE_LENGTH),
        )
    }

    /** The chat shows what they're called rather than a username: apps such as BLK do, and usernames have no spaces. */
    private val goesByFirstName: Boolean
        get() = theirName?.trim()?.contains(' ') == true || chatSource?.let(ReplyPlatforms::showsFirstNames) == true

    fun onCreatePersonNameChange(name: String) {
        val step = personPicker as? PersonPickerStep.CreatePerson ?: return
        if (step.busy) return
        personPicker = step.copy(name = name.take(Connection.MAX_NAME_LENGTH), error = null)
    }

    fun onCreatePersonPlatformChange(choice: ReplyPlatformChoice) {
        val step = personPicker as? PersonPickerStep.CreatePerson ?: return
        if (step.busy) return
        personPicker = step.copy(platform = choice, error = null)
    }

    fun onCreatePersonHandleChange(handle: String) {
        val step = personPicker as? PersonPickerStep.CreatePerson ?: return
        if (step.busy) return
        personPicker = step.copy(handle = handle.take(ChannelLink.MAX_HANDLE_LENGTH), error = null)
    }

    /**
     * Creates a new person on the spot. With a username, checks uniqueness first and opens a
     * side-by-side confirmation step (`vault.proposeLink`) before linking; without a username,
     * saves and selects the person straight away.
     */
    fun onSubmitCreatePerson() {
        val step = personPicker as? PersonPickerStep.CreatePerson ?: return
        if (step.busy) return
        val realName = step.name.trim()
        val handle = step.handle.trim()
        if (realName.isEmpty() && handle.isEmpty()) {
            personPicker = step.copy(error = CreatePersonError.NEED_NAME_OR_USERNAME)
            return
        }
        val channel = if (handle.isNotEmpty()) {
            val resolved = step.platform.resolved
            if (resolved == null) {
                personPicker = step.copy(error = CreatePersonError.NEED_PLATFORM)
                return
            }
            if (runCatching { ChannelLink.keyOf(handle) }.isFailure) {
                personPicker = step.copy(error = CreatePersonError.INVALID_USERNAME)
                return
            }
            resolved
        } else {
            null
        }

        // Without a username there's nothing to link, so where he knows them from is kept as a detail.
        val knownFrom = step.platform.resolved?.takeIf { channel == null && it != Channel.SMS }?.let(ListedApps::knownFrom)
        val displayName = realName.ifEmpty { handle.take(Connection.MAX_NAME_LENGTH) }
        personPicker = step.copy(busy = true, error = null)
        personJob?.cancel()
        personJob = viewModelScope.launch {
            if (channel != null) {
                val existing = attemptVault {
                    ListedApps.everyChannelOf(channel).firstNotNullOfOrNull { vault.findByChannel(it, handle) }
                }
                val existingId = existing.getOrElse { err ->
                    personPicker = step.copy(
                        busy = false,
                        error = if (err is VaultKeyUnavailableException) CreatePersonError.LOCKED else CreatePersonError.FAILED,
                    )
                    return@launch
                }
                if (existingId != null) {
                    // Never reveal who owns the username.
                    personPicker = step.copy(busy = false, error = CreatePersonError.USERNAME_TAKEN)
                    return@launch
                }
            }
            val created = attemptVault { vault.createConnection(displayName) }.getOrElse { err ->
                personPicker = step.copy(
                    busy = false,
                    error = if (err is VaultKeyUnavailableException) CreatePersonError.LOCKED else CreatePersonError.FAILED,
                )
                return@launch
            }
            if (channel == null) {
                personPicker = null
                detectedPerson = null
                clearLearnedFacts()
                if (knownFrom != null) {
                    attemptVault {
                        vault.withConnection(created.id) { it.facts.add(FactCategory.NOTE, knownFrom, Provenance.USER_ENTERED) }
                    }.onFailure { personError = vaultErrorFor(it) }
                }
                loadSelectedPerson(created.id, resetMask = true)
                return@launch
            }
            val proposal = attemptVault { vault.proposeLink(created.id, channel, handle) }.getOrElse { err ->
                val error = when (err) {
                    is ChannelLinkedElsewhereException, is ChannelAlreadyLinkedException -> CreatePersonError.USERNAME_TAKEN
                    is VaultKeyUnavailableException -> CreatePersonError.LOCKED
                    else -> CreatePersonError.FAILED
                }
                personPicker = step.copy(busy = false, error = error)
                return@launch
            }
            personPicker = PersonPickerStep.ConfirmLink(
                personId = created.id,
                personName = created.displayName,
                proposal = proposal,
                form = step.copy(busy = false, error = null),
            )
        }
    }

    /** Confirms the proposed username link for a newly created person and selects them. */
    fun onConfirmCreateLink() {
        val step = personPicker as? PersonPickerStep.ConfirmLink ?: return
        if (step.busy) return
        personPicker = step.copy(busy = true)
        personJob?.cancel()
        personJob = viewModelScope.launch {
            val linked = attemptVault { vault.confirmLink(step.proposal) }
            if (linked.isFailure) {
                val err = linked.exceptionOrNull()
                val error = when (err) {
                    is ChannelLinkedElsewhereException, is ChannelAlreadyLinkedException -> CreatePersonError.USERNAME_TAKEN
                    is VaultKeyUnavailableException -> CreatePersonError.LOCKED
                    else -> CreatePersonError.FAILED
                }
                personPicker = step.form.copy(busy = false, error = error)
                return@launch
            }
            personPicker = null
            detectedPerson = null
            clearLearnedFacts()
            loadSelectedPerson(step.personId, resetMask = true)
        }
    }

    /**
     * Saves one detail Gemini noticed in the chat to the chosen person as an unconfirmed
     * [Provenance.INFERRED] suggestion via `withConnection(personId)`. The owner confirms it on
     * their page in People before Parlance ever uses it.
     */
    fun onSaveLearnedFact(itemId: Int) {
        val personId = selectedPerson?.id ?: return
        if (personId != learnedFactsPersonId) return
        val item = learnedFacts.firstOrNull { it.id == itemId } ?: return
        if (item.status != LearnedFactStatus.OFFERED && item.status != LearnedFactStatus.FAILED) return
        updateLearnedFactStatus(itemId, LearnedFactStatus.SAVING)
        viewModelScope.launch {
            val result = attemptVault {
                vault.withConnection(personId) { scope ->
                    check(scope.connectionId == personId) { "Wrong connection scope." }
                    scope.facts.add(item.category, item.text, Provenance.INFERRED)
                }
            }
            if (selectedPerson?.id != personId || learnedFactsPersonId != personId) return@launch
            updateLearnedFactStatus(
                itemId,
                if (result.isSuccess) LearnedFactStatus.SAVED else LearnedFactStatus.FAILED,
            )
        }
    }

    fun onDismissLearnedFact(itemId: Int) {
        updateLearnedFactStatus(itemId, LearnedFactStatus.DISMISSED)
    }

    private fun updateLearnedFactStatus(itemId: Int, status: LearnedFactStatus) {
        learnedFacts = learnedFacts.map { if (it.id == itemId) it.copy(status = status) else it }
    }

    private fun clearLearnedFacts() {
        learnedFacts = emptyList()
        learnedFactsPersonId = null
    }

    private fun cancelPickerProposal() {
        val confirm = personPicker as? PersonPickerStep.ConfirmLink ?: return
        vault.cancel(confirm.proposal)
    }

    private fun loadPeopleList() {
        personJob?.cancel()
        personJob = viewModelScope.launch {
            val loaded = attemptVault {
                val all = vault.connections()
                val options = ArrayList<PersonOption>(all.size)
                for (conn in all) {
                    val option = vault.withConnection(conn.id) { scope ->
                        val links = scope.links.all()
                        val nicknames = scope.facts.forAssistance()
                            .filter { it.category == FactCategory.NICKNAME }
                            .map { it.text }
                        check(links.all { it.connectionId == conn.id })
                        PersonOption(conn.id, conn.displayName, links, nicknames, conn.updatedAt)
                    }
                    options += option
                }
                options.sortedByDescending { it.updatedAt }
            }
            val current = personPicker as? PersonPickerStep.ListPeople ?: return@launch
            personPicker = loaded.fold(
                onSuccess = { people -> current.copy(loading = false, people = people, error = null) },
                onFailure = { err -> current.copy(loading = false, error = vaultErrorFor(err)) },
            )
        }
    }

    private fun loadSelectedPerson(id: ConnectionId, resetMask: Boolean) {
        personJob?.cancel()
        personJob = viewModelScope.launch {
            val loaded = readPersonSnapshot(id)
            loaded.fold(
                onSuccess = { person ->
                    selectedPerson = person
                    personError = null
                    if (resetMask) maskPersonName = true
                },
                onFailure = { err ->
                    personError = vaultErrorFor(err)
                },
            )
        }
    }

    /**
     * Reads ONE person's display name, confirmed handles and confirmed facts strictly inside
     * [ConnectionVault.withConnection], verifying every returned ID belongs to [id].
     */
    private suspend fun readPersonSnapshot(id: ConnectionId): Result<ReplyPerson> = attemptVault {
        vault.withConnection(id) { scope ->
            check(scope.connectionId == id) { "Vault scope bound to unexpected person." }
            val connection = scope.connection()
            val links = scope.links.all()
            val confirmedFacts = scope.facts.forAssistance()
            check(connection.id == id) { "Vault returned a different person." }
            check(links.all { it.connectionId == id }) { "Vault returned another person's link." }
            check(confirmedFacts.all { it.connectionId == id && it.confirmed }) {
                "Vault returned an unconfirmed or wrong-person fact."
            }
            ReplyPerson(
                id = connection.id,
                displayName = connection.displayName,
                handles = links,
                confirmedFacts = confirmedFacts,
            )
        }
    }

    /**
     * When Who's who identifies the other person's username in a captured chat, checks X Vault
     * for an exact, confirmed handle match and asks the owner to confirm before using their profile.
     */
    private fun detectPersonFromChat() {
        if (selectedPerson != null) return
        val theirNames = chatNames.filter { nameRoles[Usernames.key(it)] == Speaker.THEM }
        if (theirNames.isEmpty()) return
        viewModelScope.launch {
            val match = profileFor(theirNames) ?: return@launch
            if (selectedPerson == null) detectedPerson = match
        }
    }

    /**
     * Whose profile this could be, for him to confirm: someone whose username on this same app or website
     * is one of [theirNames], or else the one person of exactly that name he knows from here, where chats
     * show first names. Null when there's nobody, more than one, or he said it isn't them. A name that's
     * only similar is never enough (specification, X Vault).
     */
    private suspend fun profileFor(theirNames: List<String>): DetectedPersonMatch? {
        val source = chatSource ?: return null
        val channels = ReplyPlatforms.candidateChannels(source)
        for (username in theirNames) {
            for (channel in channels) {
                val found = attemptVault { vault.findByChannel(channel, username) }.getOrNull() ?: continue
                if (found in dismissedDetectedIds) return null
                val snapshot = readPersonSnapshot(found).getOrNull() ?: continue
                return DetectedPersonMatch(snapshot.id, snapshot.displayName, matchedHandle = username, channel = channel)
            }
        }
        val firstNameHere = channels.firstOrNull(ListedApps::showsFirstNames) ?: return null
        val name = theirNames.singleOrNull()?.let(ReplyPersonSearch::fold) ?: return null
        val sameName = attemptVault {
            vault.connections().filter { ReplyPersonSearch.fold(it.displayName) == name }
                .mapNotNull { readPersonSnapshot(it.id).getOrNull() }
                .filter { person -> channels.any { person.isKnownFrom(it) } }
        }.getOrNull().orEmpty()
        val only = sameName.singleOrNull()?.takeIf { it.id !in dismissedDetectedIds } ?: return null
        return DetectedPersonMatch(only.id, only.displayName, matchedHandle = theirNames.single(), channel = firstNameHere, byName = true)
    }

    private fun ReplyPerson.isKnownFrom(channel: Channel): Boolean =
        handles.any { it.channel == channel } || confirmedFacts.any { it.text == ListedApps.knownFrom(channel) }

    private fun effectiveHiddenNames(person: ReplyPerson?, maskPerson: Boolean): List<String> {
        val shownNames = chatNames + listOfNotNull(theirName)
        if (person == null) return names + shownNames + listOfNotNull(profileUsername)
        val personNames = person.namesToMask()
        return if (maskPerson) {
            personNames + names + shownNames + listOfNotNull(profileUsername)
        } else {
            val filteredChatNames = shownNames.filter { candidate ->
                personNames.none { Usernames.same(it, candidate) }
            }
            names + filteredChatNames
        }
    }

    private fun buildRequestFor(
        person: ReplyPerson?,
        maskPerson: Boolean,
        style: String? = null,
        seen: List<String> = emptyList(),
        heat: ReplySpice = spice,
        about: List<AboutNote> = emptyList(),
    ): PreparedReplyRequest? =
        ReplyRequestBuilder.build(
            messages = messages.mapNotNull { message -> message.speaker?.let { ConversationMessage(it, message.text) } },
            goal = goal,
            tone = tone,
            names = effectiveHiddenNames(person, maskPerson),
            profileFacts = person?.toProfileFacts().orEmpty() + profile,
            allowOpenerWithoutChat = messages.isEmpty() && (person != null || topic != null || profile.isNotEmpty()),
            askForLearnedFacts = person != null,
            writingStyle = style,
            topic = topic,
            customTone = customTone,
            seenIdeas = seen,
            fromProfile = profile.isNotEmpty(),
            freeTimes = timesToOffer.map { it.inWords() },
            spice = heat,
            about = about,
        )

    /** Ideas still come without his style if it can't be read. */
    private suspend fun styleOrNull(): String? = try {
        writingStyle.guidance()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (unreadable: Exception) {
        null
    }

    /** What he noted about himself, and none when it can't be read: ideas still come. */
    private suspend fun aboutOrNone(): List<AboutNote> = try {
        aboutUser.notes()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (unreadable: Exception) {
        emptyList()
    }

    /**
     * Wrong-person protection: the chosen person's confirmed details, read afresh inside
     * [ConnectionVault.withConnection] right before they're sent. Null means nothing may be sent, because
     * he switched to someone else meanwhile or they can't be read.
     */
    private suspend fun freshPerson(id: ConnectionId): ReplyPerson? {
        if (selectedPerson?.id != id) return null
        val fresh = readPersonSnapshot(id).getOrElse { err ->
            personError = vaultErrorFor(err)
            return null
        }
        if (selectedPerson?.id != id) return null
        selectedPerson = fresh
        return fresh
    }

    /**
     * The AI may not want to write it as hot as [request] asks. Cooler ideas are worth more to him than
     * none, so each cooler step is tried too. Gives the answer and how hot it is.
     */
    private suspend fun askCooling(
        request: PreparedReplyRequest,
        personId: ConnectionId?,
        cooler: (ReplySpice) -> PreparedReplyRequest?,
    ): Pair<ReplyOutcome, ReplySpice> {
        var answer = repository.suggestReplies(request)
        var heat = request.spice
        while (answer.isBlocked && heat != ReplySpice.OFF && selectedPerson?.id == personId) {
            heat = ReplySpice.entries[heat.ordinal - 1]
            answer = repository.suggestReplies(cooler(heat) ?: break)
        }
        return answer to heat
    }

    /**
     * Asks for reply ideas (or profile-based openers when the chat is empty and a person is chosen)
     * with the conversation as it's shown, senders fixed by taps included. When a person is chosen,
     * their confirmed details are re-read fresh inside [ConnectionVault.withConnection] right before
     * sending, and a late answer is dropped if the owner switched to someone else in the meantime.
     */
    fun onGetReplies() {
        if (work != null) return
        val sorting = sortRequest
        if (sorting == null && request == null) return
        waitsForPerson = false
        settleRemoval()
        val targetPersonId = selectedPerson?.id
        val targetMask = maskPersonName
        // The same chat and choices again: he wants different ideas. Anything changed: start afresh.
        val shown = (outcome as? ReplyOutcome.Suggestions)?.suggestions.orEmpty().map { it.text }
        val seen = if (shown.isNotEmpty() && ideasSignature == currentSignature) (seenIdeas + shown).takeLast(MAX_SEEN) else emptyList()
        outcome = null
        ideasSignature = null
        clearLearnedFacts()
        copiedIndex = null
        savedForKeyboardIndex = null
        chatNotice = null
        personError = null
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
            // Before the person is re-read, so nothing waits between that check and sending.
            val style = styleOrNull()
            val about = aboutOrNone()
            val verifiedPerson = targetPersonId?.let { freshPerson(it) }
            if (targetPersonId != null && verifiedPerson == null) {
                work = null
                return@launch
            }

            val signatureAtSend = signatureFor(targetPersonId, targetMask)
            val prepared = buildRequestFor(verifiedPerson, targetMask, style, seen, about = about)
            if (prepared == null) {
                work = null
                return@launch
            }
            work = ChatWork.GETTING_IDEAS
            val (answer, heat) = askCooling(prepared, targetPersonId) { buildRequestFor(verifiedPerson, targetMask, style, seen, it, about) }
            val result = answer.withoutRepeats(seen)
            // Never show suggestions or learned facts if the owner switched to a different person mid-request.
            if (selectedPerson?.id != targetPersonId) {
                work = null
                return@launch
            }
            outcome = result
            cooledDown = result is ReplyOutcome.Suggestions && heat < prepared.spice
            dismissedSuggestionTips = emptyMap()
            if (result is ReplyOutcome.Suggestions) {
                ideasSignature = signatureAtSend
                seenIdeas = seen
                rememberChoices()
                // They're ready in the chat too, for as long as a chosen one would be.
                if (tucked) keyboardHandoff.offer(result.suggestions.map { it.text })
                if (targetPersonId != null && messages.isNotEmpty()) logTurn(targetPersonId)
                if (targetPersonId != null && result.learnedFacts.isNotEmpty()) {
                    learnedFactsPersonId = targetPersonId
                    learnedFacts = result.learnedFacts.map { suggested ->
                        LearnedFactItem(
                            id = ++learnedFactSeq,
                            category = FactCategory.fromKey(suggested.category) ?: FactCategory.OTHER,
                            text = suggested.text,
                        )
                    }
                }
            }
            work = null
        }
    }

    fun onCopied(index: Int) {
        copiedIndex = index
        noteAnswered()
    }

    /** He's about to answer: his tone is learned, and it's no longer his turn with this person. */
    private fun noteAnswered() {
        learnTone()
        val person = selectedPerson?.id ?: return
        if (chatSource != null) viewModelScope.launch { turns.answered(person.value) }
    }

    /** Whose turn it is, for Keep in touch: how many of his messages the chat ends with. */
    private fun logTurn(person: ConnectionId) {
        val unanswered = messages.takeLastWhile { it.speaker == Speaker.ME }.size
        viewModelScope.launch { turns.chatRead(person.value, unanswered) }
    }

    private fun learnTone() {
        val used = tone.takeIf { it != ReplyTone.CUSTOM } ?: return
        viewModelScope.launch { learning.ideaUsed(used.name) }
    }

    /**
     * Keeps the chosen suggestion for Parlance Keyboard, in memory for 10 minutes (see
     * [ReplyHandoff]), and checks whether the keyboard is ready, so the screen says what to do next.
     */
    fun onUseWithKeyboard(index: Int) {
        val suggestion = (outcome as? ReplyOutcome.Suggestions)?.suggestions?.getOrNull(index) ?: return
        keyboardHandoff.offer(suggestion.text)
        learnTone()
        savedForKeyboardIndex = index
        keyboardReadiness = keyboardSetup.readiness()
    }

    /**
     * The screen is showing again, perhaps after the owner turned on Parlance Keyboard, chose a
     * main keyboard in Settings, or confirmed details on a person's page in People: refresh quietly.
     */
    fun onScreenResumed() {
        keyboardReadiness = keyboardSetup.readiness()
        capturedConversations.takeRecording()?.let(::showRecordedChat)
        profiles.take()?.let { showProfile(it) }
        viewModelScope.launch { knowsNothingAboutHim = runCatchingUnlessCancelled { aboutUser.isUnknown() } ?: false }
        // He may have connected ChatGPT in Settings, or chosen the other one there.
        writer = writers.chosen
        viewModelScope.launch { canChooseWriter = runCatchingUnlessCancelled { writers.hasChoice() } ?: false }
        val chosen = selectedPerson?.id ?: return
        viewModelScope.launch {
            readPersonSnapshot(chosen).getOrNull()?.let { fresh ->
                if (selectedPerson?.id == chosen) selectedPerson = fresh
            }
        }
    }

    /** A chat read from a screen recording (issue #118) replaces the chat read before. The text field and the person stay. */
    private fun showRecordedChat(recorded: CapturedConversation, startingTone: Job? = null) {
        job?.cancel()
        job = null
        work = null
        sortingForIdeas = false
        settleRemoval()
        setProfileTextAside()
        readChat = ConversationParser.fromCapture(recorded.messages).takeLast(MAX_MESSAGES)
        chatSource = recorded.source
        theirName = recorded.person
        chatNames = emptyList()
        nameRoles = emptyMap()
        settledNames = emptySet()
        detectedPerson = null
        waitsForPerson = false
        origin = ChatOrigin.RECORDING
        chatNotice = null
        // Ideas for the chat read before don't fit this one.
        outcome = null
        forgetRewrites()
        copiedIndex = null
        savedForKeyboardIndex = null
        recallChoices(forProfile = false)
        // Not when some senders are still open: then he looks at who said what first.
        if (messages.isNotEmpty() && sortRequest == null) writeAtOnce(startingTone)
    }

    /** Forgets the conversation, the chosen person, screenshots, names, suggestions and any reply waiting for the keyboard. */
    fun onClear() {
        job?.cancel()
        job = null
        personJob?.cancel()
        personJob = null
        work = null
        sortingForIdeas = false
        forgetConversation()
        copiedIndex = null
        savedForKeyboardIndex = null
        keyboardHandoff.clear()
    }

    override fun onCleared() {
        // The person left the screen: drop the conversation, profile snapshot, screenshots and suggestions.
        // A reply they handed to the keyboard stays until it's used or expires, because that's why they chose it.
        forgetConversation()
    }

    fun onDraftCheckChange(text: String) {
        if (text != draftCheckText) {
            forgetRewrites()
            seenRewrites = emptyList()
        }
        draftCheckText = text
        draftCheckCopied = false
        if (text.isBlank()) dismissedDraftTips = emptySet()
    }

    fun onDraftCheckCopied() {
        draftCheckCopied = true
        val his = draftCheckText
        if (his.isNotBlank() && his != takenRewrite) viewModelScope.launch { learning.ownMessageUsed(his) }
    }

    /**
     * Has his own message, or just an idea for one, turned into messages that fit this person. The
     * chat, their profile, his confirmed details about them and his notes about himself go along, with names
     * hidden as usual. Before, only his message went, and it came back as a grammar correction (owner,
     * 2026-12-30). Tapping again gives different ones.
     *
     * @param turn which way they should go this time, or null for three different ones.
     */
    fun onRewriteDraft(turn: RewriteTurn? = null) {
        if (!state.canRewrite) return
        val draft = draftCheckText
        val targetPersonId = selectedPerson?.id
        val targetMask = maskPersonName
        val shown = (seenRewrites + draftRewrites.map { it.text }).distinct().takeLast(MAX_SEEN)
        forgetRewrites()
        personError = null
        work = ChatWork.REWRITING
        job = viewModelScope.launch {
            val style = styleOrNull()
            val about = aboutOrNone()
            val person = targetPersonId?.let { freshPerson(it) }
            if (targetPersonId != null && person == null) {
                work = null
                return@launch
            }
            suspend fun ask(seen: List<String>): ReplyOutcome {
                val build = { heat: ReplySpice ->
                    ReplyRequestBuilder.build(
                        messages = messages.mapNotNull { message -> message.speaker?.let { ConversationMessage(it, message.text) } },
                        goal = goal,
                        tone = tone,
                        count = REWRITES,
                        names = effectiveHiddenNames(person, targetMask),
                        profileFacts = person?.toProfileFacts().orEmpty() + profile,
                        writingStyle = style,
                        customTone = customTone,
                        draft = draft,
                        seenIdeas = seen,
                        fromProfile = profile.isNotEmpty(),
                        spice = heat,
                        about = about,
                        turn = turn,
                    )
                }
                return build(spice)?.let { askCooling(it, targetPersonId, build).first } ?: ReplyOutcome.Unavailable
            }
            var result = ask(shown)
            if (result is ReplyOutcome.Suggestions) {
                val first = result.suggestions
                val real = first.realRewrites(draft, shown)
                result = when {
                    real.isNotEmpty() -> result.copy(suggestions = real)
                    // Every one is his own sentence again. Once more, now that Gemini can see what he doesn't want.
                    else -> (ask((shown + first.map { it.text }).distinct().takeLast(MAX_SEEN)) as? ReplyOutcome.Suggestions)
                        ?.let { again -> again.copy(suggestions = again.suggestions.realRewrites(draft, shown).ifEmpty { again.suggestions }) }
                        ?: result
                }
            }
            // He may have changed the message, or whose chat it is, while Gemini was busy: these no longer fit.
            if (draftCheckText == draft && selectedPerson?.id == targetPersonId) {
                if (result is ReplyOutcome.Suggestions) {
                    draftRewrites = result.suggestions
                    rewrittenInsteadOf = result.insteadOf
                    seenRewrites = shown
                } else {
                    draftProblem = result
                }
            }
            work = null
        }
    }

    /** He copied rewrite [index]. The words are Gemini's, so only the tone counts as his. */
    fun onRewriteCopied(index: Int) {
        if (index !in draftRewrites.indices) return
        copiedRewrite = index
        noteAnswered()
    }

    /** Puts rewrite [index] in the box, where it's checked like anything he types. */
    fun onUseRewrite(index: Int) {
        val chosen = draftRewrites.getOrNull(index) ?: return
        takenRewrite = chosen.text
        onDraftCheckChange(chosen.text)
    }

    /** Puts idea [index] in the box, to change it by hand or have it taken further. */
    fun onEditIdea(index: Int) {
        val idea = (outcome as? ReplyOutcome.Suggestions)?.suggestions?.getOrNull(index) ?: return
        takenRewrite = idea.text
        onDraftCheckChange(idea.text)
    }

    private fun forgetRewrites() {
        draftRewrites = emptyList()
        draftProblem = null
        rewrittenInsteadOf = null
        copiedRewrite = null
    }

    fun onClearDraftCheck() {
        forgetRewrites()
        seenRewrites = emptyList()
        draftCheckText = ""
        draftCheckCopied = false
        dismissedDraftTips = emptySet()
    }

    fun onDismissDraftTip(kind: ReplyTipKind) {
        dismissedDraftTips = dismissedDraftTips + kind
    }

    fun onDismissSuggestionTip(index: Int, kind: ReplyTipKind) {
        val current = dismissedSuggestionTips[index].orEmpty()
        dismissedSuggestionTips = dismissedSuggestionTips + (index to (current + kind))
    }

    private fun forgetConversation() {
        cancelPickerProposal()
        readChat = emptyList()
        origin = null
        chatSource = null
        theirName = null
        tucked = false
        waitsForPerson = false
        sameAsLastTime = false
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
        ideasSignature = null
        beforeRemoval = null
        selectedPerson = null
        topic = null
        readProfile = emptyList()
        profileUsername = null
        profilePlatform = null
        spice = ReplySpice.OFF
        jumpToIdeas = false
        freeTimes = null
        calendarFailed = false
        takenRewrite = null
        textIsProfile = false
        leftOutOfProfile = emptySet()
        maskPersonName = true
        detectedPerson = null
        dismissedDetectedIds = emptySet()
        personPicker = null
        personError = null
        seenIdeas = emptyList()
        customTone = ""
        forgetRewrites()
        seenRewrites = emptyList()
        draftCheckText = ""
        draftCheckCopied = false
        dismissedDraftTips = emptySet()
        dismissedSuggestionTips = emptyMap()
        clearLearnedFacts()
    }

    companion object {
        /** Starting choices for this test build; the person can change both. */
        val DEFAULT_GOAL = ReplyGoal.KEEP_IT_GOING
        val DEFAULT_TONE = ReplyTone.WARM

        /** Messages kept from one reading of the screen or screenshots: the latest ones. */
        const val MAX_MESSAGES = 200
        private const val MAX_PICKER_QUERY_LENGTH = 100
        private const val MAX_SEEN = ReplyLimits.MAX_SEEN_IDEAS
        private const val REWRITES = 3
        private const val FREE_DAYS = 7
        private val PLANNING_GOALS = setOf(ReplyGoal.ASK_THEM_OUT, ReplyGoal.MAKE_PLANS)

        /** Goals worth starting from next time in the same app. The rest fit one conversation. */
        private val LASTING_GOALS = setOf(ReplyGoal.KEEP_IT_GOING, ReplyGoal.FLIRT, ReplyGoal.ASK_THEM_OUT, ReplyGoal.MAKE_PLANS)
    }
}

/**
 * Leaves out ideas that nearly repeat another one or one he has [seen]. If that would leave nothing,
 * they all stay: a repeat is better than an empty answer.
 */
internal fun ReplyOutcome.withoutRepeats(seen: List<String>): ReplyOutcome {
    if (this !is ReplyOutcome.Suggestions) return this
    val before = seen.takeLast(ReplyLimits.MAX_SEEN_IDEAS)
    val ideas = suggestions.take(ReplyLimits.MAX_SUGGESTIONS)
    val kept = similarity.dedupe(before + ideas.map { it.text }).kept.filter { it >= before.size }.map { ideas[it - before.size] }
    return if (kept.isEmpty()) this else copy(suggestions = kept)
}

/**
 * Rewrites that really are one: what's nearly [draft] again, such as his own sentence with the grammar
 * corrected, is left out, and so is what's nearly one he has [seen]. May leave nothing.
 */
internal fun List<ReplySuggestion>.realRewrites(draft: String, seen: List<String>): List<ReplySuggestion> {
    val before = listOf(draft) + seen.takeLast(ReplyLimits.MAX_SEEN_IDEAS)
    val ideas = take(MOST_COMPARED - before.size)
    return similarity.dedupe(before + ideas.map { it.text }).kept.filter { it >= before.size }.map { ideas[it - before.size] }
}

/** As many as [ReplySimilarity.dedupe] compares at once. */
private const val MOST_COMPARED = 10

/** Its key only has to last while the app runs, because nothing it makes is kept. */
private val similarity by lazy {
    ReplySimilarity(SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "HmacSHA256"))
}

/** "Saturday, December 26, 1:00 PM to 5:00 PM", in English like the rest of the request. */
internal fun FreeTime.inWords(): String {
    val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    return "${day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.US))}, ${from.format(clock)} to ${until.format(clock)}"
}

private fun ChatBubble.switched(): ChatBubble = copy(speaker = speaker?.other ?: Speaker.ME)

/**
 * Snapshot of the inputs used for the current suggestions so any edit, sender flip, removal,
 * addition, person change, masking toggle or goal/tone switch marks shown ideas as out of date.
 * [toString] hides all text.
 */
private data class RequestSignature(
    val messages: List<Pair<Speaker?, String>>,
    val goal: ReplyGoal,
    val tone: ReplyTone,
    val namesText: String,
    val personId: ConnectionId?,
    val maskPersonName: Boolean,
    val topic: String?,
    val customTone: String? = null,
    val profile: List<ProfileFact> = emptyList(),
    val freeTimes: List<FreeTime> = emptyList(),
    val spice: ReplySpice = ReplySpice.OFF,
    val writer: Writer = Writer.GEMINI,
) {
    override fun toString(): String =
        "RequestSignature(${messages.size} messages, goal=$goal, tone=$tone, person=${personId?.value}, mask=$maskPersonName)"
}

/** What [block] gives, or null when it fails. */
private inline fun <T : Any> runCatchingUnlessCancelled(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (unreadable: Exception) {
    null
}

/**
 * Runs a vault operation without letting SQLCipher's LinkageError (on JVM) or vault errors crash
 * the reply screen. Cancellation still cancels.
 */
private inline fun <T> attemptVault(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    } catch (failure: LinkageError) {
        Result.failure(failure)
    }

private fun vaultErrorFor(error: Throwable): PersonVaultError =
    if (error is VaultKeyUnavailableException) PersonVaultError.LOCKED else PersonVaultError.UNAVAILABLE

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
