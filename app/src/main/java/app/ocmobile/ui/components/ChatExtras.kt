package app.ocmobile.ui.components

import androidx.compose.animation.core.animateFloat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.Chat
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.screens.previewTargets
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.launch
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/** The server stopped mid-task: continue from there or cancel. */
@Composable
fun InterruptedCard(id: String) {
    val c = Oc.c
    val ctx = LocalContext.current
    val set by Graph.chats.interrupted.collectAsState()
    if (id !in set) return
    val look = Oc.look.id
    val shape = when (look) { "terminal" -> RectangleShape; "hairline" -> RoundedCornerShape(2.dp); "kimi", "cloud" -> RoundedCornerShape(28.dp); else -> RoundedCornerShape(20.dp) }
    Column(
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(shape).background(if (look == "hairline" || look == "terminal") c.bg else c.surface)
            .border(1.dp, c.warn.copy(alpha = 0.5f), shape).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(Ic.Warning, tint = c.warn, size = 18.dp); Spacer(Modifier.width(10.dp))
            Txt(if (look == "hairline") "TASK INTERRUPTED" else "The task was interrupted", size = if (look == "hairline") 12.sp else 16.sp, weight = FontWeight.Medium, family = if (look == "hairline" || look == "terminal") Oc.mono else null)
        }
        Spacer(Modifier.height(6.dp))
        Txt("The server stopped while OpenCode was working, so it didn't finish. Continue from where it stopped?", size = 14.sp, color = c.textDim, lineHeight = 20.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Cancel", { Graph.chats.dismissInterrupted(id) })
            SmallButton("Continue", { Graph.scope.launch { runCatching { Graph.chats.resumeInterrupted(ctx, id) }.onFailure { Graph.chats.toasts.tryEmit(it.message ?: "Could not continue") } } }, filled = true)
        }
    }
}

/** On home: a list of interrupted tasks, so you don't have to hunt for them in chats. */
@Composable
fun InterruptedBanner(onOpen: (String) -> Unit) {
    val c = Oc.c
    val set by Graph.chats.interrupted.collectAsState()
    val ids = set.filter { Graph.chats.session(it) != null }
    if (ids.isEmpty()) return
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(CircleShape).background(c.surface).border(1.dp, c.warn.copy(alpha = 0.45f), CircleShape)
            .tap(scale = 0.98f) { onOpen(ids.first()) }.padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(Ic.Warning, tint = c.warn, size = 17.dp); Spacer(Modifier.width(10.dp))
        Txt(
            if (ids.size == 1) "Interrupted: " + (Graph.chats.session(ids.first())?.displayTitle ?: "a task") else "${ids.size} tasks were interrupted",
            Modifier.weight(1f), size = 14.sp, maxLines = 1,
        )
        Txt("Open", size = 14.sp, color = c.accent)
    }
}

/** What the user closed over the input, per chat, so it doesn't come back with the next frame. */
object Dismissed {
    val keys = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
    fun has(k: String) = keys[k] == true
    fun add(k: String) { keys[k] = true }
}

/**
 * Above the input: open in the preview a site the agent started or wrote. A dev server is shown only while
 * it answers (the agent often starts one to check the build and stops it), and a cross puts a chip away.
 */
@Composable
fun PreviewChips(chat: Chat, id: String, nav: Nav) {
    val c = Oc.c
    val targets = remember(chat.messages.size, chat.messages.lastOrNull()?.parts?.size) { previewTargets(chat) }
        .filter { (_, url) -> !Dismissed.has("preview:$id:$url") }
    // which addresses answer now; checked again every few seconds while the chat is open
    val live by androidx.compose.runtime.produceState(emptySet<String>(), targets) {
        while (true) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { targets.map { it.second }.filter(::answers).toSet() }
            kotlinx.coroutines.delay(4000)
        }
    }
    val shown = targets.filter { it.second in live }
    androidx.compose.animation.AnimatedVisibility(
        shown.isNotEmpty(),
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(app.ocmobile.ui.theme.Mo.SMALL, easing = app.ocmobile.ui.theme.Mo.Out)) + androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(app.ocmobile.ui.theme.Mo.SMALL, easing = app.ocmobile.ui.theme.Mo.Out)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(app.ocmobile.ui.theme.Mo.TAP, easing = app.ocmobile.ui.theme.Mo.Out)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(app.ocmobile.ui.theme.Mo.SMALL, easing = app.ocmobile.ui.theme.Mo.Out)),
    ) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { (label, url) ->
                Row(
                    Modifier.clip(CircleShape).background(c.bg).border(1.dp, c.border, CircleShape),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.tap(scale = 0.97f) { nav.push(Route.Preview(url, id)) }.padding(start = 12.dp, end = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        // a small ink dot breathing: it is running right now
                        val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "live")
                        val a by pulse.animateFloat(0.35f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "liveA")
                        androidx.compose.foundation.layout.Box(Modifier.padding(end = 8.dp).size(6.dp).clip(CircleShape).background(c.text.copy(alpha = a)))
                        Txt("Preview $label", size = 13.sp, maxLines = 1)
                    }
                    androidx.compose.foundation.layout.Box(
                        Modifier.size(30.dp).clip(CircleShape).tap(scale = 0.9f) { Dismissed.add("preview:$id:$url") },
                        contentAlignment = Alignment.Center,
                    ) { Ico(Ic.Close, tint = c.textDim, size = 14.dp) }
                }
            }
        }
    }
}

/** Whether something listens at the address: a file preview always does, a dev server only while it runs. */
private fun answers(url: String): Boolean {
    val u = android.net.Uri.parse(url)
    if (u.port == app.ocmobile.data.PhoneBridge.PORT) return true
    return runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress(u.host ?: "127.0.0.1", u.port), 600); true } }.getOrDefault(false)
}

