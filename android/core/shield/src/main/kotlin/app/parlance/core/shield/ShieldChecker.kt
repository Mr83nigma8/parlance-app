package app.parlance.core.shield

enum class Sender { ME, THEM, UNKNOWN }

/** Pass one conversation, oldest first. Leave uncertain senders UNKNOWN until corrected. */
data class ShieldMessage(val sender: Sender, val text: String) {
    override fun toString(): String = "ShieldMessage(sender=$sender)"
}

enum class Severity { INFO, CAUTION, WARNING }

enum class FindingType(val severity: Severity, val explanation: String) {
    MONEY_REQUEST(Severity.CAUTION, "They may be asking for money. Take time to check the request."),
    RISKY_PAYMENT(Severity.WARNING, "Gift cards, crypto and wire transfers can be very hard to recover."),
    INVESTMENT_PITCH(Severity.WARNING, "Check investment offers independently before putting in any money."),
    MOVE_OFF_PLATFORM(Severity.INFO, "Moving the chat early can mean losing the app's safety tools."),
    PRESSURE(Severity.CAUTION, "You can take time to decide, even if they insist on an answer now."),
    SENSITIVE_REQUEST(Severity.WARNING, "Keep login codes, passwords, bank and ID details private."),
    DISTRESS_THEN_MONEY(Severity.WARNING, "A difficult story followed by a request for money is worth checking."),
    LOVE_AND_AVOIDANCE(Severity.CAUTION, "Strong promises together with avoiding a call or meeting are worth a pause."),
    INCONSISTENT_DETAIL(Severity.INFO, "A personal detail sounds different from earlier. There may be a simple explanation."),
    SHARING_SECRET(Severity.CAUTION, "You may not want to share this. It looks like a code, password or banking detail."),
}

/** [messageIndex] refers to the original list, starting at zero. Findings never contain chat text. */
data class ShieldFinding(val type: FindingType, val messageIndex: Int) {
    val severity: Severity get() = type.severity
    val explanation: String get() = type.explanation
}

/**
 * English hints, not a verdict. Check again after editing a message or correcting its sender.
 * No history survives the call. An empty result doesn't establish that a conversation is safe.
 */
object ShieldChecker {
    fun check(messages: List<ShieldMessage>): List<ShieldFinding> = buildList {
        val history = History()
        messages.forEachIndexed { index, message ->
            when (message.sender) {
                Sender.UNKNOWN -> Unit
                Sender.ME -> if (ShieldRules.sharesSecret(ShieldRules.normalize(message.text))) {
                    add(ShieldFinding(FindingType.SHARING_SECRET, index))
                }
                Sender.THEM -> history.check(ShieldRules.normalize(message.text)) { type ->
                    add(ShieldFinding(type, index))
                }
            }
        }
    }

    /** Only their messages can supply context for a finding about them. */
    private class History {
        private var turn = 0
        private var distress: Int? = null
        private var affection: Int? = null
        private var avoidance: Int? = null
        private val claims = mutableMapOf<ShieldRules.Detail, String>()

        fun check(text: String, flag: (FindingType) -> Unit) {
            if (text.isBlank()) return
            turn++
            val money = ShieldRules.moneyRequest(text)
            val payment = ShieldRules.riskyPayment(text)
            val investment = ShieldRules.investment.containsMatchIn(text)
            val sensitive = ShieldRules.requestsSecret(text)
            if (money != null) flag(FindingType.MONEY_REQUEST)
            if (payment != null) flag(FindingType.RISKY_PAYMENT)
            if (investment) flag(FindingType.INVESTMENT_PITCH)
            if (ShieldRules.earlyMove(text, turn)) flag(FindingType.MOVE_OFF_PLATFORM)
            val highStakes = money != null || payment != null || investment || sensitive
            if (ShieldRules.pressure(text, highStakes)) flag(FindingType.PRESSURE)
            if (sensitive) flag(FindingType.SENSITIVE_REQUEST)

            val story = ShieldRules.distress.find(text)
            val request = money ?: payment
            if (request != null && (recent(distress) || (story != null && story.range.first < request.range.first))) {
                flag(FindingType.DISTRESS_THEN_MONEY)
                distress = null
            } else if (story != null) {
                distress = turn
            }

            if (ShieldRules.affection.containsMatchIn(text)) affection = turn
            if (ShieldRules.avoidance.containsMatchIn(text)) avoidance = turn
            if (recent(affection) && recent(avoidance)) {
                flag(FindingType.LOVE_AND_AVOIDANCE)
                affection = null
                avoidance = null
            }

            var changed = false
            for (detail in ShieldRules.Detail.entries) {
                val value = detail.read(text) ?: continue
                val previous = claims.put(detail, value)
                if (previous != null && previous != value) changed = true
            }
            if (changed) flag(FindingType.INCONSISTENT_DETAIL)
        }

        private fun recent(previous: Int?): Boolean =
            previous != null && turn - previous <= ShieldRules.CONTEXT_TURNS
    }
}
