package app.parlance.core.gateway

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Reads the AI gateway's own source (backend/src) and checks that this client still matches it:
 * the goals, tones, limits and App Check header. If the gateway changes, this fails until the app
 * catches up.
 */
class GatewayContractTest {

    private val repositoryRoot: File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "backend/src/routes/schemas.ts").isFile }
            ?: error("Can't find backend/src/routes/schemas.ts above ${File("").absolutePath}")

    private fun source(path: String): String = File(repositoryRoot, path).readText()

    private val schemas = source("backend/src/routes/schemas.ts")

    /** The strings in `export const NAME = [ … ] as const;`. */
    private fun stringList(name: String): List<String> {
        val list = Regex("""export const $name = \[(.*?)] as const;""", RegexOption.DOT_MATCHES_ALL)
            .find(schemas)?.groupValues?.get(1)
            ?: error("$name isn't in schemas.ts any more")
        return Regex(""""([^"]+)"""").findAll(list).map { it.groupValues[1] }.toList()
    }

    /** The number in `export const NAME = 40;` or `export const NAME = 64 * 1024;`. */
    private fun number(text: String, name: String): Int {
        val expression = Regex("""export const $name = ([0-9 *]+);""").find(text)?.groupValues?.get(1)
            ?: error("$name isn't in the gateway's source any more")
        return expression.split("*").map { it.trim().toInt() }.reduce(Int::times)
    }

    @Test
    fun goalsMatchTheGateway() {
        assertEquals(stringList("GOALS"), ReplyGoal.entries.map { it.wireName })
    }

    @Test
    fun tonesMatchTheGateway() {
        assertEquals(stringList("TONES"), ReplyTone.entries.map { it.wireName })
    }

    @Test
    fun limitsMatchTheGateway() {
        assertEquals(number(schemas, "MAX_MESSAGES"), GatewayLimits.MAX_MESSAGES)
        assertEquals(number(schemas, "MAX_MESSAGE_LENGTH"), GatewayLimits.MAX_MESSAGE_LENGTH)
        assertEquals(number(source("backend/src/app.ts"), "BODY_LIMIT_BYTES"), GatewayLimits.MAX_BODY_BYTES)
        val count = Regex("""count: z\.int\(\)\.min\(1\)\.max\((\d+)\)""").find(schemas)?.groupValues?.get(1)
        assertEquals(GatewayLimits.MAX_SUGGESTIONS.toString(), count)
    }

    @Test
    fun speakersMatchTheGateway() {
        val speakers = Regex("""from: z\.enum\(\[(.*?)]\)""").find(schemas)?.groupValues?.get(1)
            ?: error("The message sender field isn't in schemas.ts any more")
        assertEquals(
            Regex(""""([^"]+)"""").findAll(speakers).map { it.groupValues[1] }.toList(),
            Speaker.entries.map { it.wireName },
        )
    }

    @Test
    fun appCheckHeaderMatchesTheGateway() {
        val header = Regex("""APP_CHECK_HEADER = "([^"]+)"""").find(source("backend/src/auth/verifier.ts"))
            ?.groupValues?.get(1)
        assertEquals(header, APP_CHECK_HEADER.lowercase())
    }
}
