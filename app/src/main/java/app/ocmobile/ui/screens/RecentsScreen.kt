package app.ocmobile.ui.screens

import androidx.compose.animation.core.tween
import app.ocmobile.ui.theme.Mo

import androidx.compose.ui.text.withStyle
import app.ocmobile.ui.theme.kimiLike
import app.ocmobile.ui.theme.screenBackdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.EmptyState
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.launch

fun ago(ms: Long): String {
    val d = (System.currentTimeMillis() - ms) / 1000
    return when {
        d < 60 -> "just now"
        d < 3600 -> "${d / 60} minute${if (d / 60 == 1L) "" else "s"} ago"
        d < 86400 -> "${d / 3600} hour${if (d / 3600 == 1L) "" else "s"} ago"
        d < 172800 -> "Yesterday"
        else -> "${d / 86400} days ago"
    }
}

@Composable
fun RecentsScreen(nav: Nav, onMenu: () -> Unit) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    // sessions linked to an Eliane conversation appear once, as that conversation
    val elianeConvs by app.ocmobile.data.Conversations.list.collectAsState()
    LaunchedEffect(Unit) { app.ocmobile.data.Conversations.ensureLoaded() }
    val linked = app.ocmobile.data.Conversations.linkedSessionIds(elianeConvs)
    val sessions = Graph.chats.chatsOnly(Graph.chats.sessions.collectAsState().value).filter { it.id !in linked }
    val statuses by Graph.chats.statuses.collectAsState()
    val questions by Graph.chats.questions.collectAsState()
    val perms by Graph.chats.permissions.collectAsState()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    var filterMenu by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var confirm by remember { mutableStateOf(false) }
    val pinned = Graph.prefs.pinnedSet()

    LaunchedEffect(Unit) { Graph.chats.refreshSessions() }
    // search in chat text and memory, with a pause after typing so the database isn't hit on every letter
    var hits by remember { mutableStateOf<List<app.ocmobile.data.Search.Hit>>(emptyList()) }
    var memHits by remember { mutableStateOf<List<app.ocmobile.data.Search.MemoryHit>>(emptyList()) }
    LaunchedEffect(query) {
        if (app.ocmobile.data.Search.words(query).sumOf { it.length } < 2) { hits = emptyList(); memHits = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(300)
        hits = app.ocmobile.data.Search.chats(query.trim())
        memHits = app.ocmobile.data.Search.memory(query.trim())
    }

    val needInput = (questions.map { it.sessionID } + perms.map { it.sessionID }).toSet()
    val all by Graph.chats.allSessions.collectAsState()
    val unseen by Graph.chats.doneUnseen.collectAsState()
    val base = if (filter == "archived") all.values.filter { it.parentID == null && it.time.archived != null && it.id !in linked }.sortedByDescending { it.time.updated } else sessions
    val projects = remember(query, sessions) {
        if (!Graph.prefs.searchProjects || query.isBlank()) emptyList()
        else knownProjects().map { it.first }.filter { app.ocmobile.data.Search.matches(it.substringAfterLast('/'), app.ocmobile.data.Search.words(query)) }
    }
    // every word of the query, in any order, in the title or the folder ("отчёт май" finds "Май: отчет по продажам")
    val words = remember(query) { app.ocmobile.data.Search.words(query) }
    val list = base.filter { s ->
        (words.isEmpty() || app.ocmobile.data.Search.matches(s.displayTitle + " " + s.directory.substringAfterLast('/'), words)) && when (filter) {
            "pinned" -> s.id in pinned
            "working" -> statuses[s.id] != null
            "input" -> s.id in needInput
            else -> true
        }
    }

    Box(Modifier.fillMaxSize().screenBackdrop("RecentsScreen1")) {
        Column(Modifier.fillMaxSize()) {
            TopBar(
                "Recents",
                left = { if (selecting) IconBtn(Ic.Back, { selecting = false; selected.clear() }) else app.ocmobile.ui.components.MenuBtn(onMenu) },
                right = {
                    if (selecting) IconBtn(Ic.Trash, { if (selected.isNotEmpty()) confirm = true }, tint = if (selected.isEmpty()) c.textDim else c.text)
                    else {
                        Box {
                            IconBtn(Ic.Sliders, { filterMenu = true })
                            if (filterMenu) app.ocmobile.ui.components.FloatMenu({ filterMenu = false },
                                listOf("all" to "All", "pinned" to "Pinned", "working" to "Working", "input" to "Needs input", "archived" to "Archived").map { (k, l) ->
                                    app.ocmobile.ui.components.FloatItem(l, selected = filter == k) { filter = k }
                                })
                        }
                        IconBtn(Ic.ListCheck, { selecting = true })
                    }
                },
            )
            // from the drawer: the search bar rises from the bottom to its place, the keyboard opens by itself
            val fromDrawer = remember { SearchHandoff.pending.also { SearchHandoff.pending = false } }
            val fly = remember { androidx.compose.animation.core.Animatable(if (fromDrawer) 1f else 0f) }
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) {
                if (fromDrawer) {
                    fly.animateTo(0f, androidx.compose.animation.core.spring(1f, 400f))
                    runCatching { focus.requestFocus() }
                }
            }
            val pill = Oc.look.id.kimiLike
            val barShape = if (pill) CircleShape else Oc.round(22.dp)
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                    .graphicsLayer { translationY = fly.value * size.height * 14f; alpha = 1f - fly.value * 0.3f }
                    .clip(barShape)
                    .then(if (pill) Modifier.background(c.surfaceHigh.copy(alpha = 0.7f)).border(1.dp, c.border, barShape) else Modifier.border(1.5.dp, c.border, barShape))
                    .padding(horizontal = 18.dp, vertical = if (pill) 15.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(Ic.Search, tint = c.textDim, size = 24.dp); Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Txt(if (Graph.prefs.searchProjects) "Search chats, projects and memory" else "Search chats and memory", size = 18.sp, color = c.textDim)
                    BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = c.text, fontSize = 18.sp), cursorBrush = SolidColor(c.text), modifier = Modifier.fillMaxWidth().focusRequester(focus))
                }
            }
            if (list.isEmpty() && hits.isEmpty() && memHits.isEmpty() && projects.isEmpty()) EmptyState(Ic.Code, if (query.isNotBlank()) "Nothing found" else "Nothing here", if (query.isNotBlank()) "No chat, project or memory has these words." else if (sessions.isEmpty()) "Start a session and it will show up here." else "No sessions match this filter.", Modifier.padding(top = 60.dp), mood = if (query.isNotBlank()) app.ocmobile.ui.components.MiniMood.Search else app.ocmobile.ui.components.MiniMood.Idle)
            LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 8.dp, bottom = 120.dp)) {
                items(list, key = { it.id }) { s -> Box(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = tween(Mo.MEDIUM, easing = Mo.Out), fadeOutSpec = tween(Mo.TAP, easing = Mo.Out))) {
                    var actions by remember { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth().tap(scale = 1f, onLongClick = { if (!selecting) actions = true }) { if (selecting) { if (s.id in selected) selected.remove(s.id) else selected.add(s.id) } else nav.openChat(s.id) }
                            .padding(horizontal = 20.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SessionActionsMenu(s, actions) { actions = false }
                        if (selecting) {
                            val on = s.id in selected
                            Box(Modifier.size(26.dp).clip(Oc.round(8.dp)).border(1.5.dp, if (on) c.link else c.border, Oc.round(8.dp)).background(if (on) c.link else androidx.compose.ui.graphics.Color.Transparent), contentAlignment = Alignment.Center) {
                                if (on) Ico(Ic.Check, tint = c.bg, size = 18.dp)
                            }
                            Spacer(Modifier.width(16.dp))
                        }
                        Ico(if (statuses[s.id] != null) Ic.Zap else if (app.ocmobile.data.ChatKind.of(s) == app.ocmobile.data.ChatKind.Code) Ic.Code else Ic.Chat, tint = if (statuses[s.id] != null) c.accent else c.textDim, size = 22.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            androidx.compose.material3.Text(marked(s.displayTitle, words, c.accent), color = c.text, fontSize = 19.sp, maxLines = 1, fontFamily = Oc.body)
                            Txt(ago(s.time.updated) + ", " + s.directory.substringAfterLast('/').ifBlank { "/" }, size = 15.sp, color = c.textDim, maxLines = 1)
                        }
                        if (s.id in needInput || s.id in unseen) Box(Modifier.size(10.dp).clip(CircleShape).background(if (s.id in needInput) c.link else c.text))
                    }
                }}
                if (projects.isNotEmpty()) {
                    item(key = "h-proj") { app.ocmobile.ui.components.SectionLabel("Projects") }
                    items(projects, key = { "pr$it" }) { d ->
                        Row(Modifier.fillMaxWidth().tap(scale = 1f) { Graph.prefs.currentDir = d; nav.root(Route.Home) }.padding(horizontal = 20.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Ico(Ic.Folder, tint = c.textDim, size = 22.dp); Spacer(Modifier.width(16.dp))
                            androidx.compose.material3.Text(marked(d.substringAfterLast('/').ifBlank { "/" }, words, c.accent), color = c.text, fontSize = 19.sp, maxLines = 1, fontFamily = Oc.body)
                        }
                    }
                }
                if (hits.isNotEmpty()) {
                    item(key = "h-msg") { app.ocmobile.ui.components.SectionLabel("In messages") }
                    items(hits.size, key = { "m$it" }) { i ->
                        val h = hits[i]
                        // opens the chat on the message itself, not at its end
                        Column(Modifier.fillMaxWidth().tap(scale = 1f) { app.ocmobile.data.Search.jump = h.sessionId to h.messageId; nav.openChat(h.sessionId) }.padding(horizontal = 20.dp, vertical = 11.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.Text(marked(h.title.ifBlank { app.ocmobile.data.I18n.t("Untitled") }, words, c.accent), Modifier.weight(1f, fill = false), color = c.textDim, fontSize = 14.sp, maxLines = 1, fontFamily = Oc.body)
                                Txt(", " + ago(h.time) + if (h.more > 0) ", " + app.ocmobile.data.I18n.t("%d more").replace("%d", h.more.toString()) else "", size = 14.sp, color = c.textDim, maxLines = 1)
                            }
                            Spacer(Modifier.padding(top = 2.dp))
                            androidx.compose.material3.Text(marked((if (h.user) app.ocmobile.data.I18n.t("You") + ": " else "") + h.snippet, words, c.accent), color = c.text, fontSize = 16.sp, maxLines = 3, lineHeight = 22.sp, fontFamily = Oc.body)
                        }
                    }
                }
                if (memHits.isNotEmpty()) {
                    item(key = "h-mem") { app.ocmobile.ui.components.SectionLabel("In memory") }
                    items(memHits.size, key = { "k$it" }) { i ->
                        val h = memHits[i]
                        Column(Modifier.fillMaxWidth().tap(scale = 1f) { nav.push(Route.Memory) }.padding(horizontal = 20.dp, vertical = 11.dp)) {
                            Txt(h.shelf, size = 14.sp, color = c.textDim, maxLines = 1)
                            androidx.compose.material3.Text(marked(h.line, words, c.accent), color = c.text, fontSize = 16.sp, maxLines = 3, lineHeight = 22.sp, fontFamily = Oc.body)
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp)) { Pill("New session", { nav.root(Route.Home) }, icon = Ic.Plus) }
    }
    if (confirm) {
        LaunchedEffect(Unit) { val ids = selected.toList(); confirm = false; selecting = false; selected.clear(); Graph.chats.deleteWithUndo(ids) }
    }
}

/**
 * The text with every word of the query marked, like a highlighter: a soft accent background under the
 * letters and the letters a little bolder, so you see at a glance why it was found. Matched folded
 * (case, ё as е), which keeps every char in its place, so the marks land on the original letters.
 */
private fun marked(text: String, words: List<String>, accent: androidx.compose.ui.graphics.Color) = androidx.compose.ui.text.buildAnnotatedString {
    append(text)
    if (words.sumOf { it.length } < 2) return@buildAnnotatedString
    val folded = app.ocmobile.data.Search.fold(text)
    val style = androidx.compose.ui.text.SpanStyle(background = accent.copy(alpha = 0.28f), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    for (w in words) {
        var at = 0
        while (true) {
            val i = folded.indexOf(w, at)
            if (i < 0) break
            addStyle(style, i, i + w.length)
            at = i + w.length
        }
    }
}
