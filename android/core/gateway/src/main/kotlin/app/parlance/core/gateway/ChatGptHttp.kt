package app.parlance.core.gateway

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** HTTPS only, and no redirects: one could carry a token or a chat to another address. */
internal fun defaultChatGptClient(): OkHttpClient = chatGptClientBuilder().connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)).build()

/** Everything about the client except the HTTPS-only rule, which tests against a local server skip. */
internal fun chatGptClientBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .readTimeout(90, TimeUnit.SECONDS)
    .followRedirects(false)
    .followSslRedirects(false)

/** Calls to OpenAI. Nothing is logged, and OpenAI's error messages are never read or passed on. */
internal class ChatGptHttp(clientFactory: () -> OkHttpClient) {
    // Built on first use, so opening Settings never starts the HTTP stack.
    private val client: OkHttpClient by lazy(clientFactory)

    /**
     * Sends [request] and gives [read] its answer, which it may read as it comes. Cancelling the coroutine
     * cancels the call. Throws [IOException] when OpenAI can't be reached or the answer breaks off.
     */
    suspend fun <T> ask(request: Request, timeoutSeconds: Long, read: (Response) -> T): T = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        call.timeout().timeout(timeoutSeconds, TimeUnit.SECONDS)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    val value = try {
                        response.use(read)
                    } catch (e: IOException) {
                        continuation.resumeWithException(e)
                        return
                    } catch (e: RuntimeException) {
                        continuation.resumeWithException(IOException("Unreadable answer", e))
                        return
                    }
                    continuation.resume(value)
                }
            },
        )
    }
}

/** Longer answers than this aren't read: none of these comes close. */
private const val MAX_JSON_BYTES = 512L * 1024

/** The body as a JSON object, or null when it's anything else. */
internal fun Response.json(): JsonObject? {
    val source = body.source()
    if (source.request(MAX_JSON_BYTES + 1)) return null
    return source.buffer.readUtf8().toJsonObject()
}

internal fun String.toJsonObject(): JsonObject? = try {
    Json.parseToJsonElement(this) as? JsonObject
} catch (_: IllegalArgumentException) {
    null
}

internal fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }

internal fun JsonObject.number(name: String): Long? = (this[name] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()

internal fun JsonObject.child(name: String): JsonObject? = this[name] as? JsonObject

internal fun JsonObject.list(name: String): JsonArray? = this[name] as? JsonArray

/**
 * OpenAI's own word for what went wrong, such as "invalid_grant", wherever this answer keeps it. Only the
 * code is read, never the message, which can quote what was sent.
 */
internal fun JsonObject.errorCode(): String? {
    var detail = this
    repeat(3) { detail = detail.child("error") ?: detail.child("detail") ?: detail.child("response") ?: return@repeat }
    return (detail.text("error") ?: detail.text("code"))?.takeIf { it.length <= 100 }
}
