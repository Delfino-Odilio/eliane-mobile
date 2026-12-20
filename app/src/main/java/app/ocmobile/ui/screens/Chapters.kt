package app.ocmobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.ChatMessage
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Oc

/** The message the way it reads on screen: no #, **, `, links shown as their words. */
fun messagePlain(m: ChatMessage): String = messageText(m).lineSequence().joinToString("\n") { line ->
    line.replace(Regex("^#{1,6}\\s+"), "").replace(Regex("^```.*$"), "")
        .replace(Regex("!?\\[([^]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("(\\*\\*|__|~~|`)"), "")
}.replace(Regex("\n{3,}"), "\n\n").trim()

/** Chapters you pinned in a chat: a line over the message and a list in ⋮ to jump between them (as on the computer). */
object Chapters {
    class Chapter(val messageId: String, val title: String)
    private val cache = mutableStateMapOf<String, List<Chapter>>()

    fun of(sessionId: String): List<Chapter> = cache.getOrPut(sessionId) {
        Graph.prefs.chapters(sessionId).lines().mapNotNull { l -> l.split('\t', limit = 2).takeIf { it.size == 2 }?.let { Chapter(it[0], it[1]) } }
    }
    fun title(sessionId: String, messageId: String) = of(sessionId).firstOrNull { it.messageId == messageId }?.title

    fun pin(sessionId: String, messageId: String, title: String) = save(sessionId, of(sessionId).filter { it.messageId != messageId } + Chapter(messageId, title))
    fun unpin(sessionId: String, messageId: String) = save(sessionId, of(sessionId).filter { it.messageId != messageId })

    private fun save(sessionId: String, list: List<Chapter>) {
        cache[sessionId] = list
        Graph.prefs.setChapters(sessionId, list.joinToString("\n") { it.messageId + "\t" + it.title })
    }

    /** A chapter's name: the first line of the message, cut short. */
    fun titleFrom(text: String): String {
        val t = text.lineSequence().map { it.trim().trimStart('#', '>', '-', '*', ' ') }.firstOrNull { it.isNotBlank() }.orEmpty()
        return if (t.length > 40) t.take(39).trimEnd() + "…" else t.ifBlank { "Chapter" }
    }
}

/** The line over a message that starts a chapter. */
@Composable
fun ChapterLine(sessionId: String, messageId: String) {
    val title = Chapters.title(sessionId, messageId) ?: return
    val c = Oc.c
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(16.dp).height(1.dp).background(c.border))
        Spacer(Modifier.width(10.dp))
        Txt(title, size = 13.sp, color = c.textDim, maxLines = 1)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(c.border))
    }
}
