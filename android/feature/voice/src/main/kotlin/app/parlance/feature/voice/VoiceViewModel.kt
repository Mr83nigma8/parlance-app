package app.parlance.feature.voice

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.parlance.core.common.StyleHandoff
import app.parlance.core.imports.ImportedChat
import app.parlance.core.imports.Source
import app.parlance.core.voice.VoiceStyleAnalyzer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

/** Plain-language feedback notices shown on the screen. Holds counts/enums only, never message text. */
internal sealed interface VoiceNotice {
    data class Learned(val messageCount: Int) : VoiceNotice
    data object NothingToLearn : VoiceNotice
    data object FileTooLarge : VoiceNotice
    data object FileUnsafeXml : VoiceNotice
    data object FileUnsupported : VoiceNotice
    data object FileReadFailed : VoiceNotice
    data object NoFilePicker : VoiceNotice
    data object SaveFailed : VoiceNotice
    data object StyleNameInvalid : VoiceNotice
    data object TooManyStyles : VoiceNotice
    data object StyleDeleted : VoiceNotice
    data object AllDeleted : VoiceNotice
    data object DeleteFailed : VoiceNotice
}

/** One participant found in an exported chat file. [toString] omits the participant's name. */
internal data class ImportParticipantChoice(
    val id: String,
    val displayName: String,
    val textMessageCount: Int,
) {
    override fun toString(): String = "ImportParticipantChoice(messages=$textMessageCount)"
}

/**
 * In-memory pending chat import waiting for the owner to answer "Which one is you?".
 * Never persisted, never auto-selected, and dropped as soon as learning finishes or cancels.
 */
internal class PendingChatImport(
    val chat: ImportedChat,
    val source: Source,
    val participants: List<ImportParticipantChoice>,
    val selectedParticipantId: String? = null,
) {
    fun withSelected(participantId: String): PendingChatImport =
        PendingChatImport(chat, source, participants, selectedParticipantId = participantId)

    override fun toString(): String =
        "PendingChatImport(source=$source, participants=${participants.size}, chosen=${selectedParticipantId != null})"
}

/**
 * State and actions for X Voice (issue #142).
 *
 * Privacy invariants:
 * - Pasted messages and pending imported chats live only in memory here (never in saved state,
 *   never logged, never in `toString()`), and are cleared immediately after `:core:voice` analyzes them.
 * - Only aggregate style profiles are written to the encrypted no-backup store.
 * - Folding or unfolding keeps this ViewModel, so nothing typed or chosen is lost.
 */
@HiltViewModel
internal class VoiceViewModel @Inject constructor(
    private val repository: VoiceStyleRepository,
    private val fileReader: VoiceChatFileReader,
    private val recorded: StyleHandoff,
) : ViewModel() {

    private val draftStyleLabels = mutableMapOf<String, String>()

    var loaded by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var storageUnreadable by mutableStateOf(false)
        private set
    /** He lets Parlance learn from the replies he uses. */
    var learnFromUse by mutableStateOf(false)
        private set
    private var usedTones: Map<String, Int> = emptyMap()

    var paused by mutableStateOf(false)
        private set
    var styles by mutableStateOf<List<StoredVoiceStyle>>(emptyList())
        private set
    var selectedStyleKey by mutableStateOf(VoicePresets.DATING_KEY)
        private set
    var addingCustomStyle by mutableStateOf(false)
        private set
    var customStyleDraft by mutableStateOf("")
        private set
    var pastedText by mutableStateOf("")
        private set
    var pendingImport by mutableStateOf<PendingChatImport?>(null)
        private set
    var notice by mutableStateOf<VoiceNotice?>(null)
        private set
    var confirmDeleteStyleKey by mutableStateOf<String?>(null)
        private set
    var confirmDeleteAll by mutableStateOf(false)
        private set

    init {
        refresh()
    }

    /** Currently selected style if saved, or null if no messages have been learned for it yet. */
    val selectedStyle: StoredVoiceStyle?
        get() = styles.firstOrNull { it.key == selectedStyleKey }

    /** Display label for the currently selected style (even before its first messages are added). */
    val selectedStyleLabel: String
        get() = selectedStyle?.label
            ?: draftStyleLabels[selectedStyleKey]
            ?: VoicePresets.defaultLabelForKey(selectedStyleKey)

    /** Available style tabs: Dating, Friends, plus any custom styles the owner created. */
    fun availableStyleTabs(): List<Pair<String, String>> {
        val tabs = linkedMapOf(
            VoicePresets.DATING_KEY to VoicePresets.DATING_LABEL,
            VoicePresets.FRIENDS_KEY to VoicePresets.FRIENDS_LABEL,
        )
        for (style in styles) {
            tabs.putIfAbsent(style.key, style.label)
        }
        if (selectedStyleKey !in tabs) {
            tabs[selectedStyleKey] = selectedStyleLabel
        }
        return tabs.entries.map { it.key to it.value }
    }

    fun refresh() {
        viewModelScope.launch {
            val library = repository.load()
            if (library == null) {
                storageUnreadable = true
                loaded = true
                return@launch
            }
            storageUnreadable = false
            paused = library.paused
            learnFromUse = library.learnFromUse
            usedTones = library.usedTones
            styles = library.styles
            selectedStyleKey = library.activeStyleKey
                ?.takeIf { it.isNotBlank() }
                ?: library.styles.firstOrNull()?.key
                ?: VoicePresets.DATING_KEY
            loaded = true
        }
    }

    fun selectStyle(key: String) {
        val normalized = VoicePresets.normalizeKey(key)
        if (normalized.isEmpty()) return
        selectedStyleKey = normalized
        notice = null
        if (styles.any { it.key == normalized } && !storageUnreadable) {
            persistLibrary(
                StoredVoiceLibrary(
                    paused = paused,
                    learnFromUse = learnFromUse,
                    usedTones = usedTones,
                    activeStyleKey = normalized,
                    styles = styles,
                ),
            )
        }
    }

    fun openAddCustomStyle() {
        addingCustomStyle = true
        customStyleDraft = ""
        notice = null
    }

    fun cancelAddCustomStyle() {
        addingCustomStyle = false
        customStyleDraft = ""
    }

    fun onCustomStyleDraftChanged(text: String) {
        customStyleDraft = text.take(VoicePresets.MAX_STYLE_NAME_LENGTH)
    }

    fun confirmCustomStyle() {
        val cleaned = customStyleDraft.trim()
        val key = VoicePresets.normalizeKey(cleaned)
        if (key.isEmpty() || cleaned.length > VoicePresets.MAX_STYLE_NAME_LENGTH) {
            notice = VoiceNotice.StyleNameInvalid
            return
        }
        if (styles.none { it.key == key } && styles.size >= VoicePresets.MAX_STYLES) {
            notice = VoiceNotice.TooManyStyles
            return
        }
        draftStyleLabels[key] = cleaned
        selectedStyleKey = key
        addingCustomStyle = false
        customStyleDraft = ""
        notice = null
    }

    fun onPastedTextChanged(text: String) {
        pastedText = text
    }

    fun learnFromPastedText() {
        if (busy || storageUnreadable) return
        val messages = VoiceChatParser.parsePastedMessages(pastedText)
        if (messages.isEmpty()) {
            notice = VoiceNotice.NothingToLearn
            return
        }
        learnFrom(messages, onSaved = { pastedText = "" })
    }

    /** Records which style launched the screen recording so recreation or tab changes never teach another style. */
    fun onStartRecording() {
        recorded.prepareStyle(selectedStyleKey, selectedStyleLabel)
    }

    /** His own messages from a screen recording, once he comes back from checking it. Never kept. */
    fun learnFromRecording() {
        if (!loaded || busy || storageUnreadable) return
        val delivery = recorded.takeDelivery()
        if (delivery == null) {
            recorded.clearPreparedStyle()
            return
        }
        val messages = delivery.messages.take(VoiceChatParser.MAX_MESSAGES_PER_ANALYSIS)
        if (messages.isEmpty()) return
        val targetKey = delivery.styleKey?.let(VoicePresets::normalizeKey)?.takeIf { it.isNotEmpty() } ?: selectedStyleKey
        val targetLabel = delivery.styleLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: styles.firstOrNull { it.key == targetKey }?.label
            ?: draftStyleLabels[targetKey]
            ?: VoicePresets.defaultLabelForKey(targetKey)
        if (styles.none { it.key == targetKey }) {
            draftStyleLabels[targetKey] = targetLabel
        }
        selectedStyleKey = targetKey
        learnFrom(messages, targetKey = targetKey, targetLabel = targetLabel)
    }

    private fun learnFrom(
        messages: List<String>,
        targetKey: String = selectedStyleKey,
        targetLabel: String = selectedStyleLabel,
        onSaved: () -> Unit = {},
    ) {
        busy = true
        notice = null
        viewModelScope.launch {
            try {
                val saved = analyzeAndSave(targetKey, targetLabel, messages)
                if (saved) {
                    onSaved()
                    notice = VoiceNotice.Learned(messages.size)
                } else if (notice == null) {
                    notice = VoiceNotice.SaveFailed
                }
            } finally {
                busy = false
            }
        }
    }

    fun onImportFilePicked(uri: Uri) {
        if (busy || storageUnreadable) return
        busy = true
        notice = null
        pendingImport = null
        viewModelScope.launch {
            try {
                when (val result = fileReader.read(uri)) {
                    is ChatImportReadResult.Parsed -> {
                        val counts = VoiceChatParser.textCountsByParticipantId(result.chat)
                        val choices = result.chat.participants.mapNotNull { participant ->
                            val count = counts[participant.id] ?: 0
                            if (count > 0) {
                                ImportParticipantChoice(
                                    id = participant.id,
                                    displayName = participant.name,
                                    textMessageCount = count,
                                )
                            } else {
                                null
                            }
                        }.sortedByDescending { it.textMessageCount }

                        if (choices.isEmpty()) {
                            notice = VoiceNotice.FileUnsupported
                        } else {
                            // Never guess which participant is the owner: selectedParticipantId starts null.
                            pendingImport = PendingChatImport(
                                chat = result.chat,
                                source = result.chat.source,
                                participants = choices,
                                selectedParticipantId = null,
                            )
                        }
                    }

                    ChatImportReadResult.TooLarge -> notice = VoiceNotice.FileTooLarge
                    ChatImportReadResult.UnsafeXml -> notice = VoiceNotice.FileUnsafeXml
                    ChatImportReadResult.EmptyOrUnsupported -> notice = VoiceNotice.FileUnsupported
                    ChatImportReadResult.ReadFailed -> notice = VoiceNotice.FileReadFailed
                }
            } finally {
                busy = false
            }
        }
    }

    fun onNoFilePickerAvailable() {
        notice = VoiceNotice.NoFilePicker
    }

    fun selectImportParticipant(participantId: String) {
        val current = pendingImport ?: return
        if (current.participants.none { it.id == participantId }) return
        pendingImport = current.withSelected(participantId)
    }

    fun confirmImportParticipant() {
        val current = pendingImport ?: return
        val chosenId = current.selectedParticipantId ?: return
        if (busy || storageUnreadable) return

        val myMessages = VoiceChatParser.extractOwnerTextMessages(current.chat, chosenId)
        if (myMessages.isEmpty()) {
            pendingImport = null
            notice = VoiceNotice.NothingToLearn
            return
        }

        val targetKey = selectedStyleKey
        val targetLabel = selectedStyleLabel
        busy = true
        notice = null
        viewModelScope.launch {
            try {
                val saved = analyzeAndSave(targetKey, targetLabel, myMessages)
                // Always drop the imported chat from memory immediately after processing.
                pendingImport = null
                notice = if (saved) VoiceNotice.Learned(myMessages.size) else VoiceNotice.SaveFailed
            } finally {
                busy = false
            }
        }
    }

    fun cancelImport() {
        pendingImport = null
    }

    fun removeTrait(styleKey: String, trait: VoiceTraitKey) {
        if (busy || storageUnreadable) return
        val current = styles.firstOrNull { it.key == styleKey } ?: return
        val updatedStyle = current.copy(suppressedTraits = current.suppressedTraits + trait)
        val updatedList = styles.map { if (it.key == styleKey) updatedStyle else it }
        persistLibrary(
            StoredVoiceLibrary(
                paused = paused,
                learnFromUse = learnFromUse,
                usedTones = usedTones,
                activeStyleKey = selectedStyleKey,
                styles = updatedList,
            ),
            onSuccess = { styles = updatedList },
        )
    }

    fun restoreTraits(styleKey: String) {
        if (busy || storageUnreadable) return
        val current = styles.firstOrNull { it.key == styleKey } ?: return
        val updatedStyle = current.copy(suppressedTraits = emptySet())
        val updatedList = styles.map { if (it.key == styleKey) updatedStyle else it }
        persistLibrary(
            StoredVoiceLibrary(
                paused = paused,
                learnFromUse = learnFromUse,
                usedTones = usedTones,
                activeStyleKey = selectedStyleKey,
                styles = updatedList,
            ),
            onSuccess = { styles = updatedList },
        )
    }

    /** Off also forgets which tones he used. What was learned about his writing stays, like the rest of the style. */
    fun toggleLearnFromUse(learn: Boolean) {
        if (busy || storageUnreadable) return
        val tones = if (learn) usedTones else emptyMap()
        val updated = StoredVoiceLibrary(
            paused = paused, activeStyleKey = selectedStyleKey, styles = styles, learnFromUse = learn, usedTones = tones,
        )
        persistLibrary(updated, onSuccess = {
            learnFromUse = learn
            usedTones = tones
        })
    }

    fun togglePaused(newPaused: Boolean) {
        if (busy || storageUnreadable) return
        val updated = StoredVoiceLibrary(
            paused = newPaused,
            learnFromUse = learnFromUse,
            usedTones = usedTones,
            activeStyleKey = selectedStyleKey,
            styles = styles,
        )
        persistLibrary(updated, onSuccess = { paused = newPaused })
    }

    fun requestDeleteStyle(styleKey: String) {
        if (styles.any { it.key == styleKey }) {
            confirmDeleteStyleKey = styleKey
        }
    }

    fun dismissDeleteStyle() {
        confirmDeleteStyleKey = null
    }

    fun confirmDeleteStyle() {
        val targetKey = confirmDeleteStyleKey ?: return
        confirmDeleteStyleKey = null
        if (busy || storageUnreadable) return

        val remaining = styles.filterNot { it.key == targetKey }
        val nextActive = when {
            remaining.isEmpty() -> null
            selectedStyleKey == targetKey -> remaining.first().key
            else -> selectedStyleKey
        }
        val library = StoredVoiceLibrary(
            paused = paused,
            learnFromUse = learnFromUse,
            usedTones = usedTones,
            activeStyleKey = nextActive,
            styles = remaining,
        )
        busy = true
        viewModelScope.launch {
            try {
                val ok = repository.save(library)
                if (ok) {
                    styles = remaining
                    if (selectedStyleKey == targetKey) {
                        selectedStyleKey = nextActive ?: VoicePresets.DATING_KEY
                    }
                    notice = VoiceNotice.StyleDeleted
                } else {
                    notice = VoiceNotice.SaveFailed
                }
            } finally {
                busy = false
            }
        }
    }

    fun requestDeleteAll() {
        confirmDeleteAll = true
    }

    fun dismissDeleteAll() {
        confirmDeleteAll = false
    }

    fun confirmDeleteAll() {
        confirmDeleteAll = false
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val ok = repository.deleteAll()
                if (ok) {
                    styles = emptyList()
                    paused = false
                    learnFromUse = false
                    usedTones = emptyMap()
                    storageUnreadable = false
                    selectedStyleKey = VoicePresets.DATING_KEY
                    pastedText = ""
                    pendingImport = null
                    notice = VoiceNotice.AllDeleted
                } else {
                    notice = VoiceNotice.DeleteFailed
                }
            } finally {
                busy = false
            }
        }
    }

    private suspend fun analyzeAndSave(
        key: String,
        label: String,
        messages: List<String>,
    ): Boolean {
        val incoming = VoiceStyleAnalyzer.analyze(messages, context = key)
        if (incoming.messageCount == 0) return false

        val existing = styles.firstOrNull { it.key == key }
        if (existing == null && styles.size >= VoicePresets.MAX_STYLES) {
            notice = VoiceNotice.TooManyStyles
            return false
        }

        val combinedProfile = if (existing != null && existing.profile.messageCount > 0) {
            val existingProfile = existing.toStyleProfile()
            val total = existingProfile.messageCount + incoming.messageCount
            val incomingWeight = incoming.messageCount.toDouble() / total.toDouble()
            existingProfile.blendWith(incoming, otherWeight = incomingWeight, context = key)
        } else {
            incoming
        }

        val updatedStyle = StoredVoiceStyle(
            key = key,
            label = existing?.label ?: label,
            profile = StoredStyleProfile.from(combinedProfile),
            suppressedTraits = existing?.suppressedTraits ?: emptySet(),
        )
        val updatedStyles = if (existing != null) {
            styles.map { if (it.key == key) updatedStyle else it }
        } else {
            styles + updatedStyle
        }

        val library = StoredVoiceLibrary(
            paused = paused,
            learnFromUse = learnFromUse,
            usedTones = usedTones,
            activeStyleKey = key,
            styles = updatedStyles,
        )
        val saved = repository.save(library)
        if (saved) {
            styles = updatedStyles
            selectedStyleKey = key
        }
        return saved
    }

    private fun persistLibrary(
        library: StoredVoiceLibrary,
        onSuccess: () -> Unit = {},
    ) {
        viewModelScope.launch {
            val saved = repository.save(library)
            if (saved) {
                onSuccess()
            } else {
                notice = VoiceNotice.SaveFailed
            }
        }
    }

    override fun toString(): String =
        "VoiceViewModel(loaded=$loaded, styles=${styles.size}, paused=$paused, pendingImport=${pendingImport != null})"
}
