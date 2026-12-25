package ai.antigem.domain.router

import ai.antigem.domain.model.AgentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouterRulesTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private fun tool(
        agent: AgentKind, ready: Boolean = true, suitable: Boolean = true,
        usage: List<UsageWindow> = emptyList(), cooldown: Cooldown? = null
    ) = RouterTool(agent, ready, suitable, usage, cooldown)

    private val claude = tool(AgentKind.CLAUDE)
    private val codex = tool(AgentKind.CODEX)

    @Test fun theUsersOrderDecides() {
        assertEquals(RouterPick.Use(AgentKind.CODEX), RouterRules.next(listOf(codex, claude), now))
        assertEquals(RouterPick.Use(AgentKind.CLAUDE), RouterRules.next(listOf(claude, codex), now))
    }

    @Test fun signedOutAndTextOnlyToolsAreSkipped() {
        assertEquals(RouterPick.Use(AgentKind.CODEX), RouterRules.next(listOf(claude.copy(ready = false), codex), now))
        assertEquals(RouterPick.Use(AgentKind.CODEX), RouterRules.next(listOf(claude.copy(suitable = false), codex), now))
    }

    @Test fun aCooldownEndsByItself() {
        val held = claude.copy(cooldown = Cooldown(LimitKind.RATE, now + 1))
        assertEquals(RouterPick.Use(AgentKind.CODEX), RouterRules.next(listOf(held, codex), now))
        assertEquals(RouterPick.Use(AgentKind.CLAUDE), RouterRules.next(listOf(held, codex), now + 1))
    }

    @Test fun aUsedUpPlanCountsOnlyUntilItsReset() {
        val full = claude.copy(usage = listOf(UsageWindow(1.0, now + hour), UsageWindow(.4, now + 90 * hour)))
        assertEquals(now + hour, RouterRules.blockedUntil(full, now))
        assertEquals(RouterPick.Use(AgentKind.CODEX), RouterRules.next(listOf(full, codex), now))
        assertEquals(RouterPick.Use(AgentKind.CLAUDE), RouterRules.next(listOf(full, codex), now + hour))
        // full, but with no known reset: the tool itself has to say so
        assertNull(RouterRules.blockedUntil(claude.copy(usage = listOf(UsageWindow(1.0, null))), now))
    }

    @Test fun allAtTheirLimitNamesTheFirstOneBack() {
        val tools = listOf(
            claude.copy(cooldown = Cooldown(LimitKind.USAGE, now + 3 * hour)),
            codex.copy(usage = listOf(UsageWindow(1.0, now + hour))),
            tool(AgentKind.OPENCODE, cooldown = Cooldown(LimitKind.SIGN_IN, now + 60_000))
        )
        assertEquals(RouterPick.None(NoToolReason.LIMIT, AgentKind.CODEX, now + hour), RouterRules.next(tools, now))
    }

    @Test fun otherReasonsForNoTool() {
        assertEquals(RouterPick.None(NoToolReason.NOT_READY), RouterRules.next(emptyList(), now))
        assertEquals(RouterPick.None(NoToolReason.NOT_READY), RouterRules.next(listOf(claude.copy(ready = false)), now))
        assertEquals(RouterPick.None(NoToolReason.UNSUITABLE), RouterRules.next(listOf(claude.copy(suitable = false)), now))
        val rejected = claude.copy(cooldown = Cooldown(LimitKind.SIGN_IN, now + hour))
        assertEquals(RouterPick.None(NoToolReason.NOT_READY), RouterRules.next(listOf(rejected), now))
    }

    @Test fun cooldownLengths() {
        fun until(hit: LimitHit, usage: List<UsageWindow> = emptyList()) = RouterRules.cooldown(hit, usage, now).until - now
        assertEquals(RouterRules.DEFAULT_USAGE_COOLDOWN, until(LimitHit(LimitKind.USAGE)))
        assertEquals(2 * hour, until(LimitHit(LimitKind.USAGE), listOf(UsageWindow(1.0, now + 2 * hour))))
        assertEquals(hour, until(LimitHit(LimitKind.USAGE, now + hour)))
        // a reset that has passed says nothing about this limit
        assertEquals(RouterRules.DEFAULT_USAGE_COOLDOWN, until(LimitHit(LimitKind.USAGE, now - hour)))
        assertEquals(RouterRules.RATE_COOLDOWN, until(LimitHit(LimitKind.RATE)))
        assertEquals(RouterRules.SIGN_IN_COOLDOWN, until(LimitHit(LimitKind.SIGN_IN)))
    }
}
