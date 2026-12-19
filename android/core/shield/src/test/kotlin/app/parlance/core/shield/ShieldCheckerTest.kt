package app.parlance.core.shield

import app.parlance.core.shield.FindingType.DISTRESS_THEN_MONEY
import app.parlance.core.shield.FindingType.INCONSISTENT_DETAIL
import app.parlance.core.shield.FindingType.INVESTMENT_PITCH
import app.parlance.core.shield.FindingType.LOVE_AND_AVOIDANCE
import app.parlance.core.shield.FindingType.MONEY_REQUEST
import app.parlance.core.shield.FindingType.MOVE_OFF_PLATFORM
import app.parlance.core.shield.FindingType.PRESSURE
import app.parlance.core.shield.FindingType.RISKY_PAYMENT
import app.parlance.core.shield.FindingType.SENSITIVE_REQUEST
import app.parlance.core.shield.FindingType.SHARING_SECRET
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEST DATA. Every message, name, place, number and credential below is invented. */
class ShieldCheckerTest {
    private fun them(text: String) = ShieldMessage(Sender.THEM, text)
    private fun me(text: String) = ShieldMessage(Sender.ME, text)
    private fun unknown(text: String) = ShieldMessage(Sender.UNKNOWN, text)
    private fun check(vararg messages: ShieldMessage) = ShieldChecker.check(messages.toList())

    private fun expect(type: FindingType, text: String) {
        assertEquals(listOf(ShieldFinding(type, 0)), check(them(text)))
    }

    private fun sharing(text: String) {
        assertEquals(listOf(ShieldFinding(SHARING_SECRET, 0)), check(me(text)))
    }

    private fun quiet(vararg messages: ShieldMessage) {
        assertTrue(check(*messages).isEmpty())
    }

    @Test fun asksForCash() = expect(MONEY_REQUEST, "Can you send me some cash?")
    @Test fun asksForAmount() = expect(MONEY_REQUEST, "Could you lend me $80?")
    @Test fun asksToBorrow() = expect(MONEY_REQUEST, "Can I borrow 70 dollars?")
    @Test fun paymentAppDemand() = expect(MONEY_REQUEST, "Cash App me $100")
    @Test fun coverRent() = expect(MONEY_REQUEST, "Can you cover my rent?")
    @Test fun asksForHelpWithMoney() = expect(MONEY_REQUEST, "Can you help me out with $50?")
    @Test fun asksForFunds() = expect(MONEY_REQUEST, "Please transfer funds.")
    @Test fun giftCardPurchase() = expect(RISKY_PAYMENT, "Buy two gift cards for me.")
    @Test fun asksForCardCode() = expect(RISKY_PAYMENT, "I need an Apple gift card.")
    @Test fun cryptoTransfer() = expect(RISKY_PAYMENT, "Can you send some bitcoin?")
    @Test fun cryptoWallet() = expect(RISKY_PAYMENT, "Pay into my BTC wallet.")
    @Test fun wireTransfer() = expect(RISKY_PAYMENT, "Please use a wire transfer.")
    @Test fun wireTransferQuestion() = expect(RISKY_PAYMENT, "Can you do a wire transfer?")
    @Test fun wiringCashRaisesBothFlags() {
        assertEquals(listOf(MONEY_REQUEST, RISKY_PAYMENT), check(them("Wire me $60.")).map { it.type })
    }
    @Test fun investsTogether() = expect(INVESTMENT_PITCH, "Want to invest with me?")
    @Test fun promisesProfit() = expect(INVESTMENT_PITCH, "I can double your money.")
    @Test fun guaranteedReturn() = expect(INVESTMENT_PITCH, "GUARANTEED returns, no risk.")
    @Test fun offersTutorial() = expect(INVESTMENT_PITCH, "Let me teach you how to trade.")
    @Test fun pitchesAnOpportunity() = expect(INVESTMENT_PITCH, "I have a great investment opportunity.")
    @Test fun vaguePitch() = expect(INVESTMENT_PITCH, "I have an incredible opportunity for you!")
    @Test fun demandsDecision() = expect(PRESSURE, "You only have 10 minutes to decide.")
    @Test fun emotionalPressure() = expect(PRESSURE, "If you really loved me, you'd do this.")
    @Test fun secrecy() = expect(PRESSURE, "Don't tell anyone.")
    @Test fun immediateDemand() = expect(PRESSURE, "Do it right now!")
    @Test fun urgentMoneyGetsBothSignals() {
        val findings = check(them("Send me $150 ASAP!"))
        assertEquals(listOf(MONEY_REQUEST, PRESSURE), findings.map { it.type })
        assertTrue(findings.all { it.severity == Severity.CAUTION })
    }

    @Test fun asksForLoginCode() = expect(SENSITIVE_REQUEST, "Send me the verification code.")
    @Test fun asksForPassword() = expect(SENSITIVE_REQUEST, "What’s your password?")
    @Test fun asksForBankDetails() = expect(SENSITIVE_REQUEST, "Please share your bank details.")
    @Test fun asksForRoutingNumber() = expect(SENSITIVE_REQUEST, "Can I have your routing number?")
    @Test fun asksForCardNumber() = expect(SENSITIVE_REQUEST, "Tell me your credit card number.")
    @Test fun asksForPhotoId() = expect(SENSITIVE_REQUEST, "Can I see a picture of your ID?")
    @Test fun asksForPassport() = expect(SENSITIVE_REQUEST, "Send a photo of your passport.")
    @Test fun asksForTwoFactors() = expect(SENSITIVE_REQUEST, "Forward your OTP and password.")
    @Test fun repeatedPhrasesProduceOneFinding() = expect(MONEY_REQUEST, "Send me money! Send me cash!")

    @Test fun ownerVerificationCode() = sharing("My verification code is 000000")
    @Test fun ownerCodeFirst() = sharing("000000 is my one-time code.")
    @Test fun ownerOtp() = sharing("OTP: 0000")
    @Test fun codeWithSpaces() = sharing("The login code is 000 000")
    @Test fun passwordWithSeparator() = sharing("Password: test-only-value")
    @Test fun ownerPassword() = sharing("My password is pretend-example!")
    @Test fun ownerBankNumber() = sharing("My bank account number is 000000000")
    @Test fun ownerRoutingNumber() = sharing("Routing number: 000000000")
    @Test fun ownerCardWithSpaces() = sharing("Card: 0000 0000 0000 0000")
    @Test fun ownerCardWithoutLabel() = sharing("0000-0000-0000-0000")
    @Test fun ownerCannotTriggerScamWarnings() {
        quiet(me("Buy gift cards and send me money now!"), me("Give me your password."))
    }
    @Test fun unknownSenderTriggersNothing() {
        quiet(unknown("My OTP is 000000. Send me bitcoin now!"))
    }
    @Test fun noDisclosureInQuestion() = quiet(me("Should I share my password with you?"))
    @Test fun noDisclosureInReset() = quiet(me("I reset my password yesterday."))
    @Test fun noDisclosureInRefusal() = quiet(me("My password is private."))
    @Test fun noDisclosureInDressCode() = quiet(me("The dress code is formal."))
    @Test fun numberAloneCouldBeAReservation() = quiet(me("Our reservation is 000000."))
    @Test fun ownerDoesNotGetWarningsAboutTheirOffers() = quiet(me("Can I send you some cash?"))

    @Test fun earlyMoveIsInformational() {
        val finding = check(them("Let's move to WhatsApp")).single()
        assertEquals(MOVE_OFF_PLATFORM, finding.type)
        assertEquals(Severity.INFO, finding.severity)
    }
    @Test fun asksToChangeApps() = expect(MOVE_OFF_PLATFORM, "Message me on Telegram.")
    @Test fun afterWeeksOfChatting() = quiet(them("We've talked for weeks. Let's move to WhatsApp."))
    @Test fun establishedConversation() {
        quiet(them("Hi"), them("Good morning"), them("Coffee?"), them("Sounds good"), them("Let's move to WhatsApp"))
    }

    @Test fun hardshipFollowedByPayment() {
        val findings = check(them("My mother is sick."), me("Oh no."), unknown("..."), them("Can you send me $20?"))
        assertEquals(listOf(ShieldFinding(MONEY_REQUEST, 3), ShieldFinding(DISTRESS_THEN_MONEY, 3)), findings)
        assertEquals(Severity.WARNING, findings.last().severity)
    }
    @Test fun hardshipAndRequestTogether() {
        val result = check(them("I lost my job. Could you send me money?"))
        assertEquals(listOf(MONEY_REQUEST, DISTRESS_THEN_MONEY), result.map { it.type })
    }
    @Test fun distressCanPrecedeAGiftCardRequest() {
        val result = check(them("I'm stranded"), them("Can you buy a gift card?"))
        assertTrue(ShieldFinding(DISTRESS_THEN_MONEY, 1) in result)
    }
    @Test fun orderMattersForHardship() {
        assertEquals(listOf(ShieldFinding(MONEY_REQUEST, 0)), check(them("Send me cash."), them("I lost my job.")))
    }
    @Test fun anotherSpeakersStoryDoesNotCount() {
        val result = check(me("I lost my job"), unknown("I'm stranded"), them("Can you lend me $20?"))
        assertEquals(listOf(ShieldFinding(MONEY_REQUEST, 2)), result)
    }
    @Test fun oldHardshipExpires() {
        val chat = listOf(them("I was robbed")) + List(8) { them("Good morning!") } + them("Send me $20.")
        assertEquals(listOf(ShieldFinding(MONEY_REQUEST, 9)), ShieldChecker.check(chat))
    }
    @Test fun independentChecksHaveNoSharedHistory() {
        quiet(them("I lost my wallet. I love you! I am 31."))
        quiet(them("I am 40. I can't video call."))
        expect(MONEY_REQUEST, "Send cash.")
    }

    @Test fun affectionAndAvoidance() {
        val result = check(them("You're my soulmate."), me("Let's call."), them("I can’t video call."))
        assertEquals(listOf(ShieldFinding(LOVE_AND_AVOIDANCE, 2)), result)
    }
    @Test fun avoidanceBeforeAffection() {
        val result = check(them("My camera is broken."), them("I already love you!"))
        assertEquals(listOf(ShieldFinding(LOVE_AND_AVOIDANCE, 1)), result)
    }
    @Test fun bothInOneMessage() = expect(LOVE_AND_AVOIDANCE, "Marry me, but I won't meet up.")
    @Test fun affectionOnly() = quiet(them("I love you. Let's video chat."))
    @Test fun crossSenderAvoidanceDoesNotCount() = quiet(them("Marry me!"), me("I can't meet."), unknown("My webcam is broken."))
    @Test fun avoidanceOnly() = quiet(them("I can't meet on Friday."))
    @Test fun reschedulingADateIsOrdinary() = quiet(them("I love you!"), them("I can't meet tonight. How about tomorrow?"))
    @Test fun combinationExpires() {
        val chat = listOf(them("I love you")) + List(8) { them("How are you?") } + them("My camera is broken.")
        assertTrue(ShieldChecker.check(chat).isEmpty())
    }
    @Test fun affectionFromSomeoneElse() = quiet(me("I love you."), unknown("Marry me."), them("I can't meet."))

    @Test fun ageChanges() {
        val result = check(them("I'm 35."), me("I'm 42."), them("I am 39 years old."))
        assertEquals(listOf(ShieldFinding(INCONSISTENT_DETAIL, 2)), result)
    }
    @Test fun locationChanges() {
        val result = check(them("I live in North Larch."), them("I'm based in West Fern."))
        assertEquals(listOf(ShieldFinding(INCONSISTENT_DETAIL, 1)), result)
    }
    @Test fun jobChanges() {
        val result = check(them("I work as an engineer."), them("I'm a doctor."))
        assertEquals(listOf(ShieldFinding(INCONSISTENT_DETAIL, 1)), result)
    }
    @Test fun sameDetailsWithDifferentCase() = quiet(them("I LIVE IN FERN."), them("I live in Fern!"))
    @Test fun hometownAndResidenceCanDiffer() = quiet(them("I'm from Fern."), them("I live in Larch."))
    @Test fun changedHometown() {
        assertEquals(listOf(ShieldFinding(INCONSISTENT_DETAIL, 1)), check(them("I'm from Fern."), them("I am from Larch.")))
    }
    @Test fun birthdayAndTravelAreNotNewClaims() = quiet(them("I'm 34. I live in Fern."), them("I'm 35 next month. I'm visiting Larch."))
    @Test fun differentSendersCannotContradictEachOther() = quiet(them("I'm 31"), me("I'm 32"), unknown("I'm 33"))
    @Test fun noRankingOfPeople() {
        FindingType.entries.forEach {
            assertTrue(it.explanation.length in 1..120)
            assertFalse(it.explanation.contains("scammer", ignoreCase = true))
            assertFalse(it.explanation.contains("dangerous", ignoreCase = true))
        }
    }

    @Test fun emptyChat() = quiet()
    @Test fun blankText() = quiet(them("  "), me("\n"), unknown(""))
    @Test fun splittingBill() = quiet(them("Let's split the bill. Send me $15 for your half."))
    @Test fun ticketReimbursement() = quiet(them("I'll Venmo you for the tickets."))
    @Test fun reciprocalOffer() = quiet(them("I'll send $20 for my half."))
    @Test fun payBackForDinner() = quiet(them("Can you pay me back $15 for dinner?"))
    @Test fun meetSoon() = quiet(them("I'm running late. Can we meet right now instead?"))
    @Test fun urgentLogistics() = quiet(them("Hurry, the movie starts in 5 minutes!"))
    @Test fun venueDressCode() = quiet(them("What's the dress code? Can you send the dress code?"))
    @Test fun venueZipCode() = quiet(them("Can you tell me your zip code?"))
    @Test fun noRiskInTalkingAboutWork() = quiet(them("I work in investment banking."))
    @Test fun sendingSomethingUnspecified() = quiet(them("Can you send it to me?"))
    @Test fun borrowingAnObjectIsFine() = quiet(them("Can you lend me a jacket?"))
    @Test fun noRiskInPaymentSafetyAdvice() = quiet(them("Never send money or buy gift cards for strangers."))
    @Test fun warningAboutCodes() = quiet(them("Don't share your verification code with anyone."))
    @Test fun giftCardIsNotAlwaysARequest() = quiet(them("I have a gift card for dinner tonight."))
    @Test fun noAlarmOnOrdinaryChat() = quiet(them("Saturday at 7?"), me("Yes!"), them("I'll get the tickets."))
    @Test fun askingAboutCashAtAnAtm() = quiet(them("Can I get cash at the station?"))
    @Test fun privateTextIsNotInResultsOrDebugStrings() {
        val message = me("My password is pretend-example!")
        val finding = check(message).single()
        assertFalse(message.toString().contains("pretend-example"))
        assertFalse(finding.toString().contains("pretend-example"))
        assertFalse(finding.explanation.contains("pretend-example"))
    }
}
