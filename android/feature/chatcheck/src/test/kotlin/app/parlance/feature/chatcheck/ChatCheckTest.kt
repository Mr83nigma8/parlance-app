package app.parlance.feature.chatcheck

import app.parlance.core.momentum.ConversationStage
import app.parlance.core.momentum.NextStep
import app.parlance.core.momentum.NextStepReason
import app.parlance.core.momentum.ReplyTrend
import app.parlance.core.momentum.Sender
import app.parlance.core.shield.FindingType
import app.parlance.core.shield.Severity
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. Every name, message, code and time here is invented. */
class ChatCheckTest {
    private val now = Instant.parse("2026-12-24T18:00:00Z")

    @Test
    fun noLabelOrUnrecognizedNameStartsUnknownEvenAfterALabeledLine() {
        val lines = parseChat(" mE: Hey \r\n \nNella Testwell: Hello\nTHEM: Welcome!\nAre you free?\rNot sure: Maybe")
        assertEquals(listOf(Sender.ME, Sender.UNKNOWN, Sender.THEM, Sender.UNKNOWN, Sender.UNKNOWN), lines.map { it.message.sender })
        assertEquals(listOf("Hey", "Nella Testwell: Hello", "Welcome!", "Are you free?", "Maybe"), lines.map { it.message.text })
        assertTrue(parseChat(" \r\n \n").isEmpty())
        assertEquals(Sender.UNKNOWN, parseChat("Meeting: Saturday").single().message.sender)
    }

    @Test
    fun severitySortPreservesMessageReferencesAndEngineExplanations() {
        val lines = parseChat("Them: Let's move to WhatsApp\nMe: Hi\nThem: Send me money\nThem: Send me the login code")
        val check = checkChat(lines)
        assertEquals(listOf(Severity.WARNING, Severity.CAUTION, Severity.INFO), check.findings.map { it.severity })
        assertEquals(listOf(3, 2, 0), check.findings.map { it.messageIndex })
        assertEquals("Send me the login code", lines[check.findings.first().messageIndex].message.text)
        assertEquals(FindingType.SENSITIVE_REQUEST.explanation, check.findings.first().explanation)
        assertTrue(check.protectMoneyOrCodes)
    }

    @Test
    fun onlyTheRightSideTriggersRequestsAndPossibleDisclosures() {
        for (text in listOf("Can you send me money?", "Send me the verification code.", "Buy two gift cards for me.")) {
            assertTrue(checkChat(parseChat("Them: $text")).protectMoneyOrCodes)
            assertTrue(checkChat(parseChat("Me: $text\n$text")).findings.isEmpty())
        }
        val check = checkChat(parseChat("Me: My verification code is 000000"))
        assertEquals(FindingType.SHARING_SECRET, check.findings.single().type)
        assertTrue(checkChat(parseChat("I lost my job\nThem: Send cash")).findings.none { it.type == FindingType.DISTRESS_THEN_MONEY })
    }

    @Test
    fun balanceStageAndFirstSuggestionComeFromTheEngine() {
        val report = checkChat(parseChat("Me: Coffee Friday?\nMaybe\nThem: Would 6 work?"), now).momentum
        assertEquals(ConversationStage.PLANNING, report.stage.stage)
        with(report.balance) {
            assertEquals(1, meMessageCount)
            assertEquals(1, themMessageCount)
            assertEquals(1, unknownMessageCount)
            assertEquals(1, meQuestionCount)
            assertEquals(1, themQuestionCount)
        }
        assertEquals(NextStep.ANSWER_THEIR_QUESTION, report.nextSteps.first().step)
        assertEquals(NextStepReason.THEIR_QUESTION_WAITING, report.nextSteps.first().reason)
        assertTrue(report.nextSteps.first().reason.explanation.contains("could"))
        val streak = checkChat(parseChat("Them: Hello\nMe: Hi\nMe: How are you?\nMe: Hello?"), now)
        assertEquals(NextStep.GIVE_SPACE, streak.momentum.nextSteps.first().step)
    }

    @Test
    fun clockOnlyReplyTrendNeedsEnoughOrderedTurnsAndDoesNotInventSilence() {
        val chat = """
            [09:00] Me: Hi
            [09:10] Them: Hello
            Me: 9:15 am Nice day
            9:25 AM - Them: Indeed
            09:30 Me: Great
            09:31 Them: Yes
            09:40 Me: How are you?
            09:41 Them: Good thanks
        """.trimIndent()
        val lines = parseChat(chat)
        val report = checkChat(lines, now).momentum
        assertEquals(ReplyTrend.SPEEDING_UP, report.timing.themTrend)
        assertEquals(4, report.timing.themReplySampleCount)
        assertNull(report.balance.timeSinceTheirLastMessage)
        assertEquals(ReplyTrend.INSUFFICIENT_DATA, checkChat(lines.dropLast(1)).momentum.timing.themTrend)
        assertEquals(ReplyTrend.INSUFFICIENT_DATA, checkChat(lines.reversed()).momentum.timing.themTrend)
        assertEquals(ReplyTrend.INSUFFICIENT_DATA, checkChat(parseChat(chat.replace("09:00", "2026-12-23 09:00"))).momentum.timing.themTrend)
    }

    @Test
    fun explicitDatesCanEstablishSilenceButBrokenTimesRemainText() {
        val lines = parseChat("[2026-12-20T08:15:00-06:00] Them: Hi\nMe: 2026-12-20T14:25Z Hello")
        assertEquals(Instant.parse("2026-12-20T14:15:00Z"), lines.first().message.timestamp)
        assertEquals(ConversationStage.QUIET, checkChat(lines, now).momentum.stage.stage)
        val broken = parseChat("Me: 25:14 Wait\n[2026-02-30 09:00] Hi")
        assertTrue(broken.all { it.message.timestamp == null })
        assertEquals("25:14 Wait", broken.first().message.text)
        assertEquals("[2026-02-30 09:00] Hi", broken.last().message.text)
    }

    @Test
    fun stateAndModelsDoNotDescribeTheChat() {
        val text = "Them: Orla Testwell would like you to send cash"
        val lines = parseChat(text)
        val check = checkChat(lines)
        val state = ChatCheckState(text, lines, check)
        val shown = listOf(state, check, lines, lines.single().message, check.momentum, check.findings, ChatCheckRoute).toString()
        assertFalse(shown.contains("Orla"))
        assertFalse(shown.contains("Testwell"))
        assertFalse(shown.contains("send cash"))
    }

    @Test
    fun noPersistenceLoggingNetworkingOrClipboardWrites() {
        val sources = File("src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(sources.any { it.name == "ChatCheckScreen.kt" })
        val banned = Regex(
            """\b(Log\.|Timber|println\(|printStackTrace|rememberSaveable|SavedStateHandle|java\.io\.File|SharedPreferences|""" +
                """okhttp3|java\.net|android\.net|app\.parlance\.core\.gateway|setPrimaryClip|coerceToText|clearPrimaryClip)""",
        )
        sources.forEach { assertFalse(it.name, banned.containsMatchIn(it.readText())) }
        val build = File("build.gradle.kts").readText()
        for (dependency in listOf(":core:gateway", ":core:vault", ":core:security", ":feature:reply")) {
            assertFalse(build.contains(dependency))
        }
    }
}
