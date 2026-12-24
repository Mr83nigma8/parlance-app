package app.parlance.feature.voice

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.parlance.core.imports.ImportedChat
import app.parlance.core.imports.JsonChats
import app.parlance.core.imports.MessageKind
import app.parlance.core.imports.Problem
import app.parlance.core.imports.Side
import app.parlance.core.imports.SmsBackup
import app.parlance.core.imports.Source
import app.parlance.core.imports.WhatsApp
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Outcome of opening and parsing one user-picked exported chat file in memory. */
internal sealed interface ChatImportReadResult {
    data class Parsed(val chat: ImportedChat) : ChatImportReadResult {
        override fun toString(): String = "ChatImportReadResult.Parsed(messages=${chat.messages.size})"
    }

    data object TooLarge : ChatImportReadResult {
        override fun toString(): String = "ChatImportReadResult.TooLarge"
    }

    data object UnsafeXml : ChatImportReadResult {
        override fun toString(): String = "ChatImportReadResult.UnsafeXml"
    }

    data object EmptyOrUnsupported : ChatImportReadResult {
        override fun toString(): String = "ChatImportReadResult.EmptyOrUnsupported"
    }

    data object ReadFailed : ChatImportReadResult {
        override fun toString(): String = "ChatImportReadResult.ReadFailed"
    }
}

/** Reads an exported chat chosen through Android's document picker without copying or saving it. */
internal interface VoiceChatFileReader {
    suspend fun read(uri: Uri): ChatImportReadResult
}

/**
 * Parses an exported chat file text in memory with `:core:imports` (WhatsApp `.txt`, Telegram
 * `.json`, Instagram / Messenger `.json`, or SMS Backup `.xml`). Never guesses the owner.
 */
internal object VoiceChatParser {
    const val MAX_IMPORT_BYTES = 10 * 1024 * 1024
    const val MAX_MESSAGES_PER_ANALYSIS = 5_000

    /** Splits pasted text into individual non-blank messages written by the owner. */
    fun parsePastedMessages(raw: String): List<String> = raw
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(MAX_MESSAGES_PER_ANALYSIS)
        .toList()

    /** Auto-detects format from file content (and optional display name hint) and parses in memory. */
    fun parse(
        content: String,
        displayNameHint: String? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ChatImportReadResult {
        val cleaned = content.removePrefix("\uFEFF")
        val trimmed = cleaned.trimStart()
        if (trimmed.isEmpty()) return ChatImportReadResult.EmptyOrUnsupported

        val chat = when {
            trimmed.startsWith("{") || trimmed.startsWith("[") -> parseJson(cleaned, displayNameHint, zone)
            trimmed.startsWith("<") -> {
                val parsed = SmsBackup.parse(cleaned)
                if (parsed.warnings.any { it.problem == Problem.UNSAFE_XML }) {
                    return ChatImportReadResult.UnsafeXml
                }
                parsed
            }
            else -> WhatsApp.parse(cleaned, zone)
        } ?: return ChatImportReadResult.EmptyOrUnsupported

        val hasTextByParticipant = chat.messages.any {
            it.sender != null && it.kind == MessageKind.TEXT && it.text.isNotBlank()
        }
        return if (hasTextByParticipant && chat.participants.isNotEmpty()) {
            ChatImportReadResult.Parsed(chat)
        } else {
            ChatImportReadResult.EmptyOrUnsupported
        }
    }

    /** Counts non-blank text messages per participant in [chat], preserving participant identity. */
    fun textCountsByParticipantId(chat: ImportedChat): Map<String, Int> {
        val counts = LinkedHashMap<String, Int>()
        for (message in chat.messages) {
            val sender = message.sender ?: continue
            if (message.kind == MessageKind.TEXT && message.text.isNotBlank()) {
                counts[sender.id] = (counts[sender.id] ?: 0) + 1
            }
        }
        return counts
    }

    /**
     * Extracts ONLY text messages authored by the owner-confirmed participant [ownerId].
     * Never guesses or falls back to another participant.
     */
    fun extractOwnerTextMessages(chat: ImportedChat, ownerId: String): List<String> {
        val owner = chat.participants.firstOrNull { it.id == ownerId } ?: return emptyList()
        return chat.mapOwner(owner)
            .asSequence()
            .filter { it.side == Side.ME && it.message.kind == MessageKind.TEXT && it.message.text.isNotBlank() }
            .map { it.message.text.trim() }
            .take(MAX_MESSAGES_PER_ANALYSIS)
            .toList()
    }

    private fun parseJson(
        content: String,
        displayNameHint: String?,
        zone: ZoneId,
    ): ImportedChat? {
        val root = try {
            Json.parseToJsonElement(content) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null

        val lowerHint = displayNameHint.orEmpty().lowercase(Locale.ROOT)
        val hasParticipants = "participants" in root
        val metaSource = if ("insta" in lowerHint) Source.INSTAGRAM else Source.MESSENGER

        if (hasParticipants) {
            val meta = JsonChats.meta(metaSource, listOf(content))
            if (meta.messages.isNotEmpty()) return meta
        }

        val telegram = JsonChats.telegram(content, zone)
        if (telegram.messages.isNotEmpty()) return telegram

        if (!hasParticipants) {
            val meta = JsonChats.meta(metaSource, listOf(content))
            if (meta.messages.isNotEmpty()) return meta
        }

        return null
    }
}

/** Reads a document picked via Android's Storage Access Framework directly into memory. */
internal class AndroidVoiceChatFileReader(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) : VoiceChatFileReader {

    override suspend fun read(uri: Uri): ChatImportReadResult = withContext(io) {
        val resolver = context.contentResolver
        val displayName = queryDisplayName(uri)
        val bytes = try {
            resolver.openInputStream(uri)?.use { stream ->
                readBounded(stream, VoiceChatParser.MAX_IMPORT_BYTES)
            } ?: return@withContext ChatImportReadResult.ReadFailed
        } catch (_: IOException) {
            return@withContext ChatImportReadResult.ReadFailed
        } catch (_: SecurityException) {
            return@withContext ChatImportReadResult.ReadFailed
        }

        if (bytes == null) return@withContext ChatImportReadResult.TooLarge
        val text = bytes.decodeToString()
        bytes.fill(0)
        VoiceChatParser.parse(text, displayNameHint = displayName, zone = zone())
    }

    private fun queryDisplayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    } catch (_: RuntimeException) {
        null
    }

    private fun readBounded(stream: java.io.InputStream, maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }
}
