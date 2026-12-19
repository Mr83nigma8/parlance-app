package app.parlance.feature.reply

import app.parlance.core.common.Usernames
import app.parlance.core.gateway.Speaker

/**
 * Who's who in a chat read from the screen (issue #61): usernames shown above the messages they
 * name, which the owner marks That's me or That's them, or which Parlance knows from My usernames.
 */
internal object ChatNames {

    /**
     * [bubbles] with the lines that are only one of [names] taken out: each message below such a line
     * gets that name as its author, as long as it was under the same username line as the name line
     * itself (or none) and, where senders are known, has the same sender as the first message under
     * it. So a name stops at the next username line, or where someone else's messages start. A message
     * written as "name: words" gets the name as its author and keeps only the words. Names are matched
     * without regard to capitals or a leading @.
     */
    fun attribute(bubbles: List<ChatBubble>, names: List<String>): List<ChatBubble> {
        if (names.isEmpty()) return bubbles
        val out = ArrayList<ChatBubble>(bubbles.size)
        var nextRun = (bubbles.maxOfOrNull { it.nameRun } ?: 0) + 1
        var runName: String? = null
        var run = 0
        var runAuthor: String? = null
        var runUnder = 0
        var runSpeaker: Speaker? = null
        var inRun = false
        for (bubble in bubbles) {
            val nameLine = names.firstOrNull { Usernames.same(it, bubble.text) }
            if (nameLine != null) {
                runName = nameLine
                run = nextRun++
                runAuthor = bubble.author
                runUnder = bubble.nameRun
                runSpeaker = null
                inRun = true
                continue
            }
            val prefixed = names.firstNotNullOfOrNull { name -> Usernames.withoutPrefix(bubble.text, name)?.let { name to it } }
            val otherSender = runSpeaker != null && bubble.speaker != null && bubble.speaker != runSpeaker
            val inherited = inRun && bubble.author == runAuthor && bubble.nameRun == runUnder && !otherSender
            if (!inherited) inRun = false else if (runSpeaker == null) runSpeaker = bubble.speaker
            out += when {
                prefixed != null -> bubble.copy(text = prefixed.second, author = prefixed.first)
                inherited -> bubble.copy(author = runName, nameRun = run)
                else -> bubble
            }
        }
        return out
    }

    /** [names] that name at least one message of [bubbles], each once, in order. */
    fun inUse(names: List<String>, bubbles: List<ChatBubble>): List<String> =
        names.distinctBy { Usernames.key(it) }.filter { name -> bubbles.any { Usernames.same(it.author, name) } }
}
