package ai.antigem.ui.settings.agents

import ai.antigem.data.router.AutoRouter
import ai.antigem.data.router.ToolHold
import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.router.LimitKind
import ai.antigem.domain.router.RouterRules
import ai.antigem.i18n.L
import ai.antigem.ui.claude.formatReset
import ai.antigem.ui.components.AgentLogo
import ai.antigem.ui.components.label
import ai.antigem.ui.settings.SettingsSection
import ai.antigem.ui.settings.chat.OrderGroups
import ai.antigem.ui.settings.chat.OrderItem
import ai.antigem.ui.settings.components.*
import ai.antigem.ui.settings.home.DirectoryLinks
import ai.antigem.ui.settings.search.SearchableSetting
import ai.antigem.ui.settings.search.searchableSetting
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Settings → Agents → Auto router: whether Auto is offered, the order it tries tools in and the ones on hold. */
@Composable
internal fun AutoRouterPage(
    router: AutoRouter, enabledAgents: Set<AgentKind>, isHere: (ToolHold) -> Boolean, open: (SettingsSection) -> Unit
) {
    val settings by router.settings.collectAsState()
    val holds by router.holds.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(holds) {
        while (true) {
            now = System.currentTimeMillis()
            delay(20_000)
        }
    }
    val note = MaterialTheme.typography.bodyMedium
    AgentColumn {
        SettingsCardRow {
            SearchableSetting(SettingsSection.AUTO_ROUTER, L.settings.autoRouter.enable, hint = L.settings.autoRouter.enableInfo,
                keywords = "automatic switch provider fallback usage limit quota next agent") {
                SettingsSwitch(L.settings.autoRouter.enable, settings.enabled, { router.configure(settings.copy(enabled = it)) },
                    hint = L.settings.autoRouter.enableInfo)
            }
            SettingsRule()
            Text(L.settings.autoRouter.privacy, Modifier.padding(16.dp), style = note)
        }
        if (settings.tools.count { it in enabledAgents } < 2) {
            SettingsCardRow {
                Text(L.settings.autoRouter.needTwo, Modifier.padding(16.dp), style = note, color = MaterialTheme.colorScheme.error)
            }
            DirectoryLinks(SettingsSection.AGENT_SELECTION to Icons.Outlined.Tune, open = open)
        }
        Column(Modifier.searchableSetting(SettingsSection.AUTO_ROUTER, L.settings.autoRouter.order,
            hint = L.settings.autoRouter.orderInfo, keywords = "priority first reorder fallback agents")) {
            SettingsCardRow {
                SettingsGroupLabel(L.settings.autoRouter.order)
                Text(L.settings.autoRouter.orderInfo, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OrderGroups(settings.tools.map { it.name }, RouterRules.routable.map { it.name }, minShown = 2,
                save = { order -> router.configure(settings.copy(tools = order.map { AgentKind.valueOf(it) })) }) { id ->
                val agent = AgentKind.valueOf(id)
                OrderItem(agent.label(), Icons.AutoMirrored.Outlined.AltRoute, Modifier, logo = { AgentLogo(agent, Modifier.size(24.dp)) })
            }
        }
        val held = holds.filter { it.until > now && isHere(it) }
        if (held.isNotEmpty()) SettingsCardRow {
            SettingsGroupLabel(L.settings.autoRouter.skipped)
            held.forEachIndexed { index, hold ->
                if (index > 0) SettingsRule()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AgentLogo(hold.agent, Modifier.size(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(hold.agent.label(), style = MaterialTheme.typography.titleSmall)
                        Text(reason(hold), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton({ router.release(hold) }) { Text(L.settings.autoRouter.tryNow) }
                }
            }
        }
    }
}

private fun reason(hold: ToolHold): String {
    val time = formatReset(null, hold.until / 1000).orEmpty()
    return when (hold.kind) {
        LimitKind.USAGE -> L.settings.autoRouter.usageLimit(time)
        LimitKind.RATE -> L.settings.autoRouter.rateLimit(time)
        LimitKind.SIGN_IN -> L.settings.autoRouter.signIn(time)
    }
}
