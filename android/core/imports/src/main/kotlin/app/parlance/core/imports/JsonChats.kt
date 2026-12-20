package app.parlance.core.imports

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

object JsonChats {
    /** Read one Telegram Desktop conversation, with a zone for timestamps lacking an offset. */
    fun telegram(input: String, zone: ZoneId): ImportedChat {
        val chat = ChatBuilder(Source.TELEGRAM)
        read(input, chat) { obj, line ->
            val time = obj.value("date_unixtime")?.toLongOrNull()?.let(Instant::ofEpochSecond)
                ?: obj.value("date")?.let { parseTime(it, zone) }
            val service = obj.value("type") == "service"
            val name = obj.value("from")
            if (time == null || (!service && name.isNullOrBlank())) {
                chat.warn(line)
                return@read
            }
            val text = when (val field = obj["text"]) {
                is JsonArray -> field.joinToString("") { part ->
                    if (part is JsonObject) part.value("text").orEmpty() else part.stringValue().orEmpty()
                }
                else -> field.stringValue().orEmpty()
            }
            val kind = when {
                service -> MessageKind.SYSTEM
                obj.has("photo", "file", "media_type", "sticker_emoji", "thumbnail") -> MessageKind.MEDIA
                text.isNotEmpty() -> MessageKind.TEXT
                else -> {
                    chat.warn(line)
                    return@read
                }
            }
            val sender = if (service) null else chat.person(name!!, obj.value("from_id") ?: "name:$name")
            chat.messages += ImportedMessage(
                sender, time, text, kind, obj.has("edited", "edited_unixtime"),
                reply = obj.has("reply_to_message_id"), forwarded = obj.has("forwarded_from", "forwarded_from_id"),
            )
        }
        return chat.finish()
    }

    /** Pass parts of a single thread together. Each part's warning numbers start at line one. */
    fun meta(source: Source, parts: List<String>): ImportedChat {
        require(source == Source.INSTAGRAM || source == Source.MESSENGER)
        val chat = ChatBuilder(source)
        for (part in parts) {
            read(part, chat, participants = { chat.person(repair(it)) }) { obj, line ->
                val time = obj.value("timestamp_ms")?.toLongOrNull()?.let(Instant::ofEpochMilli)
                val name = obj.value("sender_name")
                val kind = when {
                    obj.value("is_unsent") == "true" -> MessageKind.DELETED
                    listOf("photos", "videos", "audio_files", "files", "gifs").any {
                        (obj[it] as? JsonArray)?.isNotEmpty() == true
                    } || obj.has("sticker") -> MessageKind.MEDIA
                    obj.has("content") -> MessageKind.TEXT
                    else -> null
                }
                if (time == null || name.isNullOrBlank() || kind == null) {
                    chat.warn(line)
                    return@read
                }
                val text = if (kind == MessageKind.DELETED) "" else repair(obj.value("content").orEmpty())
                chat.messages += ImportedMessage(
                    chat.person(repair(name)), time, text, kind, obj.value("is_edited") == "true",
                    reply = obj.has("replied_to_message"),
                )
            }
        }
        return chat.finish()
    }

    private fun parseTime(text: String, zone: ZoneId): Instant = try {
        OffsetDateTime.parse(text).toInstant()
    } catch (_: DateTimeException) {
        LocalDateTime.parse(text).atZone(zone).toInstant()
    }

    private fun JsonObject.has(vararg keys: String) = keys.any { this[it] != null && this[it] != JsonNull }
    private fun JsonObject.value(key: String) = this[key].stringValue()
    private fun JsonElement?.stringValue() = (this as? JsonPrimitive)?.takeUnless { it == JsonNull }?.content

    // Only reverse complete, valid UTF-8 sequences. Leave normal Unicode in the same string alone.
    private val escaped = Regex("""[\u00c2-\u00df][\u0080-\u00bf]|[\u00e0-\u00ef][\u0080-\u00bf]{2}|[\u00f0-\u00f4][\u0080-\u00bf]{3}""")
    private fun repair(text: String) = escaped.replace(text) {
        val bytes = it.value.toByteArray(Charsets.ISO_8859_1)
        val decoded = bytes.toString(Charsets.UTF_8)
        if (decoded.toByteArray().contentEquals(bytes)) decoded else it.value
    }

    // Keep diagnostics independent of parser exception strings, which can contain input data.
    private fun read(
        input: String,
        chat: ChatBuilder,
        participants: (String) -> Unit = {},
        consume: (JsonObject, Int) -> Unit,
    ) {
        val source = input.removePrefix("\uFEFF")
        val root = try {
            Json.parseToJsonElement(source) as? JsonObject
        } catch (e: IllegalArgumentException) {
            val offset = Regex("offset (\\d+)").find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 0
            chat.warn(1 + source.take(offset.coerceAtMost(source.length)).count { it == '\n' })
            return
        }
        val messages = root?.get("messages") as? JsonArray
        if (messages == null) {
            chat.warn(1)
            return
        }
        (root["participants"] as? JsonArray)?.forEach {
            (it as? JsonObject)?.value("name")?.takeIf(String::isNotBlank)?.let(participants)
        }
        val lines = messageLines(source)
        messages.forEachIndexed { index, element ->
            val line = lines.getOrNull(index) ?: 1
            if (element !is JsonObject) chat.warn(line)
            else try {
                consume(element, line)
            } catch (_: DateTimeException) {
                chat.warn(line)
            }
        }
    }

    /** The JSON tree drops line numbers. Track top-level messages array elements, ignoring quoted braces. */
    private fun messageLines(source: String): List<Int> {
        val lines = mutableListOf<Int>()
        var line = 1
        var depth = 0
        var quote = -1
        var escaped = false
        var messages = false
        var inArray = false
        var start = false
        for ((index, c) in source.withIndex()) {
            if (c == '\n') line++
            if (quote >= 0) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') {
                    if (depth == 1) messages = source.substring(quote + 1, index) == "messages"
                    quote = -1
                }
                continue
            }
            if (inArray && depth == 2 && start && !c.isWhitespace() && c != ']') {
                lines += line
                start = false
            }
            when (c) {
                '"' -> quote = index
                '{', '[' -> {
                    if (depth == 1 && c == '[' && messages) {
                        inArray = true
                        start = true
                    }
                    depth++
                }
                ',', ':' -> if (inArray && depth == 2 && c == ',') start = true
                '}', ']' -> {
                    depth--
                    if (depth == 1 && inArray) return lines
                }
            }
        }
        return lines
    }
}
