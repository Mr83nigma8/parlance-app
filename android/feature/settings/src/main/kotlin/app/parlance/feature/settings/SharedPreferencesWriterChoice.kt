package app.parlance.feature.settings

import android.content.Context
import app.parlance.core.gateway.Writer
import app.parlance.core.gateway.WriterChoice

/** Keeps who writes his replies, Gemini or ChatGPT, in a small private preferences file. Nothing else is in it. */
internal class SharedPreferencesWriterChoice(context: Context) : WriterChoice {

    private val preferences = context.applicationContext.getSharedPreferences("parlance-writer", Context.MODE_PRIVATE)

    override val writer: Writer
        get() = Writer.entries.firstOrNull { it.name == preferences.getString(WRITER, null) } ?: Writer.GEMINI

    override fun choose(writer: Writer) = preferences.edit().putString(WRITER, writer.name).apply()

    private companion object {
        const val WRITER = "writer"
    }
}
