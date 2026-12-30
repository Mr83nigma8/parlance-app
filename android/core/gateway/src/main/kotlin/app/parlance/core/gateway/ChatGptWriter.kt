package app.parlance.core.gateway

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.JsonObject

/** Who writes reply ideas and rewrites. Gemini reads screenshots, recordings and profiles either way. */
enum class Writer { GEMINI, CHATGPT }

/** His choice of writer, kept on the phone. */
interface WriterChoice {
    val writer: Writer

    fun choose(writer: Writer)
}

/** Who can write, for the switch on the reply screen. */
interface Writers {
    /** Who writes now. */
    val chosen: Writer

    /** There's someone to choose from: he connected his ChatGPT. */
    suspend fun hasChoice(): Boolean

    fun choose(writer: Writer)
}

/** Only Gemini, until he connects ChatGPT. */
object GeminiOnly : Writers {
    override val chosen = Writer.GEMINI

    override suspend fun hasChoice(): Boolean = false

    override fun choose(writer: Writer) = Unit
}

/** Gemini and his own ChatGPT, for as long as it's connected. */
class ConnectedWriters(private val chatGpt: ChatGptConnect, private val choice: WriterChoice) : Writers {
    override val chosen: Writer get() = choice.writer

    override suspend fun hasChoice(): Boolean {
        if (chatGpt.state.value == ChatGptState.Loading) chatGpt.refresh()
        return chatGpt.state.value.let { it != ChatGptState.SignedOut && it != ChatGptState.Loading }
    }

    override fun choose(writer: Writer) = choice.choose(writer)
}

/** What came of asking ChatGPT. */
internal sealed interface ChatGptAnswer {
    data class Answered(val outcome: ReplyOutcome) : ChatGptAnswer

    data class Failed(val problem: ChatGptProblem) : ChatGptAnswer
}

/**
 * Writes replies with his ChatGPT plan: the same rules, the same hidden names and the same checks on the
 * answer as with Gemini. Nothing is stored at OpenAI, logged or kept.
 */
class ChatGptWriter internal constructor(
    private val account: ChatGptAccount,
    private val api: ChatGptApi,
    private val nonce: () -> String = ReplyPrompt::newNonce,
) {
    internal suspend fun write(request: PreparedReplyRequest): ChatGptAnswer = try {
        val masker = Masker(request.names)
        val prompt = request.toPrompt(masker, nonce())
        when (val result = ask(prompt)) {
            is WritingResult.Written -> {
                val outcome = suggestionsFrom(result.text.withoutFence(), safetyStop = false, masker, request)
                // Gemini can still try when the answer made no sense.
                if (outcome == ReplyOutcome.Unavailable) {
                    ChatGptAnswer.Failed(ChatGptProblem.UNAVAILABLE)
                } else {
                    ChatGptAnswer.Answered(if (outcome is ReplyOutcome.Suggestions) outcome.copy(writer = Writer.CHATGPT) else outcome)
                }
            }
            WritingResult.Declined -> ChatGptAnswer.Answered(ReplyOutcome.Blocked)
            WritingResult.TokenRefused -> ChatGptAnswer.Failed(ChatGptProblem.SIGN_IN_AGAIN)
            WritingResult.ModelGone, WritingResult.NotSupported -> ChatGptAnswer.Failed(ChatGptProblem.NEEDS_UPDATE)
            is WritingResult.Failed -> ChatGptAnswer.Failed(result.problem)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (unexpected: Exception) {
        // Deliberately not logged: messages from lower layers could quote the request.
        ChatGptAnswer.Failed(ChatGptProblem.UNAVAILABLE)
    }

    /** Asks, and puts right once each what can be: an ended token, a model that's gone, a shape it doesn't take. */
    private suspend fun ask(prompt: ModelPrompt): WritingResult {
        var schema: JsonObject? = ReplyPrompt.suggestionsSchema(prompt.count, prompt.includeLearnedFacts, prompt.isRewrite)
        var refused: String? = null
        var relisted = false
        while (true) {
            val access = when (val given = account.access(refused)) {
                is ChatGptAccess.Granted -> given
                is ChatGptAccess.Refused -> return WritingResult.Failed(given.problem)
            }
            val rules = if (schema != null) prompt.systemInstruction else "${prompt.systemInstruction}\n${shapeInWords(prompt)}"
            val result = api.write(access.token, WritingRequest(access.model, rules, prompt.conversation, schema, if (prompt.isRewrite) "medium" else "low"))
            when {
                result == WritingResult.TokenRefused && refused == null -> refused = access.token
                result == WritingResult.ModelGone && !relisted -> {
                    relisted = true
                    if (!account.listModelsAgain(access.token)) return result
                }
                result == WritingResult.NotSupported && schema != null -> schema = null
                else -> return result
            }
        }
    }

    /** The answer's shape for a model that can't be held to a schema. */
    private fun shapeInWords(prompt: ModelPrompt): String {
        val one = if (prompt.isRewrite) """{"kind":"yours, them or fresh","text":"the message","why":"the reason"}""" else """{"text":"the message","why":"the reason"}"""
        val learned = if (prompt.includeLearnedFacts) ""","learnedFacts":[{"category":"one of the keys above","text":"the detail"}]""" else ""
        return "The response schema: {\"suggestions\":[$one]$learned}, with ${prompt.count} suggestions, and nothing around it."
    }

    /** Some models wrap JSON in a code block when nothing holds them to a shape. */
    private fun String.withoutFence(): String = trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()

    override fun toString(): String = "ChatGptWriter"

    companion object {
        fun create(account: ChatGptAccount, config: ChatGptConfig = ChatGptConfig.DEFAULT): ChatGptWriter =
            ChatGptWriter(account, ChatGptApi(config, ChatGptHttp(::defaultChatGptClient)))
    }
}

/**
 * Asks whoever he chose. When it's ChatGPT and it can't write, for example because the plan's allowance is used
 * up, Gemini writes instead and the ideas say so: late ideas from the other one beat none. What ChatGPT won't
 * write isn't passed on: the reply screen asks for something cooler first, as it does with Gemini.
 */
class ChosenWriter(
    private val gemini: ReplyRepository,
    private val chatGpt: ChatGptWriter,
    private val choice: WriterChoice,
) : ReplyRepository {
    override suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome {
        if (choice.writer == Writer.GEMINI) return gemini.suggestReplies(request)
        if (request.goal != ReplyGoal.END_KINDLY && request.showsUnder18) return ReplyOutcome.Under18
        val problem = when (val answer = chatGpt.write(request)) {
            is ChatGptAnswer.Answered -> return answer.outcome
            is ChatGptAnswer.Failed -> answer.problem
        }
        if (problem == ChatGptProblem.NO_CONNECTION) return ReplyOutcome.NoConnection
        return when (val instead = gemini.suggestReplies(request)) {
            is ReplyOutcome.Suggestions -> instead.copy(insteadOf = problem)
            ReplyOutcome.Under18, ReplyOutcome.NoConnection -> instead
            else -> ReplyOutcome.BothFailed(problem, instead)
        }
    }
}
