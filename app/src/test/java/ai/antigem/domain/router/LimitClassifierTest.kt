package ai.antigem.domain.router

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LimitClassifierTest {
    private val now = 1_800_000_000_000L
    private fun kind(message: String?, code: String? = null, status: Int? = null) =
        LimitClassifier.classify(code, status, message, now)?.kind

    @Test fun usageLimits() {
        assertEquals(LimitKind.USAGE, kind("Claude AI usage limit reached|1800003600"))
        assertEquals(LimitKind.USAGE, kind("You've hit your weekly limit"))
        assertEquals(LimitKind.USAGE, kind("Your credit balance is too low to access the API"))
        assertEquals(LimitKind.USAGE, kind("RESOURCE_EXHAUSTED: Quota exceeded for this model"))
        assertEquals(LimitKind.USAGE, kind(null, status = 402))
        // the same status is used for a used-up plan and for "slow down"
        assertEquals(LimitKind.USAGE, kind("insufficient_quota", status = 429))
        assertEquals(LimitKind.USAGE, kind("You exceeded your current quota", code = "rateLimitExceeded"))
    }

    @Test fun rateLimitsAndSignIn() {
        assertEquals(LimitKind.RATE, kind("slow down", status = 429))
        assertEquals(LimitKind.RATE, kind("API Error: 429 Too Many Requests"))
        assertEquals(LimitKind.SIGN_IN, kind("Not logged in · Please run /login"))
        assertEquals(LimitKind.SIGN_IN, kind("denied", status = 401))
        assertEquals(LimitKind.SIGN_IN, kind("Invalid API key"))
    }

    @Test fun otherFailuresStayInTheChat() {
        assertNull(kind(null))
        assertNull(kind("The context limit was reached. Compact the chat."))
        assertNull(kind("prompt is too long: 210000 tokens > 200000 maximum"))
        assertNull(kind("Reached maximum number of turns (20)"))
        assertNull(kind("rate limit", code = "error_max_turns"))
        assertNull(kind("Overloaded", status = 529))
        assertNull(kind("rate limit service unavailable", status = 503))
        assertNull(kind("usage limit", code = "serverOverloaded"))
        assertNull(kind("connection reset by peer"))
    }

    @Test fun resetTimes() {
        fun reset(text: String) = LimitClassifier.classify("rate_limit", null, text, now)!!.resetsAt
        assertEquals(1_800_003_600_000L, reset("usage limit reached|1800003600"))
        assertEquals(now + 7_500_000, reset("Try again in 2 hours 5 minutes."))
        assertEquals(now + 30_000, reset("Please retry after 30s"))
        assertNull(reset("Try again later"))
        assertNull(reset("Try again in a while"))
    }
}
