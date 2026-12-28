package app.parlance.feature.reply

import android.content.Context
import app.parlance.core.common.ChatSource
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplySpice
import app.parlance.core.gateway.ReplyTone

/** The goal, tone and spice he used last in one app or on one website. */
data class LastChoice(val goal: ReplyGoal, val tone: ReplyTone, val spice: ReplySpice)

/**
 * Starts each app where he left off (owner-delegated, 2026-12-28). It keeps only the app's package name
 * or the website's domain, and the three choices: never a chat, a name or his own words for a tone.
 */
interface LastChoices {
    fun on(source: ChatSource): LastChoice?

    fun remember(source: ChatSource, choice: LastChoice)
}

/** Remembers nothing. */
object NoLastChoices : LastChoices {
    override fun on(source: ChatSource): LastChoice? = null
    override fun remember(source: ChatSource, choice: LastChoice) = Unit
}

/** [LastChoices] in Parlance's own private storage on the phone. */
class PhoneLastChoices(context: Context) : LastChoices {
    private val kept by lazy { context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE) }

    override fun on(source: ChatSource): LastChoice? {
        val parts = kept.getString(source.key, null)?.split(',') ?: return null
        if (parts.size != 3) return null
        return LastChoice(
            goal = ReplyGoal.entries.firstOrNull { it.name == parts[0] } ?: return null,
            tone = ReplyTone.entries.firstOrNull { it.name == parts[1] } ?: return null,
            spice = ReplySpice.entries.firstOrNull { it.name == parts[2] } ?: return null,
        )
    }

    override fun remember(source: ChatSource, choice: LastChoice) {
        kept.edit().putString(source.key, listOf(choice.goal, choice.tone, choice.spice).joinToString(",") { it.name }).apply()
    }

    private val ChatSource.key: String get() = site ?: app

    private companion object {
        const val FILE = "reply_last_choices"
    }
}
