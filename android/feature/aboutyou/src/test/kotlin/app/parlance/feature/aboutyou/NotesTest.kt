package app.parlance.feature.aboutyou

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading an assistant's answer into notes. TEST DATA: an invented man. */
class NotesTest {

    private fun texts(answer: String) = notesFrom(answer).map { it.text }

    private fun topics(answer: String) = notesFrom(answer).map { it.topic }

    @Test
    fun headingsAndBulletsAsTheQuestionAsksForThem() {
        val answer = """
            Sure! Here's what I know about you:

            ## Basics
            - Lives in the TEST hills, **two cats**
            - None

            **Personality and humor**
            * Deadpan, laughs at his own puns
            * Deadpan, laughs at his own puns.

            ### How I talk:
            - Says "no doubt" a lot
            - Not mentioned

            ---
            Let me know if you'd like me to change anything!
        """.trimIndent()

        assertEquals(
            listOf("Lives in the TEST hills, two cats", "Deadpan, laughs at his own puns", "Says \"no doubt\" a lot"),
            texts(answer),
        )
        assertEquals(listOf("Basics", "Personality and humor", "How I talk"), topics(answer))
    }

    /** Selecting text by hand loses the Markdown but keeps the dots. */
    @Test
    fun plainHeadingsAboveDotsAreStillHeadings() {
        val answer = "Music, movies and shows\n• Loves TEST polka\n• Has seen Heat nine times\n\nNot for me\n• Olives\nHope this helps with the app you are building, have fun with it"
        assertEquals(listOf("Loves TEST polka", "Has seen Heat nine times", "Olives"), texts(answer))
        assertEquals(listOf("Music, movies and shows", "Music, movies and shows", "Not for me"), topics(answer))
    }

    @Test
    fun aBulletWithItsOwnBulletsGivesThemItsName() {
        val answer = "- Favorite food:\n  - TEST dumplings\n  - Anything pickled\n- Up at five every day\n1. Runs on Sundays\n2) [Chess](https://example.com/chess) at the park"
        assertEquals(
            listOf("Favorite food: TEST dumplings", "Favorite food: Anything pickled", "Up at five every day", "Runs on Sundays", "Chess at the park"),
            texts(answer),
        )
    }

    @Test
    fun linesWithoutBulletsAndPlainWritingWorkToo() {
        val lines = "What I know so far about the person using this app and their life:\nBasics:\nBorn in TEST Falls\nPlays bass\nCooks on Fridays\nHates small talk"
        assertEquals(listOf("Born in TEST Falls", "Plays bass", "Cooks on Fridays", "Hates small talk"), texts(lines))
        assertEquals("Basics", topics(lines).first())

        val prose = "You love old TEST trains and fix clocks. Your humor is dry, e.g. you once named a plant Steve. You want something real."
        assertEquals(
            listOf("You love old TEST trains and fix clocks.", "Your humor is dry, e.g. you once named a plant Steve.", "You want something real."),
            texts(prose),
        )
    }

    @Test
    fun longAnswersFitAndNothingUsableIsNothing() {
        val long = notesFrom("- " + "word ".repeat(100) + "\n- short\n" + List(120) { "- TEST number $it" }.joinToString("\n"))
        assertEquals(NoteLimits.MAX_NOTES, long.size)
        assertTrue(long.first().text.length <= NoteLimits.MAX_LENGTH && long.first().text.endsWith("word"))
        for (empty in listOf("", " \n ", "---\n***", "- \n- ", "N/A", "No information available.")) assertTrue(empty, notesFrom(empty).isEmpty())
    }

    @Test
    fun aNewAnswerReplacesTheLastOneAndHisOwnWordsStay() {
        val first = StoredNotes().withTyped("  TEST Speaks\n Portuguese ").withAnswer(notesFrom("- Likes TEST jazz\n- Has a dog"))
        assertEquals(listOf("TEST Speaks Portuguese", "Likes TEST jazz", "Has a dog"), first.notes.map { it.text })

        val changed = first.withChanged(first.notes[2], "Has two dogs")
        val second = changed.withAnswer(notesFrom("- Loves TEST jazz clubs\n- has two dogs!\n- Swims"))
        assertEquals(listOf("TEST Speaks Portuguese", "Has two dogs", "Loves TEST jazz clubs", "Swims"), second.notes.map { it.text })

        assertEquals(3, second.without(second.notes[0]).notes.size)
        assertEquals("Nothing left of it takes it out", 3, second.withChanged(second.notes[3], " ").notes.size)
        assertEquals("Blank isn't a note", second, second.withTyped(" \n"))
        assertEquals("Said already", second.notes.size, second.withTyped("SWIMS").notes.size)
        assertFalse("jazz" in second.toString() || "jazz" in second.notes.toString())
    }

    /** What's typed by hand always fits: the answer gives way. */
    @Test
    fun hisOwnNotesComeFirstWhenThereAreTooMany() {
        val full = StoredNotes().withAnswer(notesFrom(List(100) { "- TEST number $it" }.joinToString("\n")))
        val more = full.withTyped("TEST Mine")
        assertEquals(NoteLimits.MAX_NOTES, more.notes.size)
        assertEquals("TEST Mine", more.notes.first().text)
    }

    @Test
    fun theQuestionAsksForWhatTheReaderCanReadAndNothingTooPrivate() {
        assertTrue("bullet points" in QUESTION && "headings" in QUESTION)
        assertTrue("full name, address, workplace, phone numbers, money, health" in QUESTION)
        assertTrue("Don't guess" in QUESTION)
    }

    /** Asking copies the question, so that's what gets pasted when he forgets to copy the answer. */
    @Test
    fun theQuestionItselfIsNeverTakenForAnAnswer() {
        assertEquals(Pasted.TheQuestion, readPasted(" $QUESTION\n"))
        assertEquals(Pasted.TheQuestion, readPasted(QUESTION.replace("\n", "\r\n")))
        assertEquals(Pasted.Nothing, readPasted(" \n"))
        val both = readPasted("$QUESTION\n\nBasics\n- Plays TEST bass\n- Swims") as Pasted.Answer
        assertEquals(listOf("Plays TEST bass", "Swims"), both.notes.map { it.text })
        assertFalse("bass" in both.toString())
    }
}
