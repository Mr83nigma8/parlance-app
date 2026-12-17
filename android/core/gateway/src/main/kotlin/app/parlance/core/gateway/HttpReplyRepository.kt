package app.parlance.core.gateway

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody

/** Header that carries the App Check token (backend/src/auth/verifier.ts). */
internal const val APP_CHECK_HEADER = "X-Firebase-AppCheck"

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/** No answer from the gateway comes close to this; anything bigger isn't read. */
private const val MAX_RESPONSE_BYTES = 64L * 1024

/**
 * The [ReplyRepository] that calls the AI gateway's POST /v1/replies over HTTPS, with the person's
 * Firebase ID token and an App Check token. Make one per app: it keeps a connection pool.
 */
fun httpReplyRepository(
    config: GatewayConfig,
    idTokens: IdTokenProvider,
    appCheckTokens: AppCheckTokenProvider,
): ReplyRepository = HttpReplyRepository(config, idTokens, appCheckTokens, ::defaultGatewayClient)

/** Timeouts that leave room for a model's answer, which can take several seconds. */
internal fun defaultGatewayClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .readTimeout(45, TimeUnit.SECONDS)
    .callTimeout(60, TimeUnit.SECONDS)
    .build()

internal class HttpReplyRepository(
    private val config: GatewayConfig,
    private val idTokens: IdTokenProvider,
    private val appCheckTokens: AppCheckTokenProvider,
    clientFactory: () -> OkHttpClient,
) : ReplyRepository {

    // Built on first use, so a build that isn't connected never starts the HTTP stack.
    private val client: OkHttpClient by lazy(clientFactory)

    override suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome {
        val url = config.repliesUrl() ?: return ReplyOutcome.NotConnected
        return try {
            val idToken = when (val result = idTokens.idToken()) {
                is TokenResult.Token -> result.value
                TokenResult.NotConfigured -> return ReplyOutcome.NotConnected
                TokenResult.SignedOut -> return ReplyOutcome.SignedOut
            }
            val appCheckToken = when (val result = appCheckTokens.appCheckToken()) {
                is TokenResult.Token -> result.value
                TokenResult.NotConfigured, TokenResult.SignedOut -> return ReplyOutcome.NotConnected
            }
            val call = client.newCall(
                Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $idToken")
                    .header(APP_CHECK_HEADER, appCheckToken)
                    .post(request.body.toRequestBody(JSON_MEDIA_TYPE))
                    .build(),
            )
            call.await().toOutcome()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (offline: IOException) {
            ReplyOutcome.NoConnection
        } catch (unexpected: Exception) {
            // Deliberately not logged: messages from lower layers could quote the request.
            ReplyOutcome.Unavailable
        }
    }
}

/** The address of POST /v1/replies, or null when the build has no gateway address. */
internal fun GatewayConfig.repliesUrl(): HttpUrl? =
    baseUrl.trim().toHttpUrlOrNull()?.newBuilder()?.addPathSegments("v1/replies")?.build()

/** What's kept of a response. The body is read, up to a limit, before the connection is released. */
private class RawResponse(val code: Int, val retryAfter: String?, val body: String?)

private fun RawResponse.toOutcome(): ReplyOutcome = when (code) {
    200 -> parseSuggestions(body)?.let { ReplyOutcome.Suggestions(it) } ?: ReplyOutcome.Unavailable
    401 -> ReplyOutcome.SignedOut
    // The gateway sends Retry-After in seconds.
    429 -> ReplyOutcome.LimitReached(retryAfter?.trim()?.toLongOrNull()?.takeIf { it > 0 })
    400, 413, 415 -> ReplyOutcome.Rejected
    else -> ReplyOutcome.Unavailable
}

/** Usable suggestions from a successful answer: trimmed, blank ones dropped, at most five. Null if none. */
private fun parseSuggestions(body: String?): List<ReplySuggestion>? {
    if (body == null) return null
    val answer = try {
        GatewayJson.decodeFromString(RepliesResponseDto.serializer(), body)
    } catch (malformed: IllegalArgumentException) {
        // kotlinx.serialization's SerializationException is an IllegalArgumentException.
        return null
    }
    return answer.suggestions
        .mapNotNull { suggestion ->
            val text = suggestion.text.trim()
            val why = suggestion.why?.trim()?.takeIf { it.isNotEmpty() }
            if (text.isEmpty()) null else ReplySuggestion(text, why)
        }
        .take(GatewayLimits.MAX_SUGGESTIONS)
        .takeIf { it.isNotEmpty() }
}

/** Runs the call without blocking a thread. Cancelling the coroutine cancels the call. */
private suspend fun Call.await(): RawResponse = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val raw = try {
                    response.use { RawResponse(it.code, it.header("Retry-After"), it.bodyText()) }
                } catch (e: IOException) {
                    continuation.resumeWithException(e)
                    return
                }
                continuation.resume(raw)
            }
        },
    )
}

/** The body as text, or null when there's none or it's larger than [MAX_RESPONSE_BYTES]. */
private fun Response.bodyText(): String? {
    val responseBody: ResponseBody = body ?: return null
    val source = responseBody.source()
    if (source.request(MAX_RESPONSE_BYTES + 1)) return null
    return source.buffer.readUtf8()
}
