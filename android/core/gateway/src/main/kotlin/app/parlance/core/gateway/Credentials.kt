package app.parlance.core.gateway

/** A token the AI gateway needs, or the reason there isn't one. */
sealed interface TokenResult {
    /** A current token. Its value never appears in [toString], so it can't leak into logs. */
    class Token(val value: String) : TokenResult {
        override fun toString(): String = "Token(redacted)"
    }

    /** Firebase isn't set up in this build yet, so there's no way to get a token. */
    data object NotConfigured : TokenResult

    /** Firebase is set up, but nobody is signed in. Only sign-in tokens use this. */
    data object SignedOut : TokenResult
}

/** The signed-in person's Firebase ID token, sent as `Authorization: Bearer …`. */
interface IdTokenProvider {
    /** May throw an IOException when a token can't be refreshed because the phone is offline. */
    suspend fun idToken(): TokenResult
}

/** A Firebase App Check token showing the request comes from this app, sent as `X-Firebase-AppCheck`. */
interface AppCheckTokenProvider {
    /** May throw an IOException when a token can't be fetched because the phone is offline. */
    suspend fun appCheckToken(): TokenResult
}

/**
 * PLACEHOLDER until Firebase is set up in the app (its google-services.json, sign-in and App Check
 * arrive in a later change). It reports that neither token exists, so no request ever leaves the
 * phone and the app says AI isn't connected yet.
 */
object FirebaseNotConfigured : IdTokenProvider, AppCheckTokenProvider {
    override suspend fun idToken(): TokenResult = TokenResult.NotConfigured

    override suspend fun appCheckToken(): TokenResult = TokenResult.NotConfigured
}
