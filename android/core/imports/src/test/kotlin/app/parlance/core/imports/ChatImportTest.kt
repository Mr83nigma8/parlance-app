package app.parlance.core.imports

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.system.measureNanoTime
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA only. Every export, handle and participant is invented. */
class ChatImportTest {
    private val utc = ZoneOffset.UTC
    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()
    private fun wa(input: String) = WhatsApp.parse(input, utc)
    private val android by lazy { wa(fixture("whatsapp.txt")) }
    private val iphone by lazy { wa(fixture("iphone.txt")) }
    private val telegram by lazy { JsonChats.telegram(fixture("telegram.json"), utc) }
    private fun tg(body: String) = JsonChats.telegram("""{"messages":[$body]}""", utc)
    private fun meta(vararg parts: String) = JsonChats.meta(Source.INSTAGRAM, parts.toList())
    private val insta by lazy { meta(fixture("message_1.json")) }
    private val sms by lazy { SmsBackup.parse(fixture("sms.xml")) }
    private fun first(line: String) = wa("12/19/26, 21:00 - TEST DATA: $line").messages.single()

    @Test fun androidTime() = assertEquals(Instant.parse("2026-12-19T21:41:00Z"), android.messages.first().time)
    @Test fun multiline() = assertEquals("First\nSecond", android.messages.first().text)
    @Test fun mediaOmitted() = assertEquals(MessageKind.MEDIA, android.messages[1].kind)
    @Test fun imageOmitted() = assertEquals(MessageKind.MEDIA, iphone.messages.last().kind)
    @Test fun attachments() = assertEquals(MessageKind.MEDIA, first("<attached: sample.jpg>").kind)
    @Test fun deleted() = assertEquals(MessageKind.DELETED, android.messages[2].kind)
    @Test fun edited() = assertTrue(android.messages[3].edited)
    @Test fun editMarkerRemoved() = assertEquals("Fixed", android.messages[3].text)
    @Test fun normalText() = assertEquals(MessageKind.TEXT, first("Still here").kind)
    @Test fun colonInBody() = assertEquals("time: later", first("time: later").text)
    @Test fun systemLinesHaveNoSender() = assertNull(android.messages.last().sender)
    @Test fun systemNotices() {
        val lines = listOf("Messages and calls are end-to-end encrypted", "A added B", "A left", "A changed the subject to: B")
        lines.forEach { assertEquals(MessageKind.SYSTEM, wa("12/19/26, 10:00 - $it").messages.single().kind) }
    }
    @Test fun inferDayFirstFromLaterDate() = assertEquals(Instant.parse("2026-02-01T21:41:05Z"), iphone.messages.first().time)
    @Test fun narrowSpaceAndDirectionMarks() = assertEquals("TEST DATA One", iphone.messages.first().sender!!.name)
    @Test fun twentyFourHourSeconds() = assertEquals(Instant.parse("2026-12-19T21:43:01Z"), iphone.messages.last().time)
    @Test fun manualDayFirst() {
        val chat = WhatsApp.parse("01/02/26, 10:00 - TEST DATA: hi", utc, DateOrder.DAY_FIRST)
        assertEquals(Instant.parse("2026-02-01T10:00:00Z"), chat.messages.single().time)
        assertTrue(chat.warnings.isEmpty())
    }
    @Test fun manualMonthFirst() {
        val chat = WhatsApp.parse("01/02/26, 10:00 - TEST DATA: hi", utc, DateOrder.MONTH_FIRST)
        assertEquals(Instant.parse("2026-01-02T10:00:00Z"), chat.messages.single().time)
    }
    @Test fun ambiguousFileWarns() = assertEquals(Problem.AMBIGUOUS_DATE, wa("01/02/26, 10:00 - A: hi").warnings.single().problem)
    @Test fun mixedDateOrdersWarn() = assertTrue(wa("01/14/26, 10:00 - A: x\n14/01/26, 10:00 - B: y").warnings.any { it.problem == Problem.MIXED_DATES })
    @Test fun midnight() = assertEquals(0, wa("12/19/2026, 12:00 AM - A: ok").messages.single().time.atZone(utc).hour)
    @Test fun noon() = assertEquals(12, wa("12/19/26, 12:00 PM - A: ok").messages.single().time.atZone(utc).hour)
    @Test fun suppliedZone() {
        val chat = WhatsApp.parse("12/19/26, 09:00 - A: ok", ZoneId.of("America/Chicago"))
        assertEquals(Instant.parse("2026-12-19T15:00:00Z"), chat.messages.single().time)
    }
    @Test fun malformedFirstLine() = assertEquals(1, wa("TEST DATA invalid\n12/19/26, 21:00 - A: ok").warnings.single().line)
    @Test fun malformedTimestampNotAppended() {
        val chat = wa("12/19/26, 21:00 - A: ok\n12/19/26, xx - A: bad")
        assertEquals(2, chat.warnings.single().line)
        assertEquals("ok", chat.messages.single().text)
    }
    @Test fun invalidCalendarDate() = assertTrue(wa("02/30/26, 14:00 - A: hi").messages.isEmpty())
    @Test fun invalidHour() = assertEquals(1, wa("12/19/26, 13:00 PM - A: hi").warnings.single().line)
    @Test fun empty() = assertTrue(wa("").messages.isEmpty())
    @Test fun telegramPlainText() = assertEquals("One", telegram.messages.first().text)
    @Test fun telegramPieces() = assertEquals("Two parts", telegram.messages[1].text)
    @Test fun telegramReply() = assertTrue(telegram.messages[1].reply)
    @Test fun telegramForward() = assertTrue(telegram.messages[1].forwarded)
    @Test fun telegramEdited() = assertTrue(telegram.messages[1].edited)
    @Test fun telegramService() = assertEquals(MessageKind.SYSTEM, telegram.messages[2].kind)
    @Test fun telegramPhoto() = assertEquals(MessageKind.MEDIA, telegram.messages[3].kind)
    @Test fun telegramSameDisplayNameSeparateIds() = assertEquals(2, telegram.participants.size)
    @Test fun telegramDateWithoutOffset() {
        val message = tg("""{"text":"x","from":"A","date":"2026-01-01T15:10:00"}""").messages.single()
        assertEquals(Instant.parse("2026-01-01T15:10:00Z"), message.time)
    }
    @Test fun telegramBadRecord() = assertEquals(2, tg("\n{}").warnings.single().line)
    @Test fun telegramBrokenDate() = assertTrue(tg("""{"date":"tomorrow","text":"X","from":"Y"}""").warnings.isNotEmpty())
    @Test fun malformedJson() = assertTrue(meta("invalid TEST DATA").warnings.isNotEmpty())
    @Test fun instagramEmoji() = assertEquals("Hi 😀", insta.messages.last().text)
    @Test fun instagramMillis() = assertEquals(1780000000123L, insta.messages.last().time.toEpochMilli())
    @Test fun metaPhotos() = assertEquals(MessageKind.MEDIA, insta.messages.first().kind)
    @Test fun metaVideos() = assertEquals(MessageKind.MEDIA, meta(fixture("message_1.json").replace("photos","videos")).messages.first().kind)
    @Test fun metaAudio() = assertEquals(MessageKind.MEDIA, meta(fixture("message_2.json")).messages.single().kind)
    @Test fun messenger() = assertEquals(Source.MESSENGER, JsonChats.meta(Source.MESSENGER, listOf(fixture("message_1.json"))).source)
    @Test fun alreadyUnicodeUnchanged() {
        val chat = meta("""{"messages":[{"sender_name":"A","timestamp_ms":1,"content":"café 你好 🙂"}]}""")
        assertEquals("café 你好 🙂", chat.messages.single().text)
    }
    @Test fun participantsIncludeNonSenders() = assertEquals(2, insta.participants.size)
    @Test fun metaPartsSortOldestFirst() {
        val combined = meta(fixture("message_1.json"), fixture("message_2.json"))
        assertEquals(1234567L, combined.messages.first().time.toEpochMilli())
    }
    @Test fun badRecordNumbersIgnoreQuotedBrackets() {
        val chat = meta("{\"messages\":[\n{\"x\":\"[]{}\"},\nnull,\n{}]}")
        assertEquals(listOf(2, 3, 4), chat.warnings.map { it.line })
    }
    @Test fun smsReceived() = assertEquals("TEST DATA A", sms.messages.first().sender!!.name)
    @Test fun smsSentFromDevice() = assertEquals("device", sms.messages[1].sender!!.id)
    @Test fun smsEntities() = assertEquals("A & B", sms.messages.first().text)
    @Test fun smsMillis() = assertEquals(1780000000123L, sms.messages.first().time.toEpochMilli())
    @Test fun mmsTextParts() = assertEquals("One\nTwo", sms.messages[2].text)
    @Test fun mmsActualSender() = assertSame(sms.messages.first().sender, sms.messages.last().sender)
    @Test fun smsUnsupportedType() = assertEquals(2, SmsBackup.parse("<smses>\n<sms type='3' date='0'/></smses>").warnings.single().line)
    @Test fun malformedXml() = assertTrue(SmsBackup.parse("<smses>").warnings.isNotEmpty())
    @Test fun smsBeforeTheBrokenPartIsKept() {
        val chat = SmsBackup.parse("<smses><sms address='TEST DATA A' date='0' type='1' body='Kept'/><sms")
        assertEquals("Kept", chat.messages.single().text)
        assertEquals(Problem.MALFORMED, chat.warnings.single().problem)
    }

    /** SMS Backup & Restore writes an emoji as two numbers, which strict XML refuses. */
    @Test fun smsEmoji() {
        val chat = SmsBackup.parse("<smses><sms address='TEST DATA A' date='0' type='1' body='Yes &#55357;&#56832; &#10004; ok'/></smses>")
        assertEquals("Yes \uD83D\uDE00 \u2714 ok", chat.messages.single().text)
        assertTrue(chat.warnings.isEmpty())
    }
    @Test fun rejectDocumentType() {
        val chat = SmsBackup.parse("""<!DOCTYPE smses [<!ENTITY x "TEST DATA">]><smses/>""")
        assertTrue(chat.warnings.isNotEmpty())
        assertTrue(chat.messages.isEmpty())
    }
    @Test fun externalEntitiesDisabled() {
        val chat = SmsBackup.parse("""<!DOCTYPE smses SYSTEM "urn:test-data:missing"><smses><sms type="2" date="0" body="x"/></smses>""")
        assertTrue(chat.warnings.isNotEmpty())
        assertTrue(chat.messages.isEmpty())
    }
    @Test fun candidatesByCount() = assertEquals(3, android.ownerCandidates().first().count)
    @Test fun knownNameBeatsFrequency() = assertEquals(1, android.ownerCandidates(listOf("@TEST DATA ADA")).first().count)
    @Test fun substringIsNotAMatch() = assertFalse(android.ownerCandidates(listOf("Ada")).any { it.matchesKnownName })
    @Test fun explicitChoice() {
        val mapped = android.mapOwner(android.participants.first())
        assertEquals(Side.ME, mapped.first().side)
        assertEquals(Side.THEM, mapped[1].side)
        assertEquals(Side.UNKNOWN, mapped.last().side)
    }
    @Test fun otherChatsChoiceRejected() {
        assertThrows(IllegalArgumentException::class.java) { android.mapOwner(iphone.participants.first()) }
    }
    @Test fun redaction() {
        val values = listOf(android, android.messages, android.participants, android.ownerCandidates(),
            android.mapOwner(android.participants.first()), wa("TEST DATA").warnings)
        assertTrue(values.none { it.toString().contains("TEST DATA") || it.toString().contains("First") })
    }
    @Test fun largeExportUnderTwoSeconds() {
        val input = "12/19/26, 9:41 PM - TEST DATA Ada: hello\n".repeat(50_000)
        val elapsed = measureNanoTime { assertEquals(50_000, wa(input).messages.size) }
        assertTrue("50k messages exceeded two seconds", elapsed < 2_000_000_000L)
    }
}
