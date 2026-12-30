package app.parlance.core.gateway

import java.io.IOException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

internal sealed interface ModelsResult {
    data class Listed(val models: List<ChatGptModel>) : ModelsResult

    data class Failed(val problem: ChatGptProblem) : ModelsResult
}

internal sealed interface WritingResult {
    /** All of it, after OpenAI said it was complete. */
    class Written(val text: String) : WritingResult {
        override fun toString(): String = "Written(${text.length} characters)"
    }

    /** ChatGPT wouldn't write this. */
    data object Declined : WritingResult

    /** OpenAI didn't take the token: renew it and try once more. */
    data object TokenRefused : WritingResult

    /** The chosen model is gone from his plan. */
    data object ModelGone : WritingResult

    /** Something in the request isn't supported, which may be the answer's fixed shape. */
    data object NotSupported : WritingResult

    data class Failed(val problem: ChatGptProblem) : WritingResult
}

/** One thing to write. [toString] shows none of it. */
internal class WritingRequest(val model: String, val rules: String, val input: String, val schema: JsonObject?, val effort: String) {
    override fun toString(): String = "WritingRequest(shaped=${schema != null})"
}

/** The two calls Parlance makes with his plan: which models it has, and writing (POST /v1/responses). */
internal class ChatGptApi(private val config: ChatGptConfig, private val http: ChatGptHttp) {

    suspend fun models(token: String): ModelsResult = try {
        http.ask(request("models", token).get().build(), MODELS_TIMEOUT_SECONDS) { response ->
            val body = response.json()
            val listed = body?.list("models")
            when {
                !response.isSuccessful -> ModelsResult.Failed(problemFor(response.code, body?.errorCode()))
                listed == null -> ModelsResult.Failed(ChatGptProblem.UNAVAILABLE)
                else -> ModelsResult.Listed(
                    listed.mapNotNull { it as? JsonObject }.filter { it.text("visibility") == "list" }.mapNotNull { model ->
                        model.text("slug")?.let { ChatGptModel(it.take(MAX_NAME), (model.text("display_name") ?: it).take(MAX_NAME)) }
                    }.distinctBy { it.slug },
                )
            }
        }
    } catch (_: IOException) {
        ModelsResult.Failed(ChatGptProblem.NO_CONNECTION)
    }

    /** Nothing is stored at OpenAI, and the answer comes as a stream, as this way in requires. */
    suspend fun write(token: String, what: WritingRequest): WritingResult {
        val body = buildJsonObject {
            put("model", what.model)
            put("instructions", what.rules)
            putJsonArray("input") {
                addJsonObject {
                    put("role", "user")
                    put("content", what.input)
                }
            }
            put("store", false)
            put("stream", true)
            // Plain writing when the shape isn't supported: the effort may be what it doesn't know either.
            if (what.schema != null) {
                putJsonObject("reasoning") { put("effort", what.effort) }
                putJsonObject("text") {
                    putJsonObject("format") {
                        put("type", "json_schema")
                        put("name", "suggestions")
                        put("strict", true)
                        put("schema", what.schema)
                    }
                }
            }
        }
        val request = request("responses", token).header("Accept", "text/event-stream").post(body.toString().toRequestBody(JSON)).build()
        return try {
            http.ask(request, WRITING_TIMEOUT_SECONDS) { if (it.isSuccessful) readStream(it) else refusal(it) }
        } catch (_: IOException) {
            WritingResult.Failed(ChatGptProblem.NO_CONNECTION)
        }
    }

    private fun request(path: String, token: String): Request.Builder =
        Request.Builder().url("${config.api}/$path").header("Authorization", "Bearer $token")

    private fun refusal(response: Response): WritingResult = resultFor(response.code, response.json()?.errorCode())

    /** Server-sent events: only the text and how it ended count. Without "completed" it isn't an answer. */
    private fun readStream(response: Response): WritingResult {
        val source = response.body.source()
        val text = StringBuilder()
        while (true) {
            val line = source.readUtf8Line() ?: return WritingResult.Failed(ChatGptProblem.UNAVAILABLE)
            if (!line.startsWith("data:")) continue
            val event = line.removePrefix("data:").trim().toJsonObject() ?: continue
            when (event.text("type")) {
                "response.output_text.delta" -> {
                    event.text("delta")?.let(text::append)
                    if (text.length > MAX_TEXT) return WritingResult.Failed(ChatGptProblem.UNAVAILABLE)
                }
                "response.refusal.delta", "response.refusal.done" -> return WritingResult.Declined
                "response.completed" -> return WritingResult.Written(text.toString())
                "response.incomplete" -> {
                    val filtered = event.child("response")?.child("incomplete_details")?.text("reason") == "content_filter"
                    return if (filtered) WritingResult.Declined else WritingResult.Failed(ChatGptProblem.UNAVAILABLE)
                }
                "response.failed", "error" -> return resultFor(status = null, event.errorCode())
            }
        }
    }

    private fun resultFor(status: Int?, code: String?): WritingResult = when {
        code in DECLINED -> WritingResult.Declined
        code == "model_not_found" -> WritingResult.ModelGone
        code == "subscription_sharing_unsupported_capability" || status == 400 || status == 422 -> WritingResult.NotSupported
        // His account couldn't be told from this token, or OpenAI no longer takes it.
        status == 401 -> WritingResult.TokenRefused
        else -> WritingResult.Failed(problemFor(status, code))
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val DECLINED = setOf("invalid_prompt", "content_policy_violation", "content_filter")
        const val MODELS_TIMEOUT_SECONDS = 30L
        const val WRITING_TIMEOUT_SECONDS = 150L
        const val MAX_TEXT = 64 * 1024
        const val MAX_NAME = 100
    }
}

/** What an error means, by OpenAI's documented codes and otherwise by status. */
internal fun problemFor(status: Int?, code: String?): ChatGptProblem = when (code?.replace("subscription_sharing_v2_", "subscription_sharing_")) {
    "subscription_sharing_usage_limit_exceeded" -> ChatGptProblem.LIMIT_REACHED
    "subscription_sharing_user_not_eligible", "chatpass_v2_scope_not_authorized", "chatpass_v2_invalid_authorization_context" ->
        ChatGptProblem.NO_PLAN_USE
    "subscription_sharing_invalid_user" -> ChatGptProblem.SIGN_IN_AGAIN
    "subscription_sharing_usage_unavailable", "subscription_sharing_user_unavailable" -> ChatGptProblem.UNAVAILABLE
    "subscription_sharing_route_not_supported", "subscription_sharing_client_not_enabled" -> ChatGptProblem.NEEDS_UPDATE
    else -> when (status) {
        400, 404, 422 -> ChatGptProblem.NEEDS_UPDATE
        401 -> ChatGptProblem.SIGN_IN_AGAIN
        403 -> ChatGptProblem.NO_PLAN_USE
        429 -> ChatGptProblem.LIMIT_REACHED
        else -> ChatGptProblem.UNAVAILABLE
    }
}
