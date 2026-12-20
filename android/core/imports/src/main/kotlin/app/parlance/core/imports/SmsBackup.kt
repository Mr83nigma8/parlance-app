package app.parlance.core.imports

import java.io.StringReader
import java.time.Instant
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants.*
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

object SmsBackup {
    private fun XMLStreamReader.attr(name: String) = getAttributeValue(null, name)

    private class Entry(reader: XMLStreamReader, mms: Boolean) {
        val line = reader.location.lineNumber
        val type = reader.attr(if (mms) "msg_box" else "type")
        val time = reader.attr("date")?.toLongOrNull()?.let(Instant::ofEpochMilli)
        var address = reader.attr("address")
        val parts = mutableListOf<String>()
        var media = false

        fun part(reader: XMLStreamReader) {
            when (reader.attr("ct")) {
                "text/plain" -> reader.attr("text")?.let(parts::add)
                "application/smil", null -> Unit
                else -> media = true
            }
        }

        fun finish(chat: ChatBuilder) {
            val sender = address?.takeIf { it.isNotBlank() && it != "null" }
            if (time == null || type !in listOf("1", "2") || (type == "1" && sender == null) ||
                (parts.isEmpty() && !media)
            ) {
                chat.warn(line)
                return
            }
            // The address on a sent message is the recipient. Type 2 explicitly identifies the device.
            val remote = sender?.let { chat.person(it, "address:$it") }
            val author = if (type == "2") chat.person("Sending device", "device") else remote
            val kind = if (media) MessageKind.MEDIA else MessageKind.TEXT
            chat.messages += ImportedMessage(author, time, parts.joinToString("\n"), kind)
        }
    }

    fun parse(xml: String): ImportedChat {
        val chat = ChatBuilder(Source.SMS)
        val factory = XMLInputFactory.newFactory().apply {
            setProperty(XMLInputFactory.SUPPORT_DTD, false)
            setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
            setXMLResolver { _, _, _, _ -> throw XMLStreamException("External references disabled") }
        }
        var mms: Entry? = null
        try {
            val reader = factory.createXMLStreamReader(StringReader(xml.removePrefix("\uFEFF")))
            try {
                while (reader.hasNext()) {
                    when (reader.next()) {
                        DTD, ENTITY_REFERENCE -> {
                            chat.warn(reader.location.lineNumber, Problem.UNSAFE_XML)
                            break
                        }
                        START_ELEMENT -> when (reader.localName) {
                            "sms" -> {
                                val entry = Entry(reader, false)
                                reader.attr("body")?.let(entry.parts::add)
                                entry.finish(chat)
                            }
                            "mms" -> mms = Entry(reader, true)
                            "part" -> mms?.part(reader)
                            "addr" -> if (mms?.type == "1" && reader.attr("type") == "137") {
                                reader.attr("address")?.let { mms.address = it }
                            }
                        }
                        END_ELEMENT -> if (reader.localName == "mms") {
                            mms?.finish(chat)
                            mms = null
                        }
                    }
                }
            } finally {
                reader.close()
            }
        } catch (e: XMLStreamException) {
            chat.warn(e.location?.lineNumber ?: 1)
        }
        return chat.finish()
    }
}
