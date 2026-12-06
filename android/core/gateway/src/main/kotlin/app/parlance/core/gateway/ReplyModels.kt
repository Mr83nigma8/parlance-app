package app.parlance.core.gateway

/** Who sent a message in the conversation. */
enum class Speaker(internal val wireName: String) {
    ME("me"),
    THEM("them"),
    ;

    /** The other person in the conversation. */
    val other: Speaker
        get() = if (this == ME) THEM else ME
}

/**
 * What the person wants their reply to do.
 *
 * PLACEHOLDER list: it mirrors the AI gateway's provisional goals in backend/src/routes/schemas.ts
 * (GatewayContractTest checks that they match). The final goals and their names are the owner's call.
 */
enum class ReplyGoal(internal val wireName: String) {
    KEEP_IT_GOING("keep_it_going"),
    ASK_THEM_OUT("ask_them_out"),
    MAKE_PLANS("make_plans"),
    FLIRT("flirt"),
    CLARIFY("clarify"),
    SMOOTH_THINGS_OVER("smooth_things_over"),
    END_KINDLY("end_kindly"),
}

/** How the reply should sound. PLACEHOLDER list, mirroring the gateway's provisional tones (see [ReplyGoal]). */
enum class ReplyTone(internal val wireName: String) {
    PLAYFUL("playful"),
    WARM("warm"),
    CONFIDENT("confident"),
    DIRECT("direct"),
    CALM("calm"),
}

/** One message of the conversation. [toString] leaves the text out, so a conversation can't reach logs. */
data class ConversationMessage(val speaker: Speaker, val text: String) {
    override fun toString(): String = "ConversationMessage(speaker=$speaker, ${text.length} characters)"
}

/** A reply idea, with an optional short explanation of why it works. [toString] leaves the text out. */
data class ReplySuggestion(val text: String, val why: String?) {
    override fun toString(): String = "ReplySuggestion(${text.length} characters, explained=${why != null})"
}

/** What came back from asking for reply suggestions. */
sealed interface ReplyOutcome {
    /** Between one and [GatewayLimits.MAX_SUGGESTIONS] suggestions from the gateway. */
    data class Suggestions(val suggestions: List<ReplySuggestion>) : ReplyOutcome

    /** This build has no gateway address, or Firebase sign-in and App Check aren't set up yet. */
    data object NotConnected : ReplyOutcome

    /** Nobody is signed in, or the gateway didn't accept the sign-in. */
    data object SignedOut : ReplyOutcome

    /** The phone couldn't reach the gateway. */
    data object NoConnection : ReplyOutcome

    /** Today's limit is used up. [retryAfterSeconds] says when it resets, if the gateway said. */
    data class LimitReached(val retryAfterSeconds: Long?) : ReplyOutcome

    /** The gateway refused the request as malformed or too large. */
    data object Rejected : ReplyOutcome

    /** The gateway or its model failed, or its answer couldn't be read. */
    data object Unavailable : ReplyOutcome
}
