package app.parlance.core.gateway

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who says they're under 18, worked out on the phone. Every line here is invented. */
class AgeCheckTest {

    @Test
    fun plainStatementsAreUnderstood() {
        val says = listOf(
            "I'm 16", "im 17 btw", "I\u2019m 15.", "Hey! I am only 17, is that ok?", "I'm 14 years old", "im 16yo", "I'm just 13 lol",
            "I'm turning 18 in March", "I'm almost 18!", "I'm not even 18", "I'm not 18 yet", "I'm under 18", "I'm underage", "im a minor",
            "I'm a junior in high school", "I'm still in high school", "I'm in 10th grade", "17/f/tx", "So I'm 17 and you?", "Well,\nI'm 17\nhope that's fine",
        )
        for (text in says) assertTrue(text, saysUnder18(text))
    }

    @Test
    fun otherNumbersAreLeftAlone() {
        val doesnt = listOf(
            "I'm 16 minutes away", "I'm 15 min out", "I was 16 when I started skating", "I'm 34", "I'm 5'10", "I'm 170 cm", "I feel like I'm 16 again",
            "I'm 17 weeks into this job", "I'm not 18 anymore", "15 m away", "I'm 11/10 excited", "I'm 12.5 miles away", "My son is 12 years old",
            "she's 17", "I'm in high school administration", "I teach 10th grade", "I'm a minor celebrity here", "I'm 47 and loving it", "I'm free at 7",
        )
        for (text in doesnt) assertFalse(text, saysUnder18(text))
    }

    @Test
    fun aProfileOftenPutsTheAgeBesideTheName() {
        for (line in listOf("Robin, 17", "Age: 16", "age 15", "17 years old", "16 yo", "Hi! I'm 17")) assertTrue(line, profileLineSaysUnder18(line))
        val doesnt = listOf("Robin, 34", "My son, 12", "Playing guitar since age 12", "15 year old scotch and a good book", "2 kids, 12 and 14", "Age: 41", "17 photos")
        for (line in doesnt) assertFalse(line, profileLineSaysUnder18(line))
    }

    @Test
    fun eitherOfACoupleCounts() {
        fun shows(age: String) = listOf(ProfileDetail(ProfileDetailKind.AGE, age, 0)).showUnder18()
        for (age in listOf("17", "16 and 34", "Her: 34, him: 17", "12")) assertTrue(age, shows(age))
        for (age in listOf("34", "42 and 39", "Her: 42, him: 39 (5'10)", "forty")) assertFalse(age, shows(age))
        assertFalse("Only an age says so", listOf(ProfileDetail(ProfileDetailKind.BIO, "17 plants", 0)).showUnder18())
    }
}
