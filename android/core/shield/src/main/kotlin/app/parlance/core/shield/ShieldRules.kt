package app.parlance.core.shield

/** The vocabulary, thresholds and patterns live here so changes can be tried against the same tests. */
internal object ShieldRules {
    const val CONTEXT_TURNS = 8
    private const val EARLY_TURNS = 4
    private val spaces = Regex("""[\s\p{Z}]+""")

    fun normalize(text: String): String =
        text.lowercase().replace('’', '\'').replace(spaces, " ").trim()

    private const val AMOUNT = """(?:[$£€]\s?\d+|\d+(?:[.,]\d+)? (?:dollars?|bucks?|usd|euros?|pounds?))"""
    private const val FUNDS = """(?:$AMOUNT|(?:some |any |a little |a bit of |the )?(?:money|cash|funds))"""
    private val money = Regex(
        """\b(?:send|lend|loan|wire|transfer|give|spot|advance) (?:me )?(?:just )?$FUNDS\b""" +
            """|\b(?:i (?:really )?need|(?:can|could) i borrow|help me (?:out )?with) $FUNDS\b""" +
            """|\b(?:can|could|would|will) you (?:please )?(?:lend me (?:some|a few) bucks|""" +
            """help (?:me )?(?:pay|with (?:my |the )?(?:rent|bills?|money))|cover my (?:rent|bills?))\b""" +
            """|\b(?:venmo|cash ?app|paypal|zelle|pay) me (?:back |for )?$AMOUNT\b""" +
            """|\b(?:send|transfer|wire) it (?:to my account|via (?:paypal|venmo|zelle))\b""",
    )
    private val sharedExpense = Regex(
        """\b(?:split(?:ting)? (?:the |our )?(?:bill|check|tab|cost|fare)|go dutch|your (?:share|half|part)|""" +
            """(?:pay|venmo|zelle|paypal) me back|(?:for|toward) (?:the |our |your )?(?:tickets?|dinner|lunch|drinks|uber))\b""",
    )
    private const val METHOD = """(?:gift ?cards?|(?:itunes|steam|apple|amazon) cards?|""" +
        """crypto(?:currency)?|bitcoin|btc|usdt|ethereum|wire transfers?)"""
    private val payment = Regex(
        """\b(?:send|buy|get|pay|transfer|purchase|load|use|accept|need|want|make|asking for)\b[^.!?;,]{0,48}\b$METHOD\b""" +
            """|\b(?:do a wire transfer|wire (?:it|the payment) to|send (?:it|money) to my (?:crypto )?wallet)\b""" +
            """|\b(?:$METHOD (?:only|please|payment|address|wallet|codes?|numbers?)|wire (?:me |the )?(?:money|funds|cash|$AMOUNT))\b""",
    )
    val investment = Regex(
        """\b(?:invest (?:with me|in (?:my|this|crypto|bitcoin)|now)|(?:crypto|trading|investment|business) opportunity|""" +
            """guaranteed (?:profits?|returns?)|double your money|(?:i can|i'll|let me) (?:show|teach|help) you (?:how to )?(?:trade|invest|make money)|""" +
            """join (?:my|our) (?:trading|investment|crypto) (?:group|platform)|(?:amazing|exclusive|lucrative) opportunity|""" +
            """(?:great|special|incredible) opportunity for you)\b""",
    )
    private val negation = Regex(
        """\b(?:don't|do not|never|won't|wouldn't|shouldn't|can't|not to|no need to|refuse to|i'll|i will|i can) (?:ever |just )?$""",
    )

    /** Don't turn an offer to pay, or a warning not to send something, into a request. */
    private fun Regex.requestIn(text: String): MatchResult? = findAll(text).firstOrNull { match ->
        val start = match.range.first
        !negation.containsMatchIn(text.substring(maxOf(0, start - 24), start))
    }

    fun moneyRequest(text: String): MatchResult? =
        if (sharedExpense.containsMatchIn(text)) null else money.requestIn(text)

    fun riskyPayment(text: String): MatchResult? = payment.requestIn(text)

    private const val PLATFORM = """(?:whats ?app|telegram|signal|snapchat|kik|google chat|hangouts)"""
    private val move = Regex(
        """\b(?:move|switch|talk|chat|continue|text me|message me|add me|find me|reach me|take this|let's (?:use|try))\b[^.!?;]{0,28}\b$PLATFORM\b""" +
            """|\b(?:get off (?:this|the) app|give me your (?:number|$PLATFORM)|let's text instead)\b""",
    )
    private val established = Regex("""\b(?:weeks|months|years|a week|a month|a year)\b""")

    // No timestamps or start-of-chat marker. An apparently early move is only informational.
    fun earlyMove(text: String, turn: Int): Boolean =
        turn <= EARLY_TURNS && !established.containsMatchIn(text) && move.requestIn(text) != null

    private val coercion = Regex(
        """\b(?:if you (?:really )?(?:love|loved|care about|cared about|trust|trusted) me|prove (?:that )?you (?:love|trust|care)|""" +
            """(?:don't|do not) tell anyone|keep (?:this|it) (?:a secret|between us)|now or never|""" +
            """(?:act|decide|reply|respond|answer me|do it|do this|send it) (?:right now|now|immediately|asap)|""" +
            """you (?:only )?have \d+ minutes to (?:decide|respond|pay)|or (?:else|i'll expose you))\b""",
    )
    private val urgent = Regex("""\b(?:urgent(?:ly)?|asap|immediately|right away|now|hurry|today|tonight|within \d+ (?:minutes?|hours?))\b""")

    fun pressure(text: String, highStakes: Boolean): Boolean =
        coercion.requestIn(text) != null || (highStakes && urgent.containsMatchIn(text))

    private const val CODE = """(?:one[- ]time (?:code|passcode|password)|otp|2fa(?: code)?|""" +
        """(?:login|verification|security|sms|confirmation|auth) code|code|pin)"""
    private const val SECRET = """(?:$CODE|password|passcode|bank (?:account(?: number)?|details|info|login)|""" +
        """(?:account|routing|credit card|debit card|card|social security) number|cvv|ssn|passport|id(?: card)?|driver'?s licen[cs]e)"""
    private val secretRequest = Regex(
        """\b(?:send|show|tell|give|share|forward|read|text|dm|type|confirm|need|let me see)\b[^.!?;]{0,38}\b$SECRET\b""" +
            """|\b(?:what(?:'s| is)|can i (?:get|have|see)) (?:the|your) $SECRET\b""" +
            """|\b(?:photo|picture|copy) of your (?:id|passport|driver'?s licen[cs]e)\b""",
    )
    private val publicCode = Regex(
        """\b(?:dress|zip|postal|area|discount|coupon|promo|door|qr|booking|ticket|wifi|wi-fi|invitation|invite) (?:code|password)\b""",
    )
    fun requestsSecret(text: String): Boolean = secretRequest.requestIn(publicCode.replace(text, " ")) != null

    private const val LINK = """(?: is| was)?[ :=#-]+"""
    private val ownerSecret = Regex(
        """\b$CODE$LINK(?:\d{4,8}|\d{3}[ -]\d{3})\b|\b\d{4,8} (?:is )?(?:my |the )?$CODE\b""" +
            """|\b(?:password|passcode)(?: is | ?[:=] ?)(?!(?:reset|protected|wrong|private|secret|safe|missing)\b)\S{4,}""" +
            """|\b(?:bank account|account|routing|debit card|credit card|card|bank)(?: (?:number|no\.?))?$LINK(?:\d[ -]?){5,18}\d\b""" +
            """|(?<!\d)\b(?:\d[ -]?){12,18}\d\b(?![ -]?\d)""",
    )
    fun sharesSecret(text: String): Boolean = ownerSecret.containsMatchIn(publicCode.replace(text, " "))

    val distress = Regex(
        """\b(?:(?:in|at|to|admitted to) (?:the )?hospital|(?:hospital|medical) (?:bills?|emergency)|family emergency|stranded|stuck abroad|""" +
            """lost my (?:job|wallet)|(?:card|account) (?:is |was )?(?:frozen|blocked)|(?:was |got )?robbed|""" +
            """(?:mom|mum|mother|dad|father|child|son|daughter|sister|brother) (?:is (?:very )?sick|died|needs surgery)|""" +
            """(?:had|in) (?:a |an )?(?:car )?accident|can't (?:pay|afford) (?:my |the )?rent)\b""",
    )
    val affection = Regex(
        """\b(?:i (?:already |really )?love you|soul ?mates?|love of my life|marry (?:me|you)|""" +
            """(?:you're|you are) (?:my everything|the one)|spend (?:my life|forever) with you)\b""",
    )
    val avoidance = Regex(
        """\b(?:(?:can't|cannot|won't|never|don't|refuse to|unable to|not ready to) (?:do a |do |have a |a )?""" +
            """(?:video ?(?:calls?|chats?)|facetime|meet(?: up)?)\b(?! (?:today|tonight|tomorrow|this |on |until |right now))|""" +
            """(?:camera|webcam) (?:is |has )?(?:always )?(?:broken|not working|doesn't work)|no video (?:calls?|chats?))\b""",
    )

    // Compare explicit first-person statements only. Keep birthplace, travel and employment distinct.
    enum class Detail(private val pattern: Regex) {
        AGE(Regex("""\b(?:i'm|i am|my age is) (\d{2})(?: (?:years? old|yo))?(?=[.!?,;]|$| and )""")),
        LOCATION(Regex("""\b(?:i live in|i'm based in|i am based in) ([a-z'-]+(?: [a-z'-]+){0,2}?)(?=[.!?,;]|$| and | now\b)""")),
        ORIGIN(Regex("""\b(?:i'm|i am) from ([a-z'-]+(?: [a-z'-]+){0,2}?)(?=[.!?,;]|$| and )""")),
        JOB(
            Regex(
                """\b(?:i work as|i'm|i am) an? (doctor|nurse|teacher|engineer|lawyer|pilot|chef|manager|soldier|""" +
                    """surgeon|architect|accountant|designer|dentist|mechanic|driver|firefighter|police officer|software engineer)\b""",
            ),
        );

        fun read(text: String): String? = pattern.find(text)?.groupValues?.get(1)
    }
}
