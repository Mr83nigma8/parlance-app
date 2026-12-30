package app.parlance.core.gateway

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * TEST FAKE of OpenAI on this computer: its discovery document, tokens, signing keys, models and answers, and a
 * browser that taps Allow. Everyone and everything in it is invented. It checks what a real one would.
 */
internal class FakeOpenAi : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val address = "http://127.0.0.1:${server.address.port}"
    val config = ChatGptConfig(issuer = address, api = "$address/v1")

    private val signing: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    /** What the page he sees was opened with. */
    val pages = CopyOnWriteArrayList<Map<String, String>>()

    /** Every form sent for tokens, and every token that was revoked. */
    val forms = CopyOnWriteArrayList<Map<String, String>>()
    val revoked = CopyOnWriteArrayList<String>()

    /** Every request to write, as JSON, and the token it came with. */
    val asked = CopyOnWriteArrayList<String>()
    val tokensUsed = CopyOnWriteArrayList<String>()

    var scopes = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"
    var issuerInDocument = address
    var answeredBy = address
    var tokenAddress = "$address/token"
    var claims: (MutableMap<String, Any>) -> Unit = {}
    var signsWith: KeyPair = signing
    var expiresIn = 3600

    /** He signs in and turns off using his plan: the answer says who he is and holds no tokens. */
    var identityOnly = false

    /** The time in the identities it signs. */
    var clock: () -> Long = System::currentTimeMillis
    var models = """{"models":[{"slug":"gpt-9.1-sol","display_name":"TEST Sol 9.1","visibility":"list"},""" +
        """{"slug":"gpt-9.2-sol","display_name":"TEST Sol 9.2","visibility":"list"},{"slug":"gpt-9.2-astra","display_name":"TEST Astra","visibility":"list"},""" +
        """{"slug":"gpt-hidden","display_name":"TEST Hidden","visibility":"hide"}]}"""

    /** Answers to token requests before the usual one: status and body. */
    val tokenAnswers = ArrayDeque<Pair<Int, String>>()

    /** Answers to writing requests, one each: status and body. */
    val answers = ArrayDeque<Pair<Int, String>>()
    private var issued = 0

    init {
        on("/.well-known/openid-configuration") {
            reply(
                200,
                """{"issuer":"$issuerInDocument","authorization_endpoint":"$address/authorize","token_endpoint":"$tokenAddress",""" +
                    """"jwks_uri":"$address/keys","revocation_endpoint":"$address/revoke"}""",
            )
        }
        on("/keys") {
            val key = signing.public as RSAPublicKey
            reply(200, """{"keys":[{"kty":"RSA","kid":"test-key","use":"sig","n":"${b64(key.modulus.toByteArray())}","e":"${b64(key.publicExponent.toByteArray())}"}]}""")
        }
        on("/token") {
            val form = fields(requestBody.readBytes().decodeToString())
            forms += form
            val planned = synchronized(tokenAnswers) { tokenAnswers.removeFirstOrNull() }
            if (planned != null) reply(planned.first, planned.second) else reply(200, tokensFor(form))
        }
        on("/revoke") {
            revoked += fields(requestBody.readBytes().decodeToString()).getValue("token")
            reply(200, "")
        }
        on("/v1/models") {
            tokensUsed += requestHeaders.getFirst("Authorization")
            reply(200, models)
        }
        on("/v1/responses") {
            tokensUsed += requestHeaders.getFirst("Authorization")
            asked += requestBody.readBytes().decodeToString()
            val (status, body) = synchronized(answers) { answers.removeFirst() }
            reply(status, body)
        }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool { task -> Thread(task).apply { isDaemon = true } }
        server.start()
    }

    private fun on(path: String, answer: HttpExchange.() -> Unit) {
        server.createContext(path) { exchange -> exchange.use { it.answer() } }
    }

    private fun HttpExchange.reply(status: Int, body: String) {
        val bytes = body.toByteArray()
        sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) responseBody.write(bytes)
    }

    private fun tokensFor(form: Map<String, String>): String {
        val clientId = form.getValue("client_id")
        val page = pages.lastOrNull().orEmpty()
        if (form["grant_type"] == "authorization_code") {
            check(form["code"] == "test-code" && form["redirect_uri"] == page["redirect_uri"] && form["resource"] == config.api) { "Wrong exchange" }
            check(b64(MessageDigest.getInstance("SHA-256").digest(form.getValue("code_verifier").toByteArray())) == page["code_challenge"]) { "Wrong verifier" }
        }
        issued++
        val now = clock() / 1000
        val said = linkedMapOf<String, Any>(
            "iss" to address, "aud" to clientId, "sub" to "test-user", "email" to "test@example.com",
            "iat" to now, "exp" to now + 600,
        )
        if (form["grant_type"] == "authorization_code") said["nonce"] = page.getValue("nonce")
        claims(said)
        if (identityOnly) return """{"id_token":"${signed(said)}","scope":"openid profile email"}"""
        return """{"access_token":"test-access-$issued","refresh_token":"test-refresh-$issued","id_token":"${signed(said)}",""" +
            """"token_type":"Bearer","expires_in":$expiresIn,"scope":"$scopes"}"""
    }

    private fun signed(claims: Map<String, Any>): String {
        val body = claims.entries.joinToString(",", "{", "}") { (name, value) -> "\"$name\":" + if (value is Number) "$value" else "\"$value\"" }
        val text = b64("""{"alg":"RS256","kid":"test-key"}""".toByteArray()) + "." + b64(body.toByteArray())
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(signsWith.private)
            update(text.toByteArray())
            sign()
        }
        return "$text.${b64(signature)}"
    }

    /** He taps Allow: OpenAI's page sends the browser back with a code, and a registration the first time. */
    val allows: (URI) -> Boolean = { page ->
        val said = fields(page.rawQuery)
        pages += said
        browse(
            said.getValue("redirect_uri"),
            "code" to "test-code", "state" to said.getValue("state"), "scope" to scopes, "client_id" to "oaiapp_test", "iss" to answeredBy,
        )
        true
    }

    /** He taps Cancel. */
    val declines: (URI) -> Boolean = { page ->
        val said = fields(page.rawQuery)
        pages += said
        browse(said.getValue("redirect_uri"), "error" to "access_denied", "state" to said.getValue("state"))
        true
    }

    /** The browser opens an address on its own time, like a real one. */
    fun browse(address: String, vararg query: Pair<String, String>) {
        thread(isDaemon = true) { visit(address, *query) }
    }

    fun visit(address: String, vararg query: Pair<String, String>, method: String = "GET"): Pair<Int, String> {
        val asked = query.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }
        val connection = URI("$address?$asked").toURL().openConnection() as HttpURLConnection
        connection.requestMethod = method
        val status = connection.responseCode
        val page = (if (status < 400) connection.inputStream else connection.errorStream)?.readBytes()?.decodeToString().orEmpty()
        return status to page
    }

    /** A finished answer as OpenAI streams it, in two pieces. */
    fun streamed(text: String): String {
        val half = text.length / 2
        return listOf(text.take(half), text.drop(half)).joinToString("") { "event: response.output_text.delta\ndata: {\"type\":\"response.output_text.delta\",\"delta\":${quoted(it)}}\n\n" } +
            "event: response.completed\ndata: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\"}}\n\n"
    }

    override fun close() = server.stop(0)

    companion object {
        private fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun quoted(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

        fun fields(query: String): Map<String, String> = query.split('&').filter { '=' in it }
            .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
    }
}

/** TEST FAKE: the connection in memory. [broken]: it can't be read. */
internal class MemoryChatGptStore(@Volatile var saved: ChatGptConnection? = null) : ChatGptStore {
    var broken = false
    val saves = CopyOnWriteArrayList<ChatGptConnection>()

    override suspend fun load(): ChatGptConnection? = if (broken) error("TEST broken") else saved

    override suspend fun save(connection: ChatGptConnection) {
        saves += connection
        saved = connection
    }

    override suspend fun delete() {
        saved = null
    }
}
