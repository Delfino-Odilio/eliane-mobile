package app.ocmobile.data

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Going back in a chat: editing an earlier message or undoing the agent's work from a reply on. Both
 * use OpenCode's revert: the messages from that point disappear and the files the agent changed there
 * are put back as they were. What can't come back (commands that ran, pages it posted to) is said
 * plainly before you agree. The same on both apps.
 */
object Rewind {
    class Risk(val messages: Int, val files: List<String>, val commands: List<String>, val web: Int)

    private fun JsonObject.o(k: String) = this[k] as? JsonObject
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.content

    /** What goes away if the chat goes back to [fromId] (that message included). */
    fun risk(messages: List<ChatMessage>, fromId: String): Risk {
        val gone = messages.filter { it.id >= fromId }
        val files = LinkedHashSet<String>(); val commands = ArrayList<String>(); var web = 0
        gone.forEach { m ->
            m.parts.forEach { p ->
                when (p.type) {
                    "patch" -> (p.raw["files"] as? JsonArray)?.forEach { f -> (f as? JsonPrimitive)?.content?.let { files += it.substringAfterLast('/') } }
                    "tool" -> {
                        val tool = p.raw.s("tool").orEmpty()
                        val input = p.raw.o("state")?.o("input")
                        when (tool) {
                            "edit", "write", "patch", "multiedit" -> (input?.s("filePath") ?: input?.s("path"))?.let { files += it.substringAfterLast('/') }
                            "bash" -> input?.s("command")?.let { commands += it.lineSequence().first().take(60) }
                            "webfetch", "websearch" -> web++
                        }
                    }
                }
            }
        }
        return Risk(gone.size, files.toList(), commands, web)
    }

    /** The warning, line by line; empty when nothing after it would be lost. */
    fun warning(r: Risk, editing: Boolean): List<String> = buildList {
        val later = if (editing) r.messages - 1 else r.messages
        if (later > 0) add("$later ${if (later == 1) "message" else "messages"} after it will be deleted from the chat.")
        if (r.files.isNotEmpty()) add("Files the agent changed from there go back to how they were: " + r.files.take(6).joinToString(", ") + (if (r.files.size > 6) " and ${r.files.size - 6} more" else "") + ". Your own edits to them since then are lost too.") // i18n-ignore
        if (r.commands.isNotEmpty()) add("${r.commands.size} ${if (r.commands.size == 1) "command" else "commands"} it ran can't be undone (installs, git push, deleted files outside the project stay as they are): " + r.commands.take(3).joinToString("; ") { "`$it`" }) // i18n-ignore
        if (r.web > 0) add("Anything it sent to websites stays sent.")
    }

    /** Chats with work undone that can still be brought back (until the next message is sent). */
    val undone = mutableStateMapOf<String, Boolean>()
}
