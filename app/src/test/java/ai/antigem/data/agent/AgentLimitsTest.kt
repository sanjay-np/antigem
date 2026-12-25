package ai.antigem.data.agent

import ai.antigem.domain.router.LimitKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One failed turn per tool, as its events have it. */
class AgentLimitsTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test fun claude() {
        assertEquals(LimitKind.USAGE, AgentLimits.claude(json(
            """{"type":"result","subtype":"success","is_error":true,"result":"You've hit your session limit · resets 3pm"}"""))?.kind)
        assertEquals(LimitKind.RATE, AgentLimits.claude(json(
            """{"type":"result","subtype":"error_during_execution","is_error":true,"errors":["API Error: 429 Too many requests"]}"""))?.kind)
        assertNull(AgentLimits.claude(json("""{"type":"result","subtype":"error_max_turns","is_error":true,"errors":["Reached maximum number of turns (5)"]}""")))
        // stopped by the user
        assertNull(AgentLimits.claude(json("""{"terminal_reason":"aborted_streaming","errors":["usage limit reached"]}""")))
    }

    @Test fun codex() {
        assertEquals(LimitKind.USAGE, AgentLimits.codex(json("""{"message":"You've hit your usage limit.","codexErrorInfo":"usageLimitExceeded"}"""))?.kind)
        assertEquals(LimitKind.RATE, AgentLimits.codex(json(
            """{"message":"stream failed","codexErrorInfo":{"responseTooManyFailedAttempts":{"httpStatusCode":429}}}"""))?.kind)
        assertNull(AgentLimits.codex(json("""{"message":"At capacity","codexErrorInfo":"serverOverloaded"}""")))
        assertNull(AgentLimits.codex(json("""{"message":"Too long","codexErrorInfo":"contextWindowExceeded"}""")))
        assertNull(AgentLimits.codex(null))
    }

    @Test fun openCode() {
        assertEquals(LimitKind.RATE, AgentLimits.openCode(json("""{"type":"provider.rate-limit","message":"Rate limited","status":429}"""))?.kind)
        assertEquals(LimitKind.USAGE, AgentLimits.openCode(json(
            """{"type":"provider.rate-limit","message":"Rate limited","response":{"body":"{\"code\":\"insufficient_quota\"}"}}"""))?.kind)
        assertEquals(LimitKind.SIGN_IN, AgentLimits.openCode(json("""{"type":"provider.auth","message":"No key"}"""))?.kind)
        assertNull(AgentLimits.openCode(json("""{"type":"unknown","message":"fetch failed"}""")))
    }

    @Test fun deepSeek() {
        assertEquals(LimitKind.USAGE, AgentLimits.dsh(json("""{"code":"QUOTA","status":402,"message":"Insufficient Balance"}"""))?.kind)
        assertEquals(LimitKind.RATE, AgentLimits.dsh(json("""{"code":"RATE_LIMIT","status":429,"message":"Rate limit reached"}"""))?.kind)
        assertNull(AgentLimits.dsh(json("""{"code":"SERVER","status":503,"message":"Service busy"}""")))
    }

    @Test fun antigravityCard() {
        val card = """<!-- error -->{"errorCode":429,"userMessage":"Quota reached for this model"}<!-- /error -->"""
        assertEquals(LimitKind.USAGE, AgentLimits.card("Working on it.\n$card\n")?.kind)
        // it went on after the error
        assertNull(AgentLimits.card("$card\nDone, all tests pass."))
        assertNull(AgentLimits.card("A reply that explains what a rate limit is."))
        assertNull(AgentLimits.card("<!-- error -->not json<!-- /error -->"))
        assertNull(AgentLimits.card(null))
    }
}
