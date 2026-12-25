package ai.antigem.data.agent

import ai.antigem.data.agent.opencode.long
import ai.antigem.data.agent.opencode.o
import ai.antigem.data.agent.opencode.obj
import ai.antigem.data.agent.opencode.str
import ai.antigem.domain.router.LimitClassifier
import ai.antigem.domain.router.LimitHit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Reads a failed turn of each tool as a limit another tool can take over from, or null for any other failure.
 * Uses the raw error the tool sent. The titles on error cards are translated and are never read.
 */
internal object AgentLimits {
    /** Claude's `result` line. Its text is in `errors` or, for the CLI's own notices, in `result`. */
    fun claude(result: JsonObject, now: Long = System.currentTimeMillis()): LimitHit? {
        if (result.str("terminal_reason")?.startsWith("aborted") == true) return null
        val message = (result["errors"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .joinToString("\n").ifBlank { result.str("result").orEmpty() }
        return LimitClassifier.classify(result.str("subtype"), null, message, now)
    }

    /** `turn.error` of Codex: `codexErrorInfo` is a name, or an object with the name as its only key. */
    fun codex(error: JsonObject?, now: Long = System.currentTimeMillis()): LimitHit? {
        if (error == null) return null
        val info = error["codexErrorInfo"]
        val name = (info as? JsonPrimitive)?.contentOrNull ?: info.obj()?.keys?.firstOrNull()
        val status = info.obj()?.values?.firstOrNull().obj().long("httpStatusCode")?.toInt()
        return LimitClassifier.classify(name, status, error.str("message"), now)
    }

    /** The `error` of an OpenCode event. Providers put the reason in the response's body. */
    fun openCode(error: JsonObject?, now: Long = System.currentTimeMillis()): LimitHit? {
        if (error == null) return null
        val message = listOfNotNull(error.str("message"), error.o("response").str("body")).joinToString("\n")
        return LimitClassifier.classify(error.str("type"), error.long("status")?.toInt(), message, now)
    }

    /** `reason.error` of a DeepSeek Harness `turn/end`. */
    fun dsh(error: JsonObject?, now: Long = System.currentTimeMillis()): LimitHit? {
        if (error == null) return null
        return LimitClassifier.classify(error.str("code"), error.long("status")?.toInt(), error.str("message"), now)
    }

    /** A send that failed before the turn started. */
    fun text(message: String?, now: Long = System.currentTimeMillis()): LimitHit? =
        LimitClassifier.classify(null, null, message, now)

    private val card = Regex("<!--\\s*error[^>]*-->([\\s\\S]*?)<!--\\s*/error\\s*-->")
    private val comment = Regex("<!--[\\s\\S]*?-->")

    /**
     * The error card a reply ends with. Antigravity reports its errors only this way, and it is all that is left of a
     * turn that ended while its chat was not open. A card with more of the reply after it was recovered from.
     */
    fun card(reply: String?, now: Long = System.currentTimeMillis()): LimitHit? {
        if (reply == null) return null
        val last = card.findAll(reply).lastOrNull() ?: return null
        val after = reply.substring(last.range.last + 1)
        if ("tool_call" in after || comment.replace(after, "").isNotBlank()) return null
        val error = runCatching { Json.parseToJsonElement(last.groupValues[1].trim()) }.getOrNull().obj() ?: return null
        val message = listOf("userMessage", "shortError", "fullError").mapNotNull { error.str(it)?.take(2_000) }
            .filter { it.isNotBlank() }.distinct().joinToString("\n")
        return LimitClassifier.classify(null, error.long("errorCode")?.toInt(), message, now)
    }
}
