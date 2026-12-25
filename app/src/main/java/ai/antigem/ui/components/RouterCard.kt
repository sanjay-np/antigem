package ai.antigem.ui.components

import ai.antigem.data.agent.queue.QueueKey
import ai.antigem.domain.router.LimitKind
import ai.antigem.domain.router.NoToolReason
import ai.antigem.i18n.L
import ai.antigem.theme.AppColors
import ai.antigem.ui.chat.RouterNotice
import ai.antigem.ui.claude.formatReset
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The Auto router's line above the text box: where a task went on, or why it could not. */
@Composable
internal fun RouterCard(
    notice: RouterNotice,
    onOpenChat: (QueueKey) -> Unit,
    onContinue: () -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit
) {
    val waiting = notice is RouterNotice.CanContinue || notice is RouterNotice.NoTool
    val accent = if (waiting) AppColors.warning else MaterialTheme.colorScheme.primary
    val linked = when (notice) {
        is RouterNotice.ContinuedIn -> notice.to
        is RouterNotice.ContinuedFrom -> notice.from
        else -> null
    }
    val talkBack = rememberTalkBackOn()
    Surface(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(.5.dp, accent.copy(alpha = .32f))
    ) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f)
                    .then(if (linked == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = L.common.open) { onOpenChat(linked) })
                    .heightIn(min = 44.dp).padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.AutoMirrored.Outlined.AltRoute, null, Modifier.size(18.dp), tint = accent)
                // read out when the chat changes tools: nothing asked the user before
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Text(notice.title(), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface)
                    notice.detail()?.let {
                        Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            when (notice) {
                is RouterNotice.CanContinue -> TextButton(onContinue) { Text(L.components.routerCard.continueIn(notice.next.label()), fontSize = 13.sp) }
                is RouterNotice.NoTool -> TextButton(onSettings) { Text(L.common.settings, fontSize = 13.sp) }
                else -> {}
            }
            IconButton(onClose, Modifier.a11yMinTouchTarget(talkBack).size(36.dp)) {
                Icon(Icons.Rounded.Close, L.common.dismiss, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun RouterNotice.title(): String {
    val t = L.components.routerCard
    return when (this) {
        is RouterNotice.ContinuedIn -> when (limit) {
            null -> t.continuedIn(to.agent.label())
            LimitKind.SIGN_IN -> t.signInContinuedIn(from.label(), to.agent.label())
            LimitKind.USAGE, LimitKind.RATE -> t.limitContinuedIn(from.label(), to.agent.label())
        }
        is RouterNotice.ContinuedFrom -> t.continuedFrom(from.agent.label())
        is RouterNotice.CanContinue -> if (limit == LimitKind.SIGN_IN) t.signInRejected(from.label()) else t.limitReached(from.label())
        is RouterNotice.NoTool -> when (pick.reason) {
            NoToolReason.LIMIT -> t.allAtLimit
            NoToolReason.UNSUITABLE -> t.cantReadFiles
            NoToolReason.NOT_READY -> t.notReady
        }
    }
}

private fun RouterNotice.detail(): String? {
    val pick = (this as? RouterNotice.NoTool)?.pick ?: return null
    val tool = pick.first ?: return null
    val time = pick.firstAt?.let { formatReset(null, it / 1000) } ?: return null
    return L.components.routerCard.firstBack(tool.label(), time)
}
