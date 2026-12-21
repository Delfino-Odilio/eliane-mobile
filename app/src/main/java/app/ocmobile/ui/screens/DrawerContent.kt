package app.ocmobile.ui.screens

import androidx.compose.animation.core.tween

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.togetherWith
import app.ocmobile.ui.theme.screenBackdrop
import app.ocmobile.ui.theme.kimiLike
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.ui.components.tap
import app.ocmobile.api.Session
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.Heading
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import coil3.compose.AsyncImage
import java.io.File

@Composable
fun DrawerContent(nav: Nav, shown: Boolean = true, close: () -> Unit) {
    if (Oc.almost) return AlmostDrawer(nav, shown, close)
    val c = Oc.c
    // a session linked to an Eliane conversation is shown once, as that conversation;
    // only unlinked OpenCode sessions appear in Pinned/Recents
    val elianeConvs by app.ocmobile.data.Conversations.list.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { app.ocmobile.data.Conversations.ensureLoaded() }
    val linked = app.ocmobile.data.Conversations.linkedSessionIds(elianeConvs)
    val sessions = Graph.chats.chatsOnly(Graph.chats.sessions.collectAsState().value).filter { it.id !in linked }
    val statuses by Graph.chats.statuses.collectAsState()
    val pinnedIds = Graph.prefs.pinnedSet()
    val pinned = if (Graph.prefs.drawerPinned) sessions.filter { it.id in pinnedIds } else emptyList()
    val prefs = Graph.prefs
    val showPinned = prefs.drawerPinned
    // "Show more" adds 20 at a time, for as long as the menu stays open
    var more by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(0) }
    val rest = sessions.count { !prefs.drawerPinned || it.id !in pinnedIds }
    val recent = sessions.filter { !showPinned || it.id !in pinnedIds }.let { l -> prefs.drawerRecent.toIntOrNull()?.let { l.take(it + more) } ?: l }
    fun go(r: Route) { close(); nav.root(r) }
    // Eliane conversations (text/voice, online/local) live beside the local sessions:
    // "New chat" opens a fresh empty one, tapping a saved one opens exactly that history
    fun newChat() { app.ocmobile.data.Conversations.handoff.value = ""; go(Route.Home) }
    fun openConv(id: String) { app.ocmobile.data.Conversations.handoff.value = id; go(Route.Home) }

    Box(Modifier.fillMaxSize().screenBackdrop("DrawerContent1")) {
        // the last row has to clear the bottom panel and the gesture bar
        val navBar = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val loaded = Graph.chats.loaded.collectAsState().value
        val cloudLook = Oc.look.id == "cloud"
        // a new grouping starts the list from the top, so its first heading isn't scrolled away
        androidx.compose.runtime.key(prefs.group()) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 112.dp + navBar)) {
            if (prefs.drawerHeader) item { DrawerHeader({ go(it) }, { newChat() }) }
            item {
                // the same sections in every look: a look changes how the app looks, never what it can do
                // the sections, in the order and with the ones picked in Settings → Side menu
                val navs = DrawerSections.shown().filter { it.key != "settings" || !Oc.look.id.kimiLike }.map { Triple(it.label, it.icon, it.route) }
                Column(Modifier.padding(top = 8.dp)) { navs.forEach { (l, ic, r) -> NavItem(l, ic) { go(r) } } }
                if (navs.isNotEmpty()) Box(Modifier.padding(horizontal = 20.dp, vertical = 14.dp).fillMaxWidth().height(1.dp).background(c.border))
            }
            if (elianeConvs.any { !it.archived }) {
                item { Txt("Conversas da Eliane", Modifier.padding(start = 24.dp, top = 14.dp, bottom = 6.dp), size = 16.sp, color = c.textDim, raw = true) }
                items(elianeConvs.filter { !it.archived }.take(30), key = { "c" + it.id }) { conv ->
                    Row(
                        Modifier.padding(horizontal = 10.dp).fillMaxWidth().clip(Oc.round(18.dp))
                            .tap(scale = 1f) { openConv(conv.id) }
                            .padding(horizontal = 14.dp, vertical = if (Graph.prefs.drawerCompact) 9.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ico(Ic.Chat, tint = c.textDim, size = 22.dp)
                        Spacer(Modifier.width(18.dp))
                        Txt(conv.title, Modifier.weight(1f), size = 18.sp, maxLines = 1, raw = true)
                    }
                }
            }
            if (pinned.isNotEmpty()) {
                item { Txt("Pinned", Modifier.padding(start = 24.dp, top = 6.dp, bottom = 6.dp), size = if (cloudLook) 13.sp else 16.sp, color = c.textDim) }
                items(pinned, key = { "p" + it.id }) {  Box(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = tween(Mo.MEDIUM, easing = Mo.Out), fadeOutSpec = tween(Mo.TAP, easing = Mo.Out))) {SessionRow(it, statuses[it.id], nav, close) }}
            }
            if (!loaded && recent.isEmpty() && pinned.isEmpty()) {
                item(key = "loading") { app.ocmobile.ui.components.Skeleton(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = null, fadeOutSpec = tween(Mo.TAP, easing = Mo.Out)).padding(horizontal = 24.dp, vertical = 14.dp), lines = 5, height = 18.dp) }
            } else if (prefs.group() != "none") {
                // by day, by state or by folder (Settings → Layout)
                val needIds = (Graph.chats.questions.value.map { it.sessionID } + Graph.chats.permissions.value.map { it.sessionID }).toSet()
                listGroups(recent, prefs.group(), statuses.keys, needIds, Graph.chats.doneUnseen.value).forEach { (label, list) ->
                    item(key = "h$label") { Txt(label, Modifier.padding(start = 24.dp, top = 14.dp, bottom = 6.dp), size = 13.sp, color = c.textDim) }
                    items(list, key = { "r" + it.id }) {  Box(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = tween(Mo.MEDIUM, easing = Mo.Out), fadeOutSpec = tween(Mo.TAP, easing = Mo.Out))) {SessionRow(it, statuses[it.id], nav, close) }}
                }
            } else {
                item { Txt(if (Oc.look.id.kimiLike) "Chat history" else "Recents", Modifier.padding(start = 24.dp, top = 14.dp, bottom = 6.dp), size = 16.sp, color = c.textDim) }
                items(recent, key = { "r" + it.id }) {  Box(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = tween(Mo.MEDIUM, easing = Mo.Out), fadeOutSpec = tween(Mo.TAP, easing = Mo.Out))) {SessionRow(it, statuses[it.id], nav, close) }}
            }
                // the list is cut (Settings → Side menu → Recent chats): the next ones open right here, like in Claude
                if (loaded && recent.size < rest) item {
                    Txt("Show more", Modifier.padding(horizontal = 10.dp).fillMaxWidth().clip(Oc.round(12.dp)).tap(scale = 1f) { more += 20 }.padding(horizontal = 14.dp, vertical = 15.dp), size = 16.sp, color = c.textDim)
                }
            if (loaded && recent.isEmpty() && pinned.isEmpty()) item { Txt("No sessions yet", Modifier.padding(start = 24.dp, top = 8.dp), size = 16.sp, color = c.textDim) }
        }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                // rows fade out under the panel instead of showing through it; the backing reaches below the gesture bar
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to c.bg.copy(alpha = 0f), 0.42f to c.bg, 1f to c.bg))
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 44.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (Oc.look.id.kimiLike) {
                // Kimi: history search at the bottom and a round settings button
                if (prefs.drawerSearch) Row(
                    Modifier.weight(1f).height(52.dp).clip(CircleShape).background(c.surfaceHigh.copy(alpha = 0.7f)).border(1.dp, c.border, CircleShape)
                        .tap(scale = 0.98f) { SearchHandoff.pending = true; go(Route.Recents) }.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Ico(Ic.Search, tint = c.textDim, size = 22.dp); Spacer(Modifier.width(12.dp)); Txt("Search", size = 17.sp, color = c.textDim) }
                if (prefs.drawerSearch) Spacer(Modifier.width(10.dp)) else Spacer(Modifier.weight(1f))
                if (Oc.look.id == "cloud") app.ocmobile.ui.components.KimiCircleBtn(Ic.Edit, { newChat() }, size = 52.dp)
                else app.ocmobile.ui.components.KimiCircleBtn(Ic.Sliders, { go(Route.Settings) }, size = 52.dp)
            } else if (Oc.look.id == "claude") {
                // as in Claude: settings, a search field and a white new chat button
                app.ocmobile.ui.components.ClaudeCircleBtn(Ic.Settings, { go(Route.Settings) }, c.text, "Settings")
                Spacer(Modifier.width(10.dp))
                Row(
                    Modifier.weight(1f).height(48.dp).clip(CircleShape).background(c.surfaceHigh)
                        .tap(scale = 0.98f) { SearchHandoff.pending = true; go(Route.Recents) }.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Txt("Search", size = 17.sp, color = c.textDim) }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(48.dp).clip(CircleShape).background(c.text).tap { newChat() }, contentAlignment = Alignment.Center) { Ico(Ic.Edit, tint = c.bg, size = 22.dp) }
            } else {
            Avatar(52.dp) { go(Route.Profile) }
            Spacer(Modifier.weight(1f))
            Pill("New chat", { newChat() }, icon = Ic.Plus)
            }
        }
    }
}

@Composable
fun Avatar(size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val c = Oc.c
    val path = Graph.prefs.avatarPath
    Box(Modifier.size(size).clip(CircleShape).background(c.surfaceHigh).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        if (path.isNotBlank() && File(path).exists()) AsyncImage(File(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Txt(Graph.prefs.userName.take(1).uppercase().ifBlank { "?" }, size = (size.value * 0.42f).sp, color = c.text)
    }
}

/** Drawer header: each look has its own. */
@Composable
private fun DrawerHeader(go: (Route) -> Unit, newChat: () -> Unit) {
    val c = Oc.c
    when (Oc.look.id) {
        // ChatGPT: a search bar at the top
        "chatgpt" -> Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp).fillMaxWidth().height(44.dp).clip(CircleShape).background(c.surfaceHigh)
                .tap(scale = 0.99f) { go(Route.Recents) }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { Ico(Ic.Search, tint = c.textDim, size = 20.dp); Spacer(Modifier.width(10.dp)); Txt("Search", size = 16.sp, color = c.textDim) }
        // Kimi: a plain heading without the mascot (the mascot is only on the empty screen and while thinking)
        // Kimi: avatar, name and a round new chat button
        "kimi", "cloud" -> Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(44.dp) { go(Route.Profile) }
            Spacer(Modifier.width(14.dp))
            Txt(Graph.prefs.userName.ifBlank { "OpenCode" }, Modifier.weight(1f), size = 19.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1)
            // eliane: settings at the top, new chat at the bottom by the search
            if (Oc.look.id == "cloud") app.ocmobile.ui.components.KimiCircleBtn(Ic.Sliders, { go(Route.Settings) }, size = 48.dp)
            else app.ocmobile.ui.components.KimiCircleBtn(Ic.Edit, { newChat() }, size = 48.dp)
        }
        // Alternative Claude: just the name in serif; search and settings live at the bottom
        "claude" -> Heading("Alternative Claude", Modifier.padding(start = 24.dp, end = 16.dp, top = 18.dp, bottom = 10.dp), size = 26.sp)
        else -> Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Heading("OpenCode", Modifier.weight(1f), size = 30.sp)
            IconBtn(Ic.Search, { go(Route.Recents) })
        }
    }
}

@Composable
private fun NavItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val c = Oc.c
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = if (Graph.prefs.drawerCompact) 10.dp else 15.dp), verticalAlignment = Alignment.CenterVertically) {
        when (Oc.look.id) {
            "kimi", "cloud" -> { Ico(icon, tint = c.text, size = 23.dp); Spacer(Modifier.width(20.dp)); Txt(label, size = 18.sp) }
            else -> { Ico(icon, tint = c.textDim, size = 26.dp); Spacer(Modifier.width(20.dp)); Txt(label, size = 18.sp, color = c.textDim) }
        }
    }
}

@Composable
private fun SessionRow(s: Session, status: String?, nav: Nav, close: () -> Unit) {
    var actions by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val c = Oc.c
    val current = (nav.current as? Route.Chat)?.id == s.id
    val needs = Graph.chats.questions.collectAsState().value.any { it.sessionID == s.id } || Graph.chats.permissions.collectAsState().value.any { it.sessionID == s.id }
    Row(
        Modifier.padding(horizontal = 10.dp).fillMaxWidth().clip(Oc.round(18.dp)).background(if (current || actions) c.surfaceHigh else androidx.compose.ui.graphics.Color.Transparent)
            .tap(scale = 1f, onLongClick = { actions = true }) { close(); nav.openChat(s.id) }.padding(horizontal = 14.dp, vertical = if (Graph.prefs.drawerCompact) 9.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SessionActionsMenu(s, actions) { actions = false }
        if (Oc.look.id == "cloud" && Graph.prefs.drawerChatIcons) {
            // eliane: icon by chat type
            Ico(
                when (app.ocmobile.data.ChatKind.of(s)) {
                    app.ocmobile.data.ChatKind.Code -> Ic.Code
                    app.ocmobile.data.ChatKind.Task -> Ic.ListCheck
                    app.ocmobile.data.ChatKind.Research -> Ic.Globe
                    app.ocmobile.data.ChatKind.Writing -> Ic.Edit
                    app.ocmobile.data.ChatKind.Talk -> Ic.Chat
                },
                tint = c.textDim, size = 20.dp,
            )
            Spacer(Modifier.width(16.dp))
        } else if (!Oc.look.id.kimiLike) {
            Ico(if (s.directory == app.ocmobile.data.CHAT_DIR) Ic.Chat else if (s.directory.isBlank()) Ic.Terminal else Ic.Code, tint = c.textDim, size = 22.dp)
            Spacer(Modifier.width(18.dp))
        }
        // a new chat gets its name a moment after the first reply: it fades in instead of jumping
        androidx.compose.animation.AnimatedContent(s.displayTitle, Modifier.weight(1f), label = "title", transitionSpec = {
            (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Mo.SCREEN, easing = Mo.Out)) + androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(Mo.SCREEN, easing = Mo.Out)) { it / 3 }) togetherWith
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(Mo.SMALL, easing = Mo.Out))
        }) { t -> Txt(t, size = 18.sp, maxLines = 1) }
        // how many helpers worked in this chat
        val all = Graph.chats.allSessions.collectAsState().value
        val helpers = androidx.compose.runtime.remember(all, s.id) { all.values.count { it.parentID == s.id } }
        if (helpers > 0 && Graph.prefs.drawerHelpers) {
            Spacer(Modifier.width(10.dp))
            Row(Modifier.clip(CircleShape).background(c.surfaceHigh).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Ico(Ic.Users, tint = c.textDim, size = 13.dp); Spacer(Modifier.width(4.dp))
                Txt("$helpers", size = 12.sp, color = c.textDim)
            }
        }
        val done = s.id in Graph.chats.doneUnseen.collectAsState().value
        if (Graph.prefs.drawerStatus && (needs || status != null || done)) {
            Spacer(Modifier.width(12.dp))
            if (needs) Box(Modifier.size(11.dp).clip(CircleShape).background(c.link))
            else app.ocmobile.ui.components.WorkDot(working = status != null && !done, size = 11.dp)
        }
    }
}

/** Chats split the way Settings → Layout says: by day, by state (needs you, working, done) or by folder. */
fun listGroups(list: List<Session>, mode: String, working: Set<String>, needs: Set<String>, unseen: Set<String>): List<Pair<String, List<Session>>> = when (mode) {
    "status" -> listOf(
        "Needs you" to list.filter { it.id in needs },
        "Working" to list.filter { it.id in working && it.id !in needs },
        "New replies" to list.filter { it.id in unseen && it.id !in working && it.id !in needs },
        "Other" to list.filter { it.id !in needs && it.id !in working && it.id !in unseen },
    ).filter { it.second.isNotEmpty() }
    "folder" -> list.groupBy { s ->
        val d = s.directory.trimEnd('/')
        if (d.isBlank() || d == app.ocmobile.data.CHAT_DIR) "Chats" else d.substringAfterLast('/')
    }.toList()
    else -> dayGroups(list)
}

/** Chats split into Today, Yesterday and Earlier by when they last changed; empty groups are left out. */
private fun dayGroups(list: List<Session>): List<Pair<String, List<Session>>> {
    val cal = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }
    val today = cal.timeInMillis
    val yesterday = today - 24 * 3600_000L
    fun at(s: Session) = s.time.updated.takeIf { it > 0 } ?: s.time.created
    return listOf(
        "Today" to list.filter { at(it) >= today },
        "Yesterday" to list.filter { at(it) in yesterday until today },
        "Earlier" to list.filter { at(it) < yesterday },
    ).filter { it.second.isNotEmpty() }
}

/** Search opened from the drawer: in Recents the search bar "flies" up from where it was. */
object SearchHandoff { @Volatile var pending = false }
