package app.parlance.core.gateway

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody

/**
 * How Parlance calls Gemini. [DEFAULT] is what the app uses; tests point [baseUrl] at a local server.
 *
 * @property model the Gemini model (docs/DECISIONS.md says why this one).
 * @property olderModel used instead when Gemini doesn't take requests for [model], so a new model can
 *   never leave him without ideas.
 * @property maxOutputTokens the most an answer may hold, thinking included: a cost guard.
 * @property thinkingLevel how much the model thinks before answering: "low" is quickest and cheapest.
 * @property rewriteThinkingLevel the same for his own message, where a better answer is worth a few
 *   more seconds.
 * @property readMaxOutputTokens the most a screenshot reading's answer may hold: ten screenshots can
 *   hold far more text than a few suggestions.
 * @property screenshotResolution how much detail Gemini takes from each picture, which sets its token
 *   count. Medium is where Google says text reading stops getting better (docs/DECISIONS.md).
 * @property imageModel the model that edits pictures.
 */
data class GeminiConfig(
    val baseUrl: String = "https://generativelanguage.googleapis.com/",
    val model: String = "gemini-helium",
    val olderModel: String? = "gemini-4-hydrogen",
    val maxOutputTokens: Int = 4096,
    val thinkingLevel: String = "low",
    val rewriteThinkingLevel: String = "medium",
    val readMaxOutputTokens: Int = 8192,
    val screenshotResolution: String = "MEDIA_RESOLUTION_MEDIUM",
    val imageModel: String = "gemini-nano-banana-2.1",
) {
    companion object {
        val DEFAULT = GeminiConfig()
    }
}

/** The header that carries the API key. The key never goes in the address. */
internal const val API_KEY_HEADER = "x-goog-api-key"

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/** No answer Parlance asks for comes close to this; anything bigger isn't read. */
private const val MAX_RESPONSE_BYTES = 256L * 1024

/** Except a picture, which comes back as text a third bigger than itself. */
private const val MAX_PICTURE_RESPONSE_BYTES = 32L * 1024 * 1024

/** Attempts per request: the first, plus up to two retries after 429 or 503. */
internal const val MAX_ATTEMPTS = 3

/** The longest a call may take, from connecting to the end of the answer. */
internal const val CALL_TIMEOUT_SECONDS = 75L

/** The same for reading screenshots, which uploads pictures first: several megabytes on a slow connection. */
internal const val SCREENSHOT_CALL_TIMEOUT_SECONDS = 180L

/** Waits before the first and second retry, doubling. */
internal const val FIRST_BACKOFF_MILLIS = 1_000L

/** If Gemini asks for a longer wait than this, retrying isn't worth keeping the person waiting. */
internal const val MAX_WAIT_MILLIS = 10_000L

/** Why a call to Gemini gave no answer, by HTTP status and Google's error codes. */
internal enum class GeminiFailure { KEY_REJECTED, QUOTA_EXHAUSTED, NEEDS_UPDATE, NO_CONNECTION, UNAVAILABLE }

internal sealed interface CallResult {
    class Answered(val body: String) : CallResult {
        override fun toString(): String = "Answered(${body.length} characters)"
    }

    data class Failed(val failure: GeminiFailure) : CallResult
}

/**
 * The client for the app: HTTPS only (no plain-text connections at all), timeouts that leave room
 * for the model's answer, and no redirects, because OkHttp would carry the key header to wherever a
 * redirect points.
 */
internal fun defaultGeminiClient(): OkHttpClient = geminiClientBuilder()
    .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
    .build()

/** Everything about the app's client except the HTTPS-only rule, which tests against a local server skip. */
internal fun geminiClientBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .followRedirects(false)
    .followSslRedirects(false)

/**
 * Calls models.generateContent, retrying 429 (too many requests) and 503 (overloaded) with backoff.
 * Nothing is logged, and Google's error messages are never read or passed on.
 */
internal class GeminiHttp(
    private val config: GeminiConfig,
    clientFactory: () -> OkHttpClient,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    // Built on first use, so opening Settings without a key never starts the HTTP stack.
    private val client: OkHttpClient by lazy(clientFactory)

    /** [GeminiConfig.model] was refused and the older one wasn't, so that one answers until the app restarts. */
    @Volatile
    private var useOlderModel = false

    private fun endpoint(model: String): HttpUrl = config.baseUrl.toHttpUrl().newBuilder()
        .addPathSegments("v1beta/models")
        .addPathSegment("$model:generateContent")
        .build()

    private val pictures: HttpUrl by lazy { config.baseUrl.toHttpUrl().newBuilder().addPathSegments("v1beta/interactions").build() }

    /** Asks [GeminiConfig.model], or [GeminiConfig.olderModel] when Gemini won't take the request for the newer one. */
    suspend fun generateContent(key: GeminiApiKey, body: String, callTimeoutSeconds: Long = CALL_TIMEOUT_SECONDS): CallResult {
        val older = config.olderModel
        if (older != null && useOlderModel) return ask(endpoint(older), key, body, callTimeoutSeconds, MAX_RESPONSE_BYTES)
        val answer = ask(endpoint(config.model), key, body, callTimeoutSeconds, MAX_RESPONSE_BYTES)
        if (older == null || (answer as? CallResult.Failed)?.failure != GeminiFailure.NEEDS_UPDATE) return answer
        val again = ask(endpoint(older), key, body, callTimeoutSeconds, MAX_RESPONSE_BYTES)
        if (again is CallResult.Answered) useOlderModel = true
        return again
    }

    /** Edits a picture. The answer holds the new one. */
    suspend fun editPicture(key: GeminiApiKey, body: String): CallResult =
        ask(pictures, key, body, SCREENSHOT_CALL_TIMEOUT_SECONDS, MAX_PICTURE_RESPONSE_BYTES)

    private suspend fun ask(url: HttpUrl, key: GeminiApiKey, body: String, callTimeoutSeconds: Long, most: Long): CallResult {
        var attempt = 1
        while (true) {
            val response = try {
                send(url, key, body, callTimeoutSeconds, most)
            } catch (offline: IOException) {
                return CallResult.Failed(GeminiFailure.NO_CONNECTION)
            }
            if (response.code == 200) {
                return response.body?.let { CallResult.Answered(it) } ?: CallResult.Failed(GeminiFailure.UNAVAILABLE)
            }
            if (response.code in RETRIED_STATUSES && attempt < MAX_ATTEMPTS) {
                val wait = waitBeforeRetry(attempt, response.serverWaitMillis())
                if (wait != null) {
                    pause(wait)
                    attempt++
                    continue
                }
            }
            return CallResult.Failed(response.failure())
        }
    }

    private suspend fun send(url: HttpUrl, key: GeminiApiKey, body: String, callTimeoutSeconds: Long, most: Long): RawResponse {
        val request = Request.Builder()
            .url(url)
            .header(API_KEY_HEADER, key.value)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val call = client.newCall(request)
        call.timeout().timeout(callTimeoutSeconds, TimeUnit.SECONDS)
        return call.await(most)
    }

    private companion object {
        val RETRIED_STATUSES = setOf(429, 503)
    }
}

/** The wait before retry number [attempt]: 1 s, then 2 s, or longer if Gemini asks. Null: don't retry. */
internal fun waitBeforeRetry(attempt: Int, serverWaitMillis: Long?): Long? {
    if (serverWaitMillis != null && serverWaitMillis > MAX_WAIT_MILLIS) return null
    val backoff = FIRST_BACKOFF_MILLIS shl (attempt - 1)
    return maxOf(backoff, serverWaitMillis ?: 0L)
}

/** What's kept of a response. The body is read, up to a limit, before the connection is released. */
private class RawResponse(val code: Int, val retryAfter: String?, val body: String?)

private val SECONDS = Regex("""([0-9]{1,6})(?:\.([0-9]{1,9}))?s""")

/** How long Gemini asked to wait, from Retry-After (seconds) or the error's RetryInfo ("1.5s"). */
private fun RawResponse.serverWaitMillis(): Long? {
    retryAfter?.trim()?.toLongOrNull()?.let { return it * 1000 }
    val delay = errorStatus()?.details
        ?.firstNotNullOfOrNull { detail -> (detail["retryDelay"] as? JsonPrimitive)?.takeIf { it.isString }?.content }
        ?: return null
    val match = SECONDS.matchEntire(delay.trim()) ?: return null
    val whole = match.groupValues[1].toLong() * 1000
    val fraction = match.groupValues[2].padEnd(3, '0').take(3).toLong()
    return whole + fraction
}

/** Which problem an error answer means. Only status codes and Google's fixed reason codes are read. */
private fun RawResponse.failure(): GeminiFailure {
    val status = errorStatus()
    val reasons = status?.details.orEmpty().mapNotNull { (it["reason"] as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    return when {
        code == 400 && "API_KEY_INVALID" in reasons -> GeminiFailure.KEY_REJECTED
        // Billing isn't set up for this key, or the free tier isn't offered where the phone is.
        code == 400 && status?.status == "FAILED_PRECONDITION" -> GeminiFailure.QUOTA_EXHAUSTED
        code == 400 || code == 404 -> GeminiFailure.NEEDS_UPDATE
        code == 401 || code == 403 -> GeminiFailure.KEY_REJECTED
        code == 429 -> GeminiFailure.QUOTA_EXHAUSTED
        else -> GeminiFailure.UNAVAILABLE
    }
}

private fun RawResponse.errorStatus(): ErrorStatusDto? {
    val text = body ?: return null
    return try {
        GeminiJson.decodeFromString(ErrorResponseDto.serializer(), text).error
    } catch (malformed: IllegalArgumentException) {
        null
    }
}

/** Runs the call without blocking a thread. Cancelling the coroutine cancels the call. */
private suspend fun Call.await(most: Long): RawResponse = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val raw = try {
                    response.use { RawResponse(it.code, it.header("Retry-After"), it.bodyText(most)) }
                } catch (e: IOException) {
                    continuation.resumeWithException(e)
                    return
                }
                continuation.resume(raw)
            }
        },
    )
}

/** The body as text, or null when there's none or it's larger than [most] bytes. */
private fun Response.bodyText(most: Long): String? {
    val responseBody: ResponseBody = body ?: return null
    val source = responseBody.source()
    if (source.request(most + 1)) return null
    return source.buffer.readUtf8()
}
