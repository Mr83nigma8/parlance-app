package app.parlance.core.gateway

import java.io.Closeable
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

internal sealed interface SignInResult {
    class SignedIn(val connection: ChatGptConnection) : SignInResult {
        override fun toString(): String = "SignedIn"
    }

    data class Failed(val problem: ChatGptProblem) : SignInResult
}

/** What a first sign-in is asked for with. OpenAI answers with a registration of Parlance's own. */
private const val NEW_REGISTRATION = "dynamic_agent_client"
private const val APP_NAME = "Parlance"
private const val PLAN_USE = "chatgpt.tokens.use.direct"
private const val SCOPES = "openid profile email offline_access resource.invoke $PLAN_USE"

/**
 * Sign in with ChatGPT for an app that runs on one's own device, as OpenAI describes it
 * (https://developers.openai.com/siwc/token-sharing-open-source/sign-in): OAuth with PKCE in the phone's
 * browser, which hands the answer to an address that exists only on this phone and only while he signs in.
 * There's no secret in the app, and no password ever reaches it.
 */
internal class ChatGptSignIn(
    private val config: ChatGptConfig,
    private val http: ChatGptHttp,
    private val now: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    /** OpenAI's addresses, from its own discovery document. */
    private class Provider(val authorize: String, val token: String, val revoke: String?, val keys: String)

    private var known: Provider? = null

    private suspend fun provider(): Provider {
        known?.let { return it }
        val found = http.ask(Request.Builder().url("${config.issuer}/.well-known/openid-configuration").build(), SHORT_SECONDS) { response ->
            val body = response.json().takeIf { response.isSuccessful }
            // Every address has to belong to who signs him in: a token must never go anywhere else.
            fun address(name: String): String? = body?.text(name)?.takeIf { it.isOn(config.issuer) }
            if (body?.text("issuer") != config.issuer) return@ask null
            Provider(
                authorize = address("authorization_endpoint") ?: return@ask null,
                token = address("token_endpoint") ?: return@ask null,
                revoke = address("revocation_endpoint"),
                keys = address("jwks_uri") ?: return@ask null,
            )
        } ?: throw IOException("No sign-in configuration")
        known = found
        return found
    }

    private fun String.isOn(origin: String): Boolean {
        val mine = toHttpUrlOrNull() ?: return false
        val its = origin.toHttpUrl()
        return mine.scheme == its.scheme && mine.host == its.host && mine.port == its.port
    }

    /**
     * One sign-in, from opening the browser to a checked identity.
     *
     * @param before the connection to renew, for the same account, or null for a new one.
     * @param answered the browser has come back with an answer, so Parlance can come to the front again.
     */
    suspend fun run(before: ChatGptConnection?, open: suspend (URI) -> Boolean, answered: suspend () -> Unit): SignInResult = try {
        val provider = provider()
        val state = secret()
        val nonce = secret()
        val verifier = secret()
        PhoneOnlyAddress(state, before?.clientId, config.issuer).use { address ->
            val page = authorizePage(provider, before, address.redirect, state, nonce, verifier)
            if (!open(page)) return@use SignInResult.Failed(ChatGptProblem.NOT_SIGNED_IN)
            val answer = withTimeoutOrNull(WAIT_MILLIS) { address.answer() } ?: return@use SignInResult.Failed(ChatGptProblem.NOT_SIGNED_IN)
            answered()
            when (answer) {
                BrowserAnswer.Declined -> SignInResult.Failed(ChatGptProblem.NOT_SIGNED_IN)
                BrowserAnswer.Unusable -> SignInResult.Failed(ChatGptProblem.NEEDS_UPDATE)
                is BrowserAnswer.Code -> exchange(provider, before, answer, address.redirect, nonce, verifier)
            }
        }
    } catch (_: IOException) {
        SignInResult.Failed(ChatGptProblem.NO_CONNECTION)
    }

    private fun authorizePage(provider: Provider, before: ChatGptConnection?, redirect: String, state: String, nonce: String, verifier: String): URI {
        val page = provider.authorize.toHttpUrl().newBuilder()
            .setQueryParameter("client_id", before?.clientId ?: NEW_REGISTRATION)
            .setQueryParameter("response_type", "code")
            .setQueryParameter("redirect_uri", redirect)
            .setQueryParameter("scope", SCOPES)
            .setQueryParameter("resource", config.api)
            .setQueryParameter("state", state)
            .setQueryParameter("nonce", nonce)
            .setQueryParameter("code_challenge_method", "S256")
            .setQueryParameter("code_challenge", base64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
            .setQueryParameter("ext_agent_host_id", hostId(before))
        if (before?.clientId == null) page.setQueryParameter("agent_name_hint", APP_NAME)
        before?.email?.let { page.setQueryParameter("login_hint", it) }
        // He said no to using his plan before, so OpenAI has to ask again.
        if (before != null && !before.mayWrite) page.setQueryParameter("prompt", "consent")
        return page.build().toUri()
    }

    /** This phone, as a random number that says nothing about it. The same one for as long as he stays connected. */
    private fun hostId(before: ChatGptConnection?): String = before?.hostId ?: newHostId

    private val newHostId: String by lazy { newChatGptHostId(random) }

    private suspend fun exchange(
        provider: Provider,
        before: ChatGptConnection?,
        answer: BrowserAnswer.Code,
        redirect: String,
        nonce: String,
        verifier: String,
    ): SignInResult {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", answer.clientId)
            .add("code", answer.code)
            .add("code_verifier", verifier)
            .add("redirect_uri", redirect)
            .add("resource", config.api)
            .build()
        // Android may hold back the internet until Parlance is in front again, a moment after the browser.
        val tokens = when (val answered = patiently { tokens(provider, form) }) {
            is TokenAnswer.Given -> answered.tokens
            is TokenAnswer.Refused -> return SignInResult.Failed(if (answered.status >= 500) ChatGptProblem.UNAVAILABLE else ChatGptProblem.NEEDS_UPDATE)
        }
        val identity = tokens.idToken?.let { verified(provider, it, answer.clientId, nonce) } ?: return SignInResult.Failed(ChatGptProblem.UNAVAILABLE)
        // The same registration only ever belongs to the account it was made for.
        if (before?.subject != null && before.subject != identity.subject) return SignInResult.Failed(ChatGptProblem.NOT_SIGNED_IN)
        val base = before ?: ChatGptConnection(newHostId)
        return SignInResult.SignedIn(
            base.with(
                clientId = answer.clientId,
                subject = identity.subject,
                email = identity.email ?: base.email,
                accessToken = tokens.access,
                refreshToken = tokens.refresh,
                expiresAtMillis = tokens.expiresAtMillis,
                mayWrite = tokens.access != null && PLAN_USE in tokens.scopes,
            ),
        )
    }

    /** Trades the renewal token for a new pair. OpenAI takes each one once. */
    suspend fun renew(saved: ChatGptConnection, clientId: String, renewal: String): SignInResult = try {
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("client_id", clientId)
            .add("refresh_token", renewal)
            .add("resource", config.api)
            .build()
        when (val answered = tokens(provider(), form)) {
            is TokenAnswer.Refused -> SignInResult.Failed(
                when {
                    answered.code in ENDED -> ChatGptProblem.SIGN_IN_AGAIN
                    answered.status >= 500 || answered.status == 429 -> ChatGptProblem.UNAVAILABLE
                    else -> ChatGptProblem.SIGN_IN_AGAIN
                },
            )
            is TokenAnswer.Given -> {
                val tokens = answered.tokens
                // It came straight from OpenAI over HTTPS in answer to his own renewal, so a new identity only has to match.
                val identity = tokens.idToken?.let { claims(it, clientId) }
                if (identity != null && identity.subject != saved.subject) {
                    SignInResult.Failed(ChatGptProblem.SIGN_IN_AGAIN)
                } else if (tokens.access == null) {
                    SignInResult.Failed(ChatGptProblem.UNAVAILABLE)
                } else {
                    SignInResult.SignedIn(
                        saved.with(
                            accessToken = tokens.access,
                            refreshToken = tokens.refresh ?: renewal,
                            expiresAtMillis = tokens.expiresAtMillis,
                            // Left out when nothing changed.
                            mayWrite = if (tokens.scopes.isEmpty()) saved.mayWrite else PLAN_USE in tokens.scopes,
                        ),
                    )
                }
            }
        }
    } catch (_: IOException) {
        SignInResult.Failed(ChatGptProblem.NO_CONNECTION)
    }

    /** Tells OpenAI to end the renewal token. If that can't be done now, he can remove Parlance in ChatGPT's own settings. */
    suspend fun revoke(clientId: String, renewal: String) {
        try {
            val address = provider().revoke ?: return
            val form = FormBody.Builder().add("token", renewal).add("token_type_hint", "refresh_token").add("client_id", clientId).build()
            http.ask(Request.Builder().url(address).post(form).build(), SHORT_SECONDS) { it.code }
        } catch (_: IOException) {
            // Forgotten here either way.
        }
    }

    /** Tries again for a few seconds when OpenAI can't be reached. */
    private suspend fun <T> patiently(call: suspend () -> T): T {
        repeat(MORE_TRIES) {
            try {
                return call()
            } catch (_: IOException) {
                delay(PAUSE_MILLIS)
            }
        }
        return call()
    }

    /** [access] is null when he signed in without letting Parlance use his plan: then there's only who he is. */
    private class Tokens(val access: String?, val refresh: String?, val idToken: String?, val expiresAtMillis: Long, val scopes: Set<String>)

    private sealed interface TokenAnswer {
        class Given(val tokens: Tokens) : TokenAnswer

        class Refused(val status: Int, val code: String?) : TokenAnswer
    }

    private suspend fun tokens(provider: Provider, form: FormBody): TokenAnswer =
        http.ask(Request.Builder().url(provider.token).header("Accept", "application/json").post(form).build(), SHORT_SECONDS) { response ->
            val body = response.json()
            if (!response.isSuccessful) return@ask TokenAnswer.Refused(response.code, body?.errorCode())
            if (body == null) throw IOException("Not JSON")
            val scopes = body.text("scope").orEmpty().split(' ').filter { it.isNotEmpty() }.toSet()
            val access = body.text("access_token")
            val seconds = body.number("expires_in") ?: 0
            val usable = if (access == null) PLAN_USE !in scopes else seconds > 0 && body.text("token_type").equals("bearer", ignoreCase = true)
            if (!usable) throw IOException("Incomplete tokens")
            TokenAnswer.Given(Tokens(access, body.text("refresh_token"), body.text("id_token"), now() + seconds * 1_000, scopes))
        }

    private class Identity(val subject: String, val email: String?, val nonce: String?)

    /** Who signed in, once OpenAI's signature, the audience, the time and this very attempt all fit. */
    private suspend fun verified(provider: Provider, token: String, clientId: String, nonce: String): Identity? {
        val parts = token.split('.')
        if (parts.size != 3) return null
        val header = decoded(parts[0])?.decodeToString()?.toJsonObject() ?: return null
        if (header.text("alg") != "RS256") return null
        val keys = http.ask(Request.Builder().url(provider.keys).build(), SHORT_SECONDS) { response -> response.json().takeIf { response.isSuccessful } }
            ?: throw IOException("No signing keys")
        val key = keys.list("keys").orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it.text("kty") == "RSA" && it.text("kid") == header.text("kid") } ?: return null
        val signed = try {
            val modulus = BigInteger(1, decoded(key.text("n")) ?: return null)
            val exponent = BigInteger(1, decoded(key.text("e")) ?: return null)
            Signature.getInstance("SHA256withRSA").run {
                initVerify(KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent)))
                update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
                verify(decoded(parts[2]) ?: return null)
            }
        } catch (_: GeneralSecurityException) {
            false
        }
        return if (signed) claims(token, clientId)?.takeIf { it.nonce == nonce } else null
    }

    /** What the token says about who it's for and when, or null when it isn't for Parlance or not for now. */
    private fun claims(token: String, clientId: String): Identity? {
        val claims = token.split('.').getOrNull(1)?.let(::decoded)?.decodeToString()?.toJsonObject() ?: return null
        val audience = (claims["aud"] as? JsonPrimitive)?.content?.let(::listOf)
            ?: claims.list("aud").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        val party = claims.text("azp")
        val ends = claims.number("exp") ?: return null
        val fits = claims.text("iss") == config.issuer && clientId in audience &&
            (party == null || party == clientId) && (audience.size == 1 || party == clientId) &&
            ends * 1_000 > now() - SKEW_MILLIS
        if (!fits) return null
        return Identity(claims.text("sub") ?: return null, claims.text("email"), claims.text("nonce"))
    }

    private fun secret(): String = base64(ByteArray(32).also(random::nextBytes))

    private companion object {
        /** The answers that mean this sign-in is over, rather than that something went wrong for a moment. */
        val ENDED = setOf(
            "invalid_grant", "invalid_client", "invalid_refresh_token", "token_expired",
            "refresh_token_expired", "refresh_token_invalidated", "refresh_token_reused",
        )
        const val SHORT_SECONDS = 30L
        const val WAIT_MILLIS = 10 * 60_000L
        const val SKEW_MILLIS = 5_000L
        const val MORE_TRIES = 4
        const val PAUSE_MILLIS = 1_000L
    }
}

private fun base64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

private fun decoded(text: String?): ByteArray? = try {
    text?.let { Base64.getUrlDecoder().decode(it.trimEnd('=')) }
} catch (_: IllegalArgumentException) {
    null
}

internal fun newChatGptHostId(random: SecureRandom = SecureRandom()): String {
    val bytes = ByteArray(16).also(random::nextBytes)
    bytes[6] = (bytes[6].toInt() and 0x0F or 0x40).toByte()
    bytes[8] = (bytes[8].toInt() and 0x3F or 0x80).toByte()
    val hex = bytes.joinToString("") { "%02x".format(it) }
    return "urn:uuid:${hex.take(8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
}

/** What the browser brought back. */
internal sealed interface BrowserAnswer {
    class Code(val code: String, val clientId: String) : BrowserAnswer {
        override fun toString(): String = "Code"
    }

    /** He said no. */
    data object Declined : BrowserAnswer

    /** Something Parlance doesn't understand. */
    data object Unusable : BrowserAnswer
}

/**
 * The address the browser returns to: a tiny server on this phone's own 127.0.0.1, which nothing outside the
 * phone can reach, open only while he signs in. It answers one path, and only for the attempt that knows
 * [state], so another app on the phone can't slip in an answer of its own. OpenAI also says that it's
 * [issuer] who answers.
 */
internal class PhoneOnlyAddress(private val state: String, private val savedClientId: String?, private val issuer: String) : Closeable {
    private val server: ServerSocket = listOf(USUAL_PORT, ANY_PORT).firstNotNullOfOrNull(::openOn) ?: throw IOException("No free port")
    private val host = "127.0.0.1:${server.localPort}"
    private val heard = CompletableDeferred<BrowserAnswer>()
    val redirect: String = "http://$host$PATH"

    init {
        thread(isDaemon = true, name = "chatgpt-sign-in", block = ::listen)
    }

    private fun openOn(port: Int): ServerSocket? {
        val socket = ServerSocket()
        return try {
            socket.bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port), WAITING)
            socket
        } catch (_: IOException) {
            socket.close()
            null
        }
    }

    /** Waits for the browser. */
    suspend fun answer(): BrowserAnswer = heard.await()

    /** Anything that isn't this attempt's answer is turned away, and the wait goes on until [close]. */
    private fun listen() {
        while (!heard.isCompleted) {
            val caller = try {
                server.accept()
            } catch (_: IOException) {
                heard.complete(BrowserAnswer.Unusable)
                return
            }
            try {
                caller.use(::hear)?.let(heard::complete)
            } catch (_: IOException) {
                // Someone else's half a request.
            }
        }
    }

    private fun hear(caller: Socket): BrowserAnswer? {
        caller.soTimeout = CALLER_TIMEOUT_MILLIS
        val lines = head(caller)
        val request = lines.firstOrNull().orEmpty().split(' ')
        val calledHost = lines.drop(1).firstOrNull { it.startsWith("host:", ignoreCase = true) }?.substringAfter(':')?.trim()
        val target = request.getOrNull(1).orEmpty()
        if (request.firstOrNull() != "GET" || calledHost != host || target.substringBefore('?') != PATH) {
            say(caller, "404 Not Found", "Nothing here.")
            return null
        }
        val said = target.substringAfter('?', "").split('&').filter { '=' in it }
            .groupBy({ it.substringBefore('=') }, { plain(it.substringAfter('=')) })
        val sameAttempt = said["state"]?.singleOrNull()?.let { MessageDigest.isEqual(it.toByteArray(), state.toByteArray()) } == true
        if (!sameAttempt) {
            say(caller, "400 Bad Request", "This isn't the sign-in Parlance is waiting for. Go back to Parlance and start again.")
            return null
        }
        val answer = read(said)
        say(caller, "200 OK", if (answer is BrowserAnswer.Code) "Done. Parlance is finishing up. You can go back to it now." else "Not signed in. You can go back to Parlance.")
        return answer
    }

    private fun read(said: Map<String, List<String>>): BrowserAnswer {
        if (said["iss"]?.any { it != issuer } == true) return BrowserAnswer.Unusable
        said["error"]?.let { return if (it.singleOrNull() == "access_denied") BrowserAnswer.Declined else BrowserAnswer.Unusable }
        val code = said["code"]?.singleOrNull()?.takeIf { it.isNotEmpty() } ?: return BrowserAnswer.Unusable
        val issued = said["client_id"]
        if (issued != null && issued.size != 1) return BrowserAnswer.Unusable
        val clientId = issued?.single() ?: savedClientId
        val usable = clientId != null && CLIENT_ID.matches(clientId) && clientId != NEW_REGISTRATION && (savedClientId == null || clientId == savedClientId)
        return if (usable) BrowserAnswer.Code(code, checkNotNull(clientId)) else BrowserAnswer.Unusable
    }

    /** The request's first line and headers, never more than a page reasonably sends. */
    private fun head(caller: Socket): List<String> {
        val input = caller.getInputStream()
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next < 0 || head.length >= MAX_HEAD) break
            head.append(next.toChar())
        }
        return head.toString().split("\r\n")
    }

    private fun say(caller: Socket, status: String, words: String) {
        val page = "<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">" +
            "<title>Parlance</title><style>body{background:#0b0b0b;color:#f5e6b8;font:18px system-ui;margin:20vh 24px;text-align:center}</style><p>$words</p></html>"
        val body = page.toByteArray()
        val header = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\n" +
            "Referrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'\r\nConnection: close\r\n\r\n"
        caller.getOutputStream().run {
            write(header.toByteArray(Charsets.US_ASCII))
            write(body)
            flush()
        }
    }

    private fun plain(encoded: String): String = try {
        URLDecoder.decode(encoded, "UTF-8")
    } catch (_: IllegalArgumentException) {
        ""
    }

    override fun close() = server.close()

    private companion object {
        const val PATH = "/auth/callback"
        const val USUAL_PORT = 1455
        const val ANY_PORT = 0
        const val WAITING = 8
        const val CALLER_TIMEOUT_MILLIS = 10_000
        const val MAX_HEAD = 16 * 1024
        val CLIENT_ID = Regex("[A-Za-z0-9_-]{1,200}")
    }
}
