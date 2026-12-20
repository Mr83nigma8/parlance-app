package app.parlance.core.similarity

import java.text.Normalizer
import java.util.regex.Pattern

private val graphemeOrName = Pattern.compile("""\[\[[^\[\]\r\n]+]]|\X""")
private val apostrophes = Regex("""(?<=[\p{L}\p{N}])['‘’ʼ](?=[\p{L}\p{N}])""")

/** Transient only. A placeholder, flag, keycap or joined emoji occupies one character position. */
internal class Normalized(
    val tokens: List<String>,
    val characters: List<String>,
    val lexical: List<String>,
) {
    override fun toString() = "Normalized(redacted)"
}

internal fun normalize(input: String): Normalized {
    val text = Normalizer.normalize(input, Normalizer.Form.NFKC).lowercase().replace(apostrophes, "")
    val matcher = graphemeOrName.matcher(text)
    val tokens = mutableListOf<String>()
    val characters = mutableListOf<String>()
    val lexical = mutableListOf<String>()
    val word = StringBuilder()

    fun space() {
        if (characters.isNotEmpty()) characters.add(" ")
    }

    fun flush() {
        if (word.isEmpty()) return
        val complete = word.toString()
        tokens.add(complete)
        lexical.add(complete)
        word.clear()
    }

    while (matcher.find()) {
        val cluster = matcher.group()
        val code = cluster.codePointAt(0)
        val name = cluster.startsWith("[[")
        val emoji = '\u20E3' in cluster || '\uFE0F' in cluster ||
            code in 0x1F000..0x1FAFF || code in 0x2600..0x27BF ||
            Character.getType(code) == Character.OTHER_SYMBOL.toInt()
        if (!name && !emoji && Character.isLetterOrDigit(code)) {
            if (word.isEmpty()) space()
            word.append(cluster)
            characters.add(cluster)
        } else {
            flush()
            if (name || emoji) {
                val token = if (name) "[[name]]" else cluster.replace("\uFE0F", "")
                if (token.isEmpty()) continue
                space()
                tokens.add(token)
                characters.add(token)
                if (name) lexical.add(token)
            }
        }
    }
    flush()
    return Normalized(tokens, characters, lexical)
}
