package app.parlance.feature.aboutyou

/** What's in a pasted text. */
internal sealed interface Pasted {
    data class Answer(val notes: List<StoredNote>) : Pasted {
        override fun toString(): String = "Answer(${notes.size})"
    }

    /** Only the question: it was still on the clipboard, because he hasn't copied the answer yet. */
    data object TheQuestion : Pasted

    data object Nothing : Pasted
}

/** Reads what he pasted, also when the question came along with the answer. */
internal fun readPasted(text: String): Pasted {
    val whole = text.replace("\r\n", "\n")
    val rest = whole.replace(QUESTION, "\n")
    if (rest != whole && rest.isBlank()) return Pasted.TheQuestion
    val notes = notesFrom(rest)
    return if (notes.isEmpty()) Pasted.Nothing else Pasted.Answer(notes)
}

/**
 * What he asks ChatGPT. It asks for what makes a message sound like him, in lines [notesFrom] can read, and to
 * leave out what nobody tells someone they've just met. Works in any assistant that remembers him.
 */
internal const val QUESTION = """I'm setting up a private app on my phone that helps me write messages to people I meet on dating apps. I want it to know me the way you do.

Go through everything you know about me: your saved memories, my custom instructions and our past chats. Then write short notes about me that the app can use.

Use these headings, with bullet points under each:
Basics
Personality and humor
How I talk
Music, movies and shows
Food and going out
Hobbies and interests
What I'm looking for
What matters to me
Stories and fun facts
Not for me

Rules:
- One fact per bullet, under 150 characters. Start with the fact itself, such as "Loves old school hip-hop, Outkast most of all". Don't write "you" or "I".
- Be specific. The names of songs, artists, dishes, places, teams and shows are worth more than words like "kind" or "ambitious".
- Under How I talk, quote phrases I really use, and say how I joke, how direct I am and how I flirt.
- Only what I told you or what's clear from our chats. Don't guess, and don't flatter me. Leave out a heading if you have nothing for it.
- Leave out anything I wouldn't tell someone I just met: my full name, address, workplace, phone numbers, money, health, legal matters, passwords and other people's names.
- At most 60 bullets, the most useful ones first.

Answer with only the headings and bullets."""
