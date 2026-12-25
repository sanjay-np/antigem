package ai.antigem.domain.router

/** Why a tool could not answer, when another tool can take over. */
enum class LimitKind {
    /** The plan's usage limit is reached, or the account has no credit left. */
    USAGE,

    /** Too many requests in a short time, still refused after the tool's own retries. */
    RATE,

    /** Not signed in, or the provider rejected the key. */
    SIGN_IN
}

/** [resetsAt]: when the tool said it can be used again (epoch ms), null when it did not say. */
data class LimitHit(val kind: LimitKind, val resetsAt: Long? = null)

/**
 * Tells a limit from every other failure, from what the tool itself reported: its error code, the HTTP status and its
 * own message. Never pass a card's title here, titles are translated.
 *
 * Only call it for a turn that failed. A reply that talks about rate limits is not a limit.
 */
object LimitClassifier {
    /** Error codes of Codex (`codexErrorInfo`), DeepSeek Harness and OpenCode (`error.type`), lowercase. */
    private val codes = mapOf(
        "usagelimitexceeded" to LimitKind.USAGE,
        "quota" to LimitKind.USAGE,
        "ratelimitexceeded" to LimitKind.RATE,
        "rate_limit" to LimitKind.RATE,
        "provider.rate-limit" to LimitKind.RATE,
        "unauthorized" to LimitKind.SIGN_IN,
        "invalid_credential" to LimitKind.SIGN_IN,
        "missing_credential" to LimitKind.SIGN_IN,
        "provider.auth" to LimitKind.SIGN_IN
    )

    /** Codes that name another problem. Their message is not searched for limit words. */
    private val otherCodes = setOf(
        "contextwindowexceeded", "serveroverloaded", "modelnotfound", "sandboxerror", "unknown_model", "error_max_turns"
    )

    /** Limits of one request, one chat or the disk. Another tool is not asked to take over for these. */
    private val notALimit = Regex(
        "context (window|length|limit)|maximum context|(prompt|input|conversation|request) is too (long|large)|" +
            "max(imum)?[ _-](number of )?turns|turn limit|output token|max_tokens|overloaded|disk quota|larger than max",
        RegexOption.IGNORE_CASE
    )
    private val usage = Regex(
        "usage limit|(hour|daily|weekly|monthly|session|plan|spend(ing)?) limit|" +
            "(hit|reached|exceeded) your [^.\\n]{0,40}limit|quota|resource_exhausted|" +
            "out of (extra usage|credits?)|credit balance|insufficient[_ ](credits?|balance|funds|quota)|payment required|billing",
        RegexOption.IGNORE_CASE
    )
    private val rate = Regex("rate[ _-]?limit|too many requests", RegexOption.IGNORE_CASE)
    private val signIn = Regex(
        "not (logged|signed) in|/login|log ?in again|sign ?in again|(invalid|incorrect|missing)[_ ](x-)?api[_ -]?key|unauthori[sz]ed|" +
            "authentication_error|failed to authenticate|authentication (failed|required)|" +
            "(oauth|access|auth)[a-z ]{0,20}(token|session)[a-z ]{0,10}expired",
        RegexOption.IGNORE_CASE
    )
    private val statusInText = Regex("(?:API Error:?|HTTP|status(?: code)?:?)\\s*(?:Request rejected\\s*)?\\(?([45]\\d\\d)\\b", RegexOption.IGNORE_CASE)
    private val leadingStatus = Regex("^\\s*([45]\\d\\d)\\b")

    /** Null: not a limit, the chat stays where it is. [now] is the clock a "try again in 2 hours" counts from. */
    fun classify(code: String?, status: Int?, message: String?, now: Long): LimitHit? {
        val text = message.orEmpty()
        val known = code.orEmpty().lowercase()
        if (known in otherCodes) return null
        val http = status ?: (statusInText.find(text) ?: leadingStatus.find(text))?.groupValues?.get(1)?.toIntOrNull()
        val kind = codes[known]?.let { if (it == LimitKind.RATE && usage.containsMatchIn(text)) LimitKind.USAGE else it }
            ?: byStatus(http, text)
            ?: byText(http, text)
            ?: return null
        return LimitHit(kind, if (kind == LimitKind.SIGN_IN) null else resetIn(text, now))
    }

    private fun byStatus(status: Int?, text: String): LimitKind? = when (status) {
        402 -> LimitKind.USAGE
        // a provider answers 429 both for "slow down" and for a used-up plan
        429 -> if (usage.containsMatchIn(text)) LimitKind.USAGE else LimitKind.RATE
        401 -> LimitKind.SIGN_IN
        else -> null
    }

    private fun byText(status: Int?, text: String): LimitKind? = when {
        status != null && status >= 500 -> null
        notALimit.containsMatchIn(text) -> null
        usage.containsMatchIn(text) -> LimitKind.USAGE
        rate.containsMatchIn(text) -> LimitKind.RATE
        signIn.containsMatchIn(text) -> LimitKind.SIGN_IN
        else -> null
    }

    private val epoch = Regex("\\|(\\d{10})\\b")
    private val wait = Regex(
        "(?:again|retry|resets?|reset after|available)\\s+(?:in|after)\\s+((?:\\d+(?:\\.\\d+)?\\s*[a-z]+[\\s,]*(?:and\\s+)?){1,4})",
        RegexOption.IGNORE_CASE
    )
    private val amount = Regex("(\\d+(?:\\.\\d+)?)\\s*([a-z]+)", RegexOption.IGNORE_CASE)

    /** The reset time in the tool's own words ("limit reached|1767225600", "try again in 2 hours 5 minutes"). */
    private fun resetIn(text: String, now: Long): Long? {
        epoch.find(text)?.let { return it.groupValues[1].toLong() * 1000 }
        val words = wait.find(text)?.groupValues?.get(1) ?: return null
        var ms = 0.0
        for (part in amount.findAll(words)) {
            val unit = when (part.groupValues[2].lowercase()) {
                "d", "day", "days" -> 86_400_000L
                "h", "hr", "hrs", "hour", "hours" -> 3_600_000L
                "m", "min", "mins", "minute", "minutes" -> 60_000L
                "s", "sec", "secs", "second", "seconds" -> 1_000L
                "ms" -> 1L
                else -> break
            }
            ms += part.groupValues[1].toDouble() * unit
        }
        return if (ms > 0) now + ms.toLong() else null
    }
}
