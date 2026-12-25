package ai.antigem.data.agent

import ai.antigem.data.files.AttachedFiles
import ai.antigem.data.remote.PromptExpansion

/** A chat message as the user reads it: no thinking, tool calls, error cards, file lists or hidden instructions. */
internal object VisibleText {
    private val thought = Regex("<!--\\s*thought[^>]*-->[\\s\\S]*?(<!--\\s*/thought\\s*-->|$)")
    private val thoughtTag = Regex("<thought>[\\s\\S]*?</thought>", RegexOption.IGNORE_CASE)
    private val thinkingTag = Regex("<thinking>[\\s\\S]*?</thinking>", RegexOption.IGNORE_CASE)
    private val errorCard = Regex("<!--\\s*error[^>]*-->[\\s\\S]*?<!--\\s*/error\\s*-->")
    private val trailingSpace = Regex("[ \t]+\n")
    private val extraLines = Regex("\n{3,}")
    private val comment = Regex("<!--[\\s\\S]*?-->")

    fun user(raw: String): String = PromptExpansion.collapse(AttachedFiles.extract(raw, "visible").first).trim()

    fun reply(raw: String): String {
        var s = PromptExpansion.collapse(raw)
        s = errorCard.replace(s, "")
        s = thought.replace(s, "")
        s = thoughtTag.replace(s, "")
        s = thinkingTag.replace(s, "")
        s = comment.replace(s, "")
        return s.replace(trailingSpace, "\n").replace(extraLines, "\n\n").trim()
    }
}
