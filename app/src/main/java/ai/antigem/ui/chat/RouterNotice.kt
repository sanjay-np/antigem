package ai.antigem.ui.chat

import ai.antigem.data.agent.queue.QueueKey
import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.router.LimitKind
import ai.antigem.domain.router.RouterPick

/** What the Auto router has to say about the open chat, in the line above the text box. */
internal sealed interface RouterNotice {
    /** The task went on in another chat, because [from] was at this [limit]. */
    data class ContinuedIn(val from: AgentKind, val limit: LimitKind?, val to: QueueKey) : RouterNotice

    /** This chat took the task over. */
    data class ContinuedFrom(val from: QueueKey) : RouterNotice

    /** The chat stopped while it was not open. [next] can take over. */
    data class CanContinue(val from: AgentKind, val limit: LimitKind, val next: AgentKind) : RouterNotice

    /** No tool can take the message now. */
    data class NoTool(val pick: RouterPick.None) : RouterNotice
}
