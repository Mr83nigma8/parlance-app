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
 */
enum class ReplyGoal(internal val promptText: String) {
    KEEP_IT_GOING("keep the conversation going naturally"),
    ASK_THEM_OUT("ask them out on a date, clearly and without pressure"),
    MAKE_PLANS("settle the details of plans they have already agreed to"),
    FLIRT("add some light, respectful flirting"),
    CLARIFY("clear up a possible misunderstanding"),
    SMOOTH_THINGS_OVER("calm tension and repair the mood"),
    END_KINDLY("end the conversation kindly and honestly"),
}

/** How the reply should sound. [CUSTOM] is in the owner's own words. */
enum class ReplyTone(internal val promptText: String) {
    PLAYFUL("playful"),
    WARM("warm"),
    CONFIDENT("confident"),
    DIRECT("direct"),
    CALM("calm"),
    CASUAL("casual and relaxed"),
    FUNNY("funny, with light humor and never at the other person's expense"),
    ROMANTIC("romantic and sincere, without being over the top"),
    THOUGHTFUL("thoughtful and attentive"),
    CUSTOM("natural"),
}

/**
 * How much heat a reply carries, on top of its goal and tone (owner request, 2026-12-27). It stays
 * suggestive at every level: Google doesn't allow Gemini to write sexually explicit messages.
 */
enum class ReplySpice {
    OFF,

    /** He'd like the chat to go that way: one step further than it has, easy to pick up or let pass. */
    WARM_UP,

    /** The chat is already there: bold and steamy. Needs something from the other person to answer. */
    HOT,
}

/** Heat fits these goals. Clearing something up, calming things down and ending it kindly never get any. */
val ReplyGoal.takesSpice: Boolean
    get() = when (this) {
        ReplyGoal.KEEP_IT_GOING, ReplyGoal.ASK_THEM_OUT, ReplyGoal.MAKE_PLANS, ReplyGoal.FLIRT -> true
        ReplyGoal.CLARIFY, ReplyGoal.SMOOTH_THINGS_OVER, ReplyGoal.END_KINDLY -> false
    }

/** One message of the conversation. [toString] leaves the text out, so a conversation can't reach logs. */
data class ConversationMessage(val speaker: Speaker, val text: String) {
    override fun toString(): String = "ConversationMessage(speaker=$speaker, ${text.length} characters)"
}

/**
 * What a rewrite of the owner's own message does with it. Each has its own job, so three rewrites
 * really differ instead of being his sentence three times over (owner request, 2026-12-30).
 */
enum class RewriteKind(internal val wireName: String) {
    /** Everything he said, in his voice, said better. */
    YOURS("yours"),

    /** Tied to the other person's profile or chat, or turned toward them when nothing is known. */
    THEM("them"),

    /** The same idea from another angle. */
    FRESH("fresh"),
}

/** Which way the next rewrites should go, when he taps one of these instead of Rewrite. */
enum class RewriteTurn(internal val promptText: String) {
    SHORTER("much shorter: one or two quick lines with only the best part left"),
    FUNNIER("funnier, with a joke that fits this person and is never at their expense"),
    FLIRTIER("flirtier: more confident, with a spark that's easy to play along with"),
    DEEPER("more heartfelt: what they really mean, said plainly and without getting heavy"),
}

/**
 * Something the owner has told Parlance about himself (About you). [toString] leaves it out.
 *
 * @property topic the heading it stands under, such as "What I'm looking for", or null.
 */
data class AboutNote(val text: String, val topic: String? = null) {
    override fun toString(): String = "AboutNote(${text.length} characters)"
}

/** A reply idea, with an optional short explanation of why it works. [toString] leaves the text out. */
data class ReplySuggestion(val text: String, val why: String?, val kind: RewriteKind? = null) {
    override fun toString(): String = "ReplySuggestion(${text.length} characters, explained=${why != null})"
}

/** One confirmed detail from a person's X Vault profile (issue #62). [toString] leaves the text out. */
data class ProfileFact(val category: String, val text: String) {
    override fun toString(): String = "ProfileFact(category=$category, ${text.length} characters)"
}

/** A detail Gemini noticed in the chat that may be saved as an unconfirmed suggestion (issue #62). [toString] leaves the text out. */
data class SuggestedFact(val category: String, val text: String) {
    override fun toString(): String = "SuggestedFact(category=$category, ${text.length} characters)"
}

/** What came back from asking for reply suggestions. */
sealed interface ReplyOutcome {
    /**
     * Between one and [ReplyLimits.MAX_SUGGESTIONS] usable suggestions, plus optional unconfirmed profile suggestions.
     *
     * @property writer who wrote them.
     * @property insteadOf why ChatGPT couldn't, when he chose it and Gemini wrote these in its place.
     */
    data class Suggestions(
        val suggestions: List<ReplySuggestion>,
        val learnedFacts: List<SuggestedFact> = emptyList(),
        val writer: Writer = Writer.GEMINI,
        val insteadOf: ChatGptProblem? = null,
    ) : ReplyOutcome {
        override fun toString(): String = "Suggestions(${suggestions.size} suggestions, ${learnedFacts.size} learned, $writer)"
    }

    /** No Gemini API key is saved in Settings yet. Nothing was sent. */
    data object NoKey : ReplyOutcome

    /** A key is saved but can't be read, for example after the phone's secure storage was reset. Nothing was sent. */
    data object KeyUnreadable : ReplyOutcome

    /** Gemini refused the key: it's mistyped, deleted, restricted, or Google blocked it. */
    data object KeyRejected : ReplyOutcome

    /** The phone's own daily limit of [limit] requests is used up. Nothing was sent. */
    data class DailyLimitReached(val limit: Int) : ReplyOutcome

    /** Gemini says the key is out of quota or credit, or billing isn't set up, even after retrying. */
    data object QuotaExhausted : ReplyOutcome

    /** The phone couldn't reach Gemini. */
    data object NoConnection : ReplyOutcome

    /** Gemini refused Parlance's request itself, or the model is gone: Parlance needs an update. */
    data object NeedsUpdate : ReplyOutcome

    /** Gemini's safety filters declined this conversation, or Gemini wrote nothing for it. */
    data object Blocked : ReplyOutcome

    /** The other person seems to be under 18, so only ending it kindly gets any ideas. Nothing was sent. */
    data object Under18 : ReplyOutcome

    /** Gemini failed, or its answer couldn't be read or held no usable suggestion. */
    data object Unavailable : ReplyOutcome

    /** ChatGPT couldn't write these, and neither could [gemini] in its place. */
    data class BothFailed(val chatGpt: ChatGptProblem, val gemini: ReplyOutcome) : ReplyOutcome

    /** Whoever was asked won't write this, so something cooler may still work. */
    val isBlocked: Boolean get() = this == Blocked || (this as? BothFailed)?.gemini == Blocked
}

/** What came back from testing the saved key with one tiny request. */
sealed interface KeyTestResult {
    /** Gemini answered: the key works. */
    data object Works : KeyTestResult

    data object NoKey : KeyTestResult

    data object KeyUnreadable : KeyTestResult

    data object KeyRejected : KeyTestResult

    data class DailyLimitReached(val limit: Int) : KeyTestResult

    data object QuotaExhausted : KeyTestResult

    data object NoConnection : KeyTestResult

    data object NeedsUpdate : KeyTestResult

    data object Unavailable : KeyTestResult
}

/** Checks the saved key with one tiny request to Gemini. */
interface GeminiKeyTester {
    /** Problems come back as [KeyTestResult] values rather than exceptions (cancellation aside). */
    suspend fun testKey(): KeyTestResult
}
