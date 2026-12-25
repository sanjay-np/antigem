package ai.antigem.data.router

import ai.antigem.data.agent.queue.QueueKey
import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.router.Cooldown
import ai.antigem.domain.router.LimitKind
import ai.antigem.domain.router.RouterRules
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class RouterSettings(
    /** Auto is offered in the agent picker. */
    val enabled: Boolean = true,
    /** The tools Auto may use, first choice first. */
    val tools: List<AgentKind> = RouterRules.routable,
    /** Auto is the agent picked for new chats. */
    val selected: Boolean = false
)

/** A chat Auto started. [from] and [to] link the chats of one task when it moved between tools. */
@Serializable
data class RoutedChat(
    val key: QueueKey,
    /** The task's first request (shortened), for the recap the next tool gets. */
    val task: String = "",
    val from: QueueKey? = null,
    val to: QueueKey? = null,
    /** Why the task went on in [to]. */
    val limit: LimitKind? = null,
    /** The user closed this chat's link line. */
    val linkHidden: Boolean = false
)

/** A tool on hold. Accounts can differ between servers, so each server's tools are held apart. */
@Serializable
data class ToolHold(val agent: AgentKind, val server: String, val kind: LimitKind, val until: Long)

/** What a message's files ask of the tool: a model that reads images, or one that takes audio and video ([media]). */
data class FileNeeds(val images: Boolean = false, val media: Boolean = false)

/** A chat whose message no tool has taken yet. [limit] is null when the chat's first message found no tool. */
data class StuckChat(val limit: LimitKind?, val needs: FileNeeds = FileNeeds())

/**
 * State of the Auto router: the user's order, tools on hold and the chats Auto started. ChatViewModel does the
 * switching and RouterRules decides. Used on the main thread.
 */
class AutoRouter(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("auto_router", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _settings = MutableStateFlow(read<RouterSettings>(SETTINGS) ?: RouterSettings())
    val settings: StateFlow<RouterSettings> = _settings.asStateFlow()

    private val _holds = MutableStateFlow(read<List<ToolHold>>(HOLDS).orEmpty().filter { it.until > System.currentTimeMillis() })
    val holds: StateFlow<List<ToolHold>> = _holds.asStateFlow()

    private val _chats = MutableStateFlow(read<List<RoutedChat>>(CHATS).orEmpty().associateBy { it.key })
    /** Oldest first. */
    val chats: StateFlow<Map<QueueKey, RoutedChat>> = _chats.asStateFlow()

    private val _stuck = MutableStateFlow<Map<QueueKey, StuckChat>>(emptyMap())
    val stuck: StateFlow<Map<QueueKey, StuckChat>> = _stuck.asStateFlow()

    private val _fixed = MutableStateFlow<Set<String>>(emptySet())
    /** Fresh chats started on a tool the user named while Auto is the default. */
    val fixed: StateFlow<Set<String>> = _fixed.asStateFlow()

    private inline fun <reified T> read(key: String): T? =
        prefs.getString(key, null)?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() }

    private inline fun <reified T> write(key: String, value: T) = prefs.edit().putString(key, json.encodeToString(value)).apply()

    fun configure(value: RouterSettings) {
        val tools = value.tools.filter { it in RouterRules.routable }.distinct()
        _settings.value = value.copy(tools = tools)
        write(SETTINGS, _settings.value)
    }

    fun select(auto: Boolean) {
        if (_settings.value.selected != auto) configure(_settings.value.copy(selected = auto))
    }

    // ---- tools on hold

    fun cooldown(agent: AgentKind, server: String): Cooldown? =
        _holds.value.firstOrNull { it.agent == agent && it.server == server }?.let { Cooldown(it.kind, it.until) }

    fun hold(agent: AgentKind, server: String, cooldown: Cooldown) {
        val now = System.currentTimeMillis()
        _holds.update { all ->
            all.filter { it.until > now && !(it.agent == agent && it.server == server) } + ToolHold(agent, server, cooldown.kind, cooldown.until)
        }
        write(HOLDS, _holds.value)
    }

    /** "Try now": the user fixed the problem, or wants to find out. */
    fun release(hold: ToolHold) {
        _holds.update { it - hold }
        write(HOLDS, _holds.value)
    }

    // ---- chats

    fun keepOn(chatId: String) = _fixed.update { (it + chatId).toList().takeLast(MAX_FIXED).toSet() }

    fun letGo(chatId: String) = _fixed.update { it - chatId }

    fun isRouted(key: QueueKey) = key in _chats.value

    fun start(key: QueueKey, task: String) = change { it + (key to RoutedChat(key, task.trim().take(MAX_TASK))) }

    /** [from] goes on as [to]. */
    fun continued(from: QueueKey, to: QueueKey) {
        val limit = _stuck.value[from]?.limit
        change { all ->
            val old = all[from] ?: RoutedChat(from)
            all + (from to old.copy(to = to, limit = limit, linkHidden = false)) + (to to RoutedChat(to, old.task, from = from))
        }
        _stuck.update { it - from }
    }

    fun hideLink(key: QueueKey) = change { all -> all[key]?.let { all + (key to it.copy(linkHidden = true)) } ?: all }

    /** Codex replaces a new chat's temporary id once its thread exists. */
    fun moved(agent: AgentKind, old: String, new: String) {
        val key = _chats.value.keys.firstOrNull { it.agent == agent && it.chat == old } ?: return
        val now = key.copy(chat = new)
        fun fix(k: QueueKey?) = if (k == key) now else k
        change { all ->
            all.values.map { it.copy(key = fix(it.key) ?: it.key, from = fix(it.from), to = fix(it.to)) }.associateBy { it.key }
        }
        _stuck.update { all -> all[key]?.let { all - key + (now to it) } ?: all }
    }

    fun forget(key: QueueKey) {
        _stuck.update { it - key }
        if (key !in _chats.value && _chats.value.values.none { it.from == key || it.to == key }) return
        change { all ->
            (all - key).mapValues { (_, c) -> c.copy(from = c.from.takeIf { it != key }, to = c.to.takeIf { it != key }) }
        }
    }

    fun stick(key: QueueKey, chat: StuckChat) = _stuck.update { it + (key to chat) }

    fun unstick(key: QueueKey) = _stuck.update { it - key }

    private fun change(edit: (Map<QueueKey, RoutedChat>) -> Map<QueueKey, RoutedChat>) {
        _chats.update { edit(it).entries.toList().takeLast(MAX_CHATS).associate { (k, v) -> k to v } }
        write(CHATS, _chats.value.values.toList())
    }

    private companion object {
        const val SETTINGS = "settings"
        const val HOLDS = "holds"
        const val CHATS = "chats"
        const val MAX_CHATS = 100
        const val MAX_FIXED = 30
        const val MAX_TASK = 1_000
    }
}
