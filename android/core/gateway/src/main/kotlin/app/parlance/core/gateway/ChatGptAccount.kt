package app.parlance.core.gateway

import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient

/** One of the models his ChatGPT plan offers. */
@Serializable
data class ChatGptModel(val slug: String, val name: String)

/**
 * What's kept of his ChatGPT connection, encrypted on the phone and never in a backup. It isn't a data class
 * on purpose: nothing generated may print a token, and [toString] shows none.
 *
 * @property clientId the registration OpenAI made for Parlance on his account. It's used again when he has to
 *   sign in anew, so his list of apps doesn't fill up with Parlances.
 * @property subject his account, as OpenAI numbers it: a new sign-in has to be for the same one.
 * @property mayWrite he let Parlance use his plan. Signing in alone doesn't.
 */
@Serializable
class ChatGptConnection(
    val hostId: String,
    val clientId: String? = null,
    val subject: String? = null,
    val email: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val expiresAtMillis: Long = 0,
    val mayWrite: Boolean = false,
    val models: List<ChatGptModel> = emptyList(),
    val model: String? = null,
) {
    internal fun with(
        clientId: String? = this.clientId,
        subject: String? = this.subject,
        email: String? = this.email,
        accessToken: String? = this.accessToken,
        refreshToken: String? = this.refreshToken,
        expiresAtMillis: Long = this.expiresAtMillis,
        mayWrite: Boolean = this.mayWrite,
        models: List<ChatGptModel> = this.models,
        model: String? = this.model,
    ) = ChatGptConnection(hostId, clientId, subject, email, accessToken, refreshToken, expiresAtMillis, mayWrite, models, model)

    override fun toString(): String = "ChatGptConnection(signedIn=${refreshToken != null}, mayWrite=$mayWrite)"
}

/** Where the connection is kept: encrypted on the phone. */
interface ChatGptStore {
    /** The saved connection, or null when there's none. Throws when it can't be read. */
    suspend fun load(): ChatGptConnection?

    suspend fun save(connection: ChatGptConnection)

    /** Deletes it and the key it was encrypted with. */
    suspend fun delete()
}

/** What Settings shows of the connection. */
sealed interface ChatGptState {
    /** Not looked up yet. */
    data object Loading : ChatGptState

    data object SignedOut : ChatGptState

    /** Waiting for him in the browser. */
    data object SigningIn : ChatGptState

    /** Ready to write. [toString] leaves his address out. */
    data class Ready(val email: String?, val models: List<ChatGptModel>, val model: String?) : ChatGptState {
        override fun toString(): String = "Ready(${models.size} models)"
    }

    /** OpenAI no longer accepts the saved sign-in, for example after 30 days without use. */
    data class SignInAgain(val email: String?) : ChatGptState {
        override fun toString(): String = "SignInAgain"
    }

    /** Signed in, but he didn't let Parlance use his plan. */
    data class NoPlanUse(val email: String?) : ChatGptState {
        override fun toString(): String = "NoPlanUse"
    }
}

/** His ChatGPT connection, as Settings uses it. */
interface ChatGptConnect {
    val state: StateFlow<ChatGptState>

    /** Looks up what's saved. */
    suspend fun refresh()

    /**
     * Signs him in through the browser. He may come back without finishing: [cancel] then stops waiting.
     *
     * @param open shows OpenAI's page, false when there's no browser.
     * @param answered the browser is done, so Parlance can come to the front again.
     * @param done gets null when it worked.
     */
    fun signIn(open: suspend (URI) -> Boolean, answered: suspend () -> Unit, done: (ChatGptProblem?) -> Unit)

    fun cancel()

    /** Another of his plan's models writes from now on. */
    suspend fun choose(model: ChatGptModel)

    /** Ends Parlance's access at OpenAI, as far as it can be reached, and forgets everything here. */
    suspend fun disconnect()
}

/** Why something with ChatGPT didn't work. */
enum class ChatGptProblem {
    /** He closed the page or said no. */
    NOT_SIGNED_IN,

    /** The saved sign-in has ended. */
    SIGN_IN_AGAIN,

    /** His plan or region doesn't include using it in other apps, or he didn't allow it. */
    NO_PLAN_USE,

    /** The plan's allowance, or the limit he set for Parlance, is used up for now. */
    LIMIT_REACHED,

    NO_CONNECTION,

    /** OpenAI refused the request itself. */
    NEEDS_UPDATE,

    /** It failed, or its answer couldn't be read. */
    UNAVAILABLE,
}

/** An access token, or why there's none. */
internal sealed interface ChatGptAccess {
    class Granted(val token: String, val model: String) : ChatGptAccess {
        override fun toString(): String = "Granted(redacted)"
    }

    data class Refused(val problem: ChatGptProblem) : ChatGptAccess
}

/**
 * Addresses of OpenAI. [DEFAULT] is what the app uses; tests point both at a local server.
 *
 * @property issuer who signs people in. Its own discovery document names every other address, and each has to
 *   be on the same host.
 */
data class ChatGptConfig(val issuer: String = "https://auth.openai.com", val api: String = "https://api.openai.com/v1") {
    companion object {
        val DEFAULT = ChatGptConfig()
    }
}

/**
 * His ChatGPT account in Parlance: Sign in with ChatGPT for apps that run on one's own device
 * (https://developers.openai.com/siwc/token-sharing-open-source), so replies can be written with the plan he
 * already pays for. OpenAI shares neither his chats nor his memories this way. Make one per app: tokens are
 * renewed one at a time, because each renewal ends the one before.
 *
 * @param scope outlives the screens, because he signs in while Parlance is behind the browser.
 */
class ChatGptAccount internal constructor(
    private val store: ChatGptStore,
    private val scope: CoroutineScope,
    private val api: ChatGptApi,
    private val signIn: ChatGptSignIn,
    private val now: () -> Long = System::currentTimeMillis,
) : ChatGptConnect {
    private val current = MutableStateFlow<ChatGptState>(ChatGptState.Loading)
    override val state: StateFlow<ChatGptState> = current.asStateFlow()

    private val renewing = Mutex()
    private var job: Job? = null

    override suspend fun refresh() {
        if (current.value == ChatGptState.SigningIn) return
        current.value = stateOf(readOrNull())
    }

    private fun stateOf(saved: ChatGptConnection?): ChatGptState = when {
        saved?.clientId == null -> ChatGptState.SignedOut
        !saved.mayWrite -> ChatGptState.NoPlanUse(saved.email)
        saved.refreshToken == null -> ChatGptState.SignInAgain(saved.email)
        else -> ChatGptState.Ready(saved.email, saved.models, saved.model)
    }

    private suspend fun readOrNull(): ChatGptConnection? = try {
        store.load()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    override fun signIn(open: suspend (URI) -> Boolean, answered: suspend () -> Unit, done: (ChatGptProblem?) -> Unit) {
        val before = job
        job = scope.launch {
            // The last attempt lets go of its address and its state first.
            before?.cancelAndJoin()
            current.value = ChatGptState.SigningIn
            val problem = try {
                signInNow(open, answered)
            } finally {
                current.value = stateOf(withContext(NonCancellable) { readOrNull() })
            }
            done(problem)
        }
    }

    private suspend fun signInNow(open: suspend (URI) -> Boolean, answered: suspend () -> Unit): ChatGptProblem? {
        val before = readOrNull()?.takeIf { it.clientId != null }
        val result = signIn.run(before, open, answered)
        val signedIn = when (result) {
            is SignInResult.Failed -> return result.problem
            is SignInResult.SignedIn -> result.connection
        }
        renewing.withLock { store.save(signedIn) }
        if (!signedIn.mayWrite) return ChatGptProblem.NO_PLAN_USE
        // The models are part of being ready: without one there's nothing to write with.
        return when (val listed = api.models(checkNotNull(signedIn.accessToken))) {
            is ModelsResult.Listed -> {
                val kept = signedIn.model?.takeIf { slug -> listed.models.any { it.slug == slug } }
                renewing.withLock { store.save(signedIn.with(models = listed.models, model = kept ?: defaultModel(listed.models))) }
                if (listed.models.isEmpty()) ChatGptProblem.UNAVAILABLE else null
            }
            is ModelsResult.Failed -> listed.problem
        }
    }

    override fun cancel() {
        job?.cancel()
        job = null
    }

    /** The chosen model is gone from his plan: takes the best of what it has now. False when that can't be found out. */
    internal suspend fun listModelsAgain(token: String): Boolean {
        val models = (api.models(token) as? ModelsResult.Listed)?.models?.takeIf { it.isNotEmpty() } ?: return false
        renewing.withLock { readOrNull()?.let { store.save(it.with(models = models, model = defaultModel(models))) } }
        refresh()
        return true
    }

    override suspend fun choose(model: ChatGptModel) {
        renewing.withLock { readOrNull()?.let { store.save(it.with(model = model.slug)) } }
        refresh()
    }

    override suspend fun disconnect() {
        cancel()
        renewing.withLock {
            val saved = readOrNull()
            val token = saved?.refreshToken
            if (token != null && saved.clientId != null) signIn.revoke(saved.clientId, token)
            store.delete()
        }
        current.value = ChatGptState.SignedOut
    }

    /**
     * A token that works for at least another minute, renewed when it doesn't. The new one is saved before it's
     * used, because OpenAI takes each renewal only once.
     *
     * @param refused the token OpenAI just turned down, so it isn't handed out again.
     */
    internal suspend fun access(refused: String? = null): ChatGptAccess = renewing.withLock {
        val saved = readOrNull()
        val clientId = saved?.clientId ?: return@withLock ChatGptAccess.Refused(ChatGptProblem.SIGN_IN_AGAIN)
        if (!saved.mayWrite) return@withLock ChatGptAccess.Refused(ChatGptProblem.NO_PLAN_USE)
        val renewal = saved.refreshToken ?: return@withLock ChatGptAccess.Refused(ChatGptProblem.SIGN_IN_AGAIN)
        val token = saved.accessToken
        if (token != null && token != refused && saved.expiresAtMillis - now() > SOON_MILLIS) return@withLock granted(saved, token)
        when (val renewed = signIn.renew(saved, clientId, renewal)) {
            is SignInResult.SignedIn -> {
                store.save(renewed.connection)
                granted(renewed.connection, checkNotNull(renewed.connection.accessToken))
            }
            is SignInResult.Failed -> {
                if (renewed.problem == ChatGptProblem.SIGN_IN_AGAIN) {
                    store.save(saved.with(accessToken = null, refreshToken = null, expiresAtMillis = 0))
                    current.value = ChatGptState.SignInAgain(saved.email)
                }
                ChatGptAccess.Refused(renewed.problem)
            }
        }
    }

    private fun granted(saved: ChatGptConnection, token: String): ChatGptAccess =
        saved.model?.let { ChatGptAccess.Granted(token, it) } ?: ChatGptAccess.Refused(ChatGptProblem.UNAVAILABLE)

    override fun toString(): String = "ChatGptAccount(${current.value})"

    companion object {
        private const val SOON_MILLIS = 60_000L

        fun create(store: ChatGptStore, scope: CoroutineScope, config: ChatGptConfig = ChatGptConfig.DEFAULT): ChatGptAccount =
            create(store, scope, config, ::defaultChatGptClient)

        internal fun create(store: ChatGptStore, scope: CoroutineScope, config: ChatGptConfig, client: () -> OkHttpClient): ChatGptAccount {
            val http = ChatGptHttp(client)
            return ChatGptAccount(store, scope, ChatGptApi(config, http), ChatGptSignIn(config, http))
        }
    }
}

private val SOL = Regex("""gpt-(\d+)(?:\.(\d+))?-sol""")

/**
 * The newest "Sol", OpenAI's everyday size: good at writing, and easy on the allowance he shares with Codex.
 * Otherwise whatever his plan lists first. He can choose another in Settings.
 */
internal fun defaultModel(models: List<ChatGptModel>): String? =
    models.mapNotNull { model ->
        SOL.matchEntire(model.slug)?.destructured?.let { (major, minor) -> model.slug to (major.toInt() * 1_000 + (minor.toIntOrNull() ?: 0)) }
    }.maxByOrNull { it.second }?.first ?: models.firstOrNull()?.slug
