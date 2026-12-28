package app.parlance.core.imports

import java.io.StringReader
import java.time.Instant
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.Locator
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.ext.DefaultHandler2

/**
 * A backup from SMS Backup & Restore. Android has this way of reading XML; the one used before exists only
 * on computers, so the import couldn't work on a phone (found and fixed 2026-12-28).
 */
object SmsBackup {
    /** The app writes an emoji as two numbers, which XML doesn't allow one by one. */
    private val twoNumbers = Regex("""&#(5[5-6][0-9]{3});&#(5[6-7][0-9]{3});""")

    private class Entry(attributes: Attributes, val line: Int, mms: Boolean) {
        val type: String? = attributes.getValue(if (mms) "msg_box" else "type")
        val time: Instant? = attributes.getValue("date")?.toLongOrNull()?.let(Instant::ofEpochMilli)
        var address: String? = attributes.getValue("address")
        val parts = mutableListOf<String>()
        var media = false

        fun part(attributes: Attributes) {
            when (attributes.getValue("ct")) {
                "text/plain" -> attributes.getValue("text")?.let(parts::add)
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

    /** No backup needs a document type, and one can point elsewhere or grow until the memory is full. */
    private class UnsafeXml : SAXException("Document types aren't read")

    private class Reader(private val chat: ChatBuilder) : DefaultHandler2() {
        private var locator: Locator? = null
        private var mms: Entry? = null
        val line: Int get() = locator?.lineNumber ?: 1

        override fun setDocumentLocator(locator: Locator?) {
            this.locator = locator
        }

        override fun startDTD(name: String?, publicId: String?, systemId: String?): Unit = throw UnsafeXml()

        override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String?): InputSource =
            throw UnsafeXml()

        override fun fatalError(problem: SAXParseException): Unit = throw problem

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
            when (nameOf(localName, qName)) {
                "sms" -> {
                    val entry = Entry(attributes, line, mms = false)
                    attributes.getValue("body")?.let(entry.parts::add)
                    entry.finish(chat)
                }
                "mms" -> mms = Entry(attributes, line, mms = true)
                "part" -> mms?.part(attributes)
                "addr" -> if (mms?.type == "1" && attributes.getValue("type") == "137") {
                    attributes.getValue("address")?.let { mms?.address = it }
                }
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            if (nameOf(localName, qName) == "mms") {
                mms?.finish(chat)
                mms = null
            }
        }

        private fun nameOf(localName: String?, qName: String?) = qName?.ifEmpty { null } ?: localName
    }

    fun parse(xml: String): ImportedChat {
        val chat = ChatBuilder(Source.SMS)
        val reader = Reader(chat)
        try {
            SAXParserFactory.newInstance().newSAXParser().xmlReader.run {
                contentHandler = reader
                errorHandler = reader
                entityResolver = reader
                setProperty("http://xml.org/sax/properties/lexical-handler", reader)
                parse(InputSource(StringReader(withEmoji(xml.removePrefix("\uFEFF")))))
            }
        } catch (_: UnsafeXml) {
            chat.warn(reader.line, Problem.UNSAFE_XML)
        } catch (broken: SAXException) {
            // What came before it is kept.
            chat.warn((broken as? SAXParseException)?.lineNumber ?: reader.line)
        }
        return chat.finish()
    }

    private fun withEmoji(xml: String): String = twoNumbers.replace(xml) { found ->
        val high = found.groupValues[1].toInt().toChar()
        val low = found.groupValues[2].toInt().toChar()
        if (high.isHighSurrogate() && low.isLowSurrogate()) "$high$low" else found.value
    }
}
