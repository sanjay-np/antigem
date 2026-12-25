package ai.antigem.domain.router

import ai.antigem.domain.model.AgentKind

/** One plan limit of a tool: the share used (0..1) and when it starts again (epoch ms). */
data class UsageWindow(val used: Double, val resetsAt: Long?)

/** A tool Auto leaves alone until [until] (epoch ms) because of [kind]. */
data class Cooldown(val kind: LimitKind, val until: Long)

/** What the router knows about one tool right now. */
data class RouterTool(
    val agent: AgentKind,
    /** Installed, turned on, reachable and (where the tool says so) signed in. */
    val ready: Boolean,
    /** Can handle the message, e.g. its model reads images. */
    val suitable: Boolean = true,
    /** The plan limits that count for its selected model. Empty: the tool reports none. */
    val usage: List<UsageWindow> = emptyList(),
    val cooldown: Cooldown? = null
)

/** Why no tool can take the message. */
enum class NoToolReason {
    /** Every tool that could be used is at a limit. */
    LIMIT,

    /** Tools are available, but none can handle this message. */
    UNSUITABLE,

    /** Nothing in the list is installed, turned on and signed in. */
    NOT_READY
}

sealed interface RouterPick {
    data class Use(val agent: AgentKind) : RouterPick

    /** [first] is the tool that can be used again soonest, at [firstAt] (epoch ms), when that is known. */
    data class None(val reason: NoToolReason, val first: AgentKind? = null, val firstAt: Long? = null) : RouterPick
}

/** The rules of the Auto router. No clock, storage or platform calls, so every app can share them. */
object RouterRules {
    const val DEFAULT_USAGE_COOLDOWN = 30 * 60_000L
    const val RATE_COOLDOWN = 5 * 60_000L
    const val SIGN_IN_COOLDOWN = 30 * 60_000L

    /** Shown as 100% used. The numbers come rounded, so an exact 1.0 may never arrive. */
    private const val FULL = 0.995

    /** The tools a chat can be routed to, in the default order. On-device models have no tools or limits. */
    val routable: List<AgentKind> = AgentKind.entries.filter { it != AgentKind.LOCAL }

    /** The first tool of [tools] (the user's order) that can take the message at [now]. */
    fun next(tools: List<RouterTool>, now: Long): RouterPick {
        val ready = tools.filter { it.ready }
        ready.firstOrNull { it.suitable && blockedUntil(it, now) == null }?.let { return RouterPick.Use(it.agent) }
        // a tool that only waits for its reset is worth naming; one that cannot read the message is not
        val waiting = ready.filter { it.suitable }
        if (waiting.isEmpty()) return RouterPick.None(if (ready.isEmpty()) NoToolReason.NOT_READY else NoToolReason.UNSUITABLE)
        val limited = waiting.filter { it.cooldown?.takeIf { c -> c.until > now }?.kind != LimitKind.SIGN_IN }
        if (limited.isEmpty()) return RouterPick.None(NoToolReason.NOT_READY)
        val first = limited.minBy { blockedUntil(it, now) ?: Long.MAX_VALUE }
        return RouterPick.None(NoToolReason.LIMIT, first.agent, blockedUntil(first, now))
    }

    /** When [tool] can be used again, null when it can be used at [now]. */
    fun blockedUntil(tool: RouterTool, now: Long): Long? =
        listOfNotNull(tool.cooldown?.until, fullUntil(tool.usage)).filter { it > now }.maxOrNull()

    /** The latest reset among the used-up limits: a tool works again only when all of them have started over. */
    private fun fullUntil(usage: List<UsageWindow>): Long? =
        usage.filter { it.used >= FULL }.mapNotNull { it.resetsAt }.maxOrNull()

    /** How long to leave a tool alone after [hit]. [usage] is what the tool reported about its plan. */
    fun cooldown(hit: LimitHit, usage: List<UsageWindow>, now: Long): Cooldown {
        val until = when (hit.kind) {
            LimitKind.SIGN_IN -> now + SIGN_IN_COOLDOWN
            LimitKind.USAGE -> listOfNotNull(hit.resetsAt, fullUntil(usage)).filter { it > now }.maxOrNull()
                ?: (now + DEFAULT_USAGE_COOLDOWN)
            LimitKind.RATE -> hit.resetsAt?.takeIf { it > now } ?: (now + RATE_COOLDOWN)
        }
        return Cooldown(hit.kind, until)
    }
}
