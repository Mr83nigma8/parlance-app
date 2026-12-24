package app.parlance.feature.voice

import app.parlance.core.imports.Source
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. All chat exports use invented names (Maren Solberg, Dorian Hale). */
class VoiceFileImportTest {

    private val utc = ZoneOffset.UTC

    @Test
    fun parsesWhatsAppExportAndExtractsOnlyConfirmedOwnerMessages() {
        val raw = """
            12/20/26, 9:00 PM - Maren Solberg: hey are we still on for ramen haha
            12/20/26, 9:01 PM - Dorian Hale: Yes! Meet you at the corner place.
            12/20/26, 9:02 PM - Maren Solberg: <Media omitted>
            12/20/26, 9:03 PM - Maren Solberg: awesome see you in 10
        """.trimIndent()

        val result = VoiceChatParser.parse(raw, displayNameHint = "WhatsApp Chat.txt", zone = utc)
        assertTrue(result is ChatImportReadResult.Parsed)
        val chat = (result as ChatImportReadResult.Parsed).chat
        assertEquals(Source.WHATSAPP, chat.source)

        val maren = chat.participants.first { it.name == "Maren Solberg" }
        val dorian = chat.participants.first { it.name == "Dorian Hale" }
        val counts = VoiceChatParser.textCountsByParticipantId(chat)
        assertEquals(2, counts[maren.id])
        assertEquals(1, counts[dorian.id])

        val marenOnly = VoiceChatParser.extractOwnerTextMessages(chat, maren.id)
        assertEquals(
            listOf("hey are we still on for ramen haha", "awesome see you in 10"),
            marenOnly,
        )
    }

    @Test
    fun parsesTelegramJsonExportAndKeepsOnlySelectedParticipant() {
        val raw = """
            {
              "name": "Dorian Hale",
              "type": "personal_chat",
              "messages": [
                {"id": 1, "type": "message", "date_unixtime": "1734700000", "from": "Maren Solberg", "from_id": "user1", "text": "hey wanna walk by the lake"},
                {"id": 2, "type": "message", "date_unixtime": "1734700060", "from": "Dorian Hale", "from_id": "user2", "text": "Sounds lovely"},
                {"id": 3, "type": "message", "date_unixtime": "1734700120", "from": "Maren Solberg", "from_id": "user1", "text": "cool bringing tea"}
              ]
            }
        """.trimIndent()

        val result = VoiceChatParser.parse(raw, displayNameHint = "result.json", zone = utc)
        assertTrue(result is ChatImportReadResult.Parsed)
        val chat = (result as ChatImportReadResult.Parsed).chat
        assertEquals(Source.TELEGRAM, chat.source)
        val marenMessages = VoiceChatParser.extractOwnerTextMessages(chat, "user1")
        assertEquals(listOf("hey wanna walk by the lake", "cool bringing tea"), marenMessages)
    }

    @Test
    fun parsesMetaInstagramJsonExport() {
        val raw = """
            {
              "participants": [{"name": "Maren Solberg"}, {"name": "Dorian Hale"}],
              "messages": [
                {"sender_name": "Dorian Hale", "timestamp_ms": 1734700120000, "content": "Loved that gallery"},
                {"sender_name": "Maren Solberg", "timestamp_ms": 1734700000000, "content": "same the sculpture room was wild"}
              ]
            }
        """.trimIndent()

        val result = VoiceChatParser.parse(raw, displayNameHint = "instagram_message_1.json", zone = utc)
        assertTrue(result is ChatImportReadResult.Parsed)
        val chat = (result as ChatImportReadResult.Parsed).chat
        assertEquals(Source.INSTAGRAM, chat.source)
        val maren = chat.participants.first { it.name == "Maren Solberg" }
        assertEquals(listOf("same the sculpture room was wild"), VoiceChatParser.extractOwnerTextMessages(chat, maren.id))
    }

    @Test
    fun parsesSmsBackupXmlExportAndRejectsUnsafeXml() {
        val smsXml = """
            <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
            <smses count="2">
              <sms address="+15550199" date="1734700000000" type="2" body="hey running five min late" />
              <sms address="+15550199" date="1734700060000" type="1" body="No rush at all" />
            </smses>
        """.trimIndent()

        val result = VoiceChatParser.parse(smsXml, displayNameHint = "sms.xml", zone = utc)
        assertTrue(result is ChatImportReadResult.Parsed)
        val chat = (result as ChatImportReadResult.Parsed).chat
        assertEquals(Source.SMS, chat.source)
        val device = chat.participants.first { it.id == "device" }
        assertEquals(listOf("hey running five min late"), VoiceChatParser.extractOwnerTextMessages(chat, device.id))

        val unsafeXml = """
            <?xml version="1.0"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <smses><sms address="+15550199" date="1734700000000" type="2" body="&xxe;" /></smses>
        """.trimIndent()
        assertEquals(ChatImportReadResult.UnsafeXml, VoiceChatParser.parse(unsafeXml, zone = utc))
    }

    @Test
    fun rejectsEmptyAndUnrecognizedFiles() {
        assertEquals(ChatImportReadResult.EmptyOrUnsupported, VoiceChatParser.parse("", zone = utc))
        assertEquals(ChatImportReadResult.EmptyOrUnsupported, VoiceChatParser.parse("   \n\t ", zone = utc))
        assertEquals(ChatImportReadResult.EmptyOrUnsupported, VoiceChatParser.parse("not a chat file at all", zone = utc))
        assertEquals(ChatImportReadResult.EmptyOrUnsupported, VoiceChatParser.parse("{}", zone = utc))
    }

    @Test
    fun parsePastedMessagesDropsBlankLinesAndTrims() {
        val pasted = "\n  hey wanna grab coffee  \n\n  sounds great haha  \n   \n"
        assertEquals(
            listOf("hey wanna grab coffee", "sounds great haha"),
            VoiceChatParser.parsePastedMessages(pasted),
        )
    }

    @Test
    fun unknownParticipantIdExtractsZeroMessages() {
        val raw = "12/20/26, 9:00 PM - Maren Solberg: hey there"
        val chat = (VoiceChatParser.parse(raw, zone = utc) as ChatImportReadResult.Parsed).chat
        assertTrue(VoiceChatParser.extractOwnerTextMessages(chat, "nonexistent").isEmpty())
    }
}
