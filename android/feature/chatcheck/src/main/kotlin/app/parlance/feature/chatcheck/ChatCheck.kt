package app.parlance.feature.chatcheck

import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.MomentumAnalyzer
import app.parlance.core.momentum.MomentumReport
import app.parlance.core.momentum.Sender
import app.parlance.core.shield.FindingType
import app.parlance.core.shield.Sender as ShieldSender
import app.parlance.core.shield.ShieldChecker
import app.parlance.core.shield.ShieldFinding
import app.parlance.core.shield.ShieldMessage
import java.time.Instant

/** Findings retain their original indexes, never a second copy of the chat. */
internal class ChatCheck(val findings: List<ShieldFinding>, val momentum: MomentumReport) {
    val protectMoneyOrCodes = findings.any {
        when (it.type) {
            FindingType.MONEY_REQUEST, FindingType.RISKY_PAYMENT, FindingType.INVESTMENT_PITCH,
            FindingType.DISTRESS_THEN_MONEY, FindingType.SENSITIVE_REQUEST, FindingType.SHARING_SECRET -> true
            else -> false
        }
    }

    override fun toString() = "ChatCheck()"
}

/** A chat whose senders are known already, without times. */
internal fun checkMessages(messages: List<ChatMessage>): ChatCheck = checkChat(messages.map { ChatLine(it.text, it, dated = false) })

internal fun checkChat(lines: List<ChatLine>, now: Instant = Instant.now()): ChatCheck {
    val shield = lines.map { line ->
        val sender = when (line.message.sender) {
            Sender.ME -> ShieldSender.ME
            Sender.THEM -> ShieldSender.THEM
            Sender.UNKNOWN -> ShieldSender.UNKNOWN
        }
        ShieldMessage(sender, line.message.text)
    }
    val findings = ShieldChecker.check(shield).sortedByDescending { it.severity }

    // A clock going backwards could be a day change or a reversed chat. Don't guess.
    val timed = lines.filter { it.message.timestamp != null }
    val dated = timed.any { it.dated }
    val consistent = timed.all { it.dated == dated } &&
        timed.zipWithNext().all { (a, b) -> checkNotNull(a.message.timestamp) <= checkNotNull(b.message.timestamp) }
    val messages = lines.map { if (consistent) it.message else it.message.copy(timestamp = null) }
    val report = MomentumAnalyzer.analyze(messages, now.takeIf { dated && consistent })
    return ChatCheck(findings, report)
}
