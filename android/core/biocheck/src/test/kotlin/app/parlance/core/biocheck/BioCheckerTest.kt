package app.parlance.core.biocheck

import app.parlance.core.biocheck.TipKind.*
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA only. All profile text and contact examples are invented. */
class BioCheckerTest {
    private fun report(s: String, limit: Int = 500) = BioChecker.check(s, limit)
    private fun has(kind: TipKind, s: String) = report(s).tips.any { it.kind == kind }
    private fun spans(kind: TipKind, s: String) = report(s).tips.single { it.kind == kind }.spans
    private fun clean(s: String) = assertTrue(report(s).tips.isEmpty())

    @Test fun concreteBio() = clean("I bake sourdough and play chess on Sundays.")
    @Test fun openQuestion() = clean("What would you try if you had an extra hour?")
    @Test fun hikingPrompt() = clean("Let's hike a trail and compare bird photos 🐦")
    @Test fun shortAnswer() = clean("Jazz and espresso.")
    @Test fun weekendPlan() = clean("Saturday mornings mean the farmers market and a long bike ride.")
    @Test fun genericList() = assertTrue(has(GENERIC_LIST,"Nice, funny and kind."))
    @Test fun detailQualifiesList() = clean("Nice, funny and kind. I volunteer at a shelter.")
    @Test fun genericOffsets() = assertEquals(listOf(Span(0,4),Span(6,11),Span(13,17)),spans(GENERIC_LIST,"Nice, funny, kind"))
    @Test fun twoAdjectives() = assertFalse(has(GENERIC_LIST,"Nice and kind"))
    @Test fun noHook() = assertTrue(has(NO_REPLY_HOOK,"Get to know me."))
    @Test fun questionInsteadOfDetail() = assertFalse(has(NO_REPLY_HOOK,"How about you?"))
    @Test fun unicodeQuestion() = assertFalse(has(NO_REPLY_HOOK,"What next？"))
    @Test fun placeCounts() = clean("Exploring in Portland.")
    @Test fun numberCounts() = clean("Learning 3 languages.")
    @Test fun numberInContactDoesNotCount() = assertEquals(0,report("555-010-1234").specificity)
    @Test fun handleDoesNotCount() = assertEquals(0,report("@chess").specificity)
    @Test fun specificityIncreases() = assertTrue(report("Chess, pottery and jazz").specificity > report("Nice person").specificity)
    @Test fun noClicheSubstrings() = assertFalse(has(CLICHE,"Love to laughably oversell things"))
    @Test fun partnerInCrime() = assertTrue(has(CLICHE,"My partner in crime"))
    @Test fun sarcasm() = assertTrue(has(CLICHE,"Fluent in sarcasm"))
    @Test fun laugh() = assertTrue(has(CLICHE,"I love to laugh."))
    @Test fun punctuationVariants() = assertTrue(has(CLICHE,"Work hard, play hard!"))
    @Test fun repeatedCliches() = assertEquals(2,spans(CLICHE,"Just ask, just ask!").size)
    @Test fun atLeastFortyPhrases() {
        val examples = """
            partner in crime|love to laugh|fluent in sarcasm|work hard play hard
            here for a good time|not a long time|live laugh love|just ask
            good vibes only|no bad vibes|looking for my other half|looking for my person
            equally comfortable|adventure awaits|go with the flow|it is what it is
            living my best life|easy going|down to earth|open book
            long walks on the beach|love to travel|my friends would say|can make me laugh
            make me laugh|catch flights not feelings|looking for something real|family oriented
            my dog is my best friend|tired of the games|new to this|giving this a try
            pineapple on pizza|tacos and margaritas|food is my love language|the way to my heart
            spontaneous adventures|looking for my better half|willing to lie about how we met|swipe right if
        """.trimIndent().lines().flatMap { it.split('|') }
        assertEquals(40, examples.toSet().size)
        examples.forEach { assertTrue(has(CLICHE, it)) }
    }
    @Test fun drama() = assertTrue(has(NEGATIVITY,"No drama"))
    @Test fun demand() = assertTrue(has(DEMAND,"Swipe left if you disagree"))
    @Test fun curlyApostrophe() = assertTrue(has(DEMAND,"Don’t message me if you hate tea"))
    @Test fun mustHave() = assertTrue(has(DEMAND,"You must have a car"))
    @Test fun email() = assertEquals(1,spans(CONTACT,"test+tag@example.invalid").size)
    @Test fun phone() = assertTrue(has(CONTACT,"Call +1 (202) 555-0104"))
    @Test fun username() = assertTrue(has(CONTACT,"Find @test_data.2"))
    @Test fun socialLabel() = assertTrue(has(CONTACT,"Snap: test_data"))
    @Test fun combinedContact() = assertEquals(2,spans(CONTACT,"@test_one or test@example.invalid").size)
    @Test fun noContactForYear() = assertFalse(has(CONTACT,"Since 2026"))
    @Test fun highSeverityForContact() = assertEquals(Severity.CAUTION,report("@test_data").tips.first().severity)
    @Test fun longCapsRun() = assertTrue(has(ALL_CAPS,"TEST DATA ".repeat(1000)))
    @Test fun allCaps() = assertTrue(has(ALL_CAPS,"LET US GO HIKING"))
    @Test fun acronymAlone() = clean("I teach art in NYC.")
    @Test fun emojiSpam() = assertEquals(4,spans(EMOJI_SPAM,"🦊🦊🦊🦊").size)
    @Test fun familyEmojiIsOneCluster() = clean("Chess 👨‍👩‍👧‍👦")
    @Test fun skinTonesAreOneCluster() = clean("Books 👍🏼👍🏿")
    @Test fun wallOfText() = assertTrue(has(WALL_OF_TEXT,"A short sentence. ".repeat(20)))
    @Test fun lineBreaks() = assertFalse(has(WALL_OF_TEXT,"A short sentence.\n".repeat(20)))
    @Test fun limitIsSupplied() = assertTrue(report("Chess",4).tips.any { it.kind == OVER_LIMIT })
    @Test fun exactLimit() = assertFalse(report("Chess",5).tips.any { it.kind == OVER_LIMIT })
    @Test fun supplementDoesNotSplit() = assertEquals(Span(2,3),report("🙂a",1).tips.first().spans.single())
    @Test fun offsetsPreserved() {
        val s = "🙂 Café. Love to laugh!"
        val span = spans(CLICHE,s).single()
        assertEquals("Love to laugh",s.substring(span.start,span.endExclusive))
    }
    @Test fun emptyInput() = assertEquals(0,report("").readiness)
    @Test fun blankHasAdvice() = assertTrue(has(NO_REPLY_HOOK,"  "))
    @Test fun negativeLimitRejected() { assertThrows(IllegalArgumentException::class.java) { report("x",-1) } }
    @Test fun stableReports() = assertEquals(report("Just ask me"),report("Just ask me"))
    @Test fun cleanScore() = assertEquals(100,report("I enjoy hiking.").readiness)
    @Test fun scoreFloor() {
        val r = report("NO DRAMA JUST ASK @test_data SWIPE LEFT IF NICE KIND FUNNY 🐶🐶🐶🐶 " + "a ".repeat(200), 20)
        assertTrue(r.readiness in 0..100)
        assertTrue(r.specificity in 0..100)
        assertTrue(r.reasons.all { it.isNotBlank() })
    }
    @Test fun tipsNeverContainContactText() = assertFalse(report("Snap: secret123").toString().contains("secret123"))
}
