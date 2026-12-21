package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.api.Session
import app.ocmobile.data.ChatKind
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.CloudMark
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.WorkDot
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.rememberMotionEnabled

/**
 * The side menu in Eliane's new design: the Eliane mark on top, sections as plain lines, a hairline,
 * then the chats; search and a new chat button sit at the bottom. When the menu opens, its rows rise
 * into place one after another (20 ms apart, 150 ms each).
 */
@Composable
fun AlmostDrawer(nav: Nav, shown: Boolean, close: () -> Unit) {
    val c = Oc.c
    val prefs = Graph.prefs
    val elianeConvs by app.ocmobile.data.Conversations.list.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { app.ocmobile.data.Conversations.ensureLoaded() }
    val linked = app.ocmobile.data.Conversations.linkedSessionIds(elianeConvs)
    val sessions = Graph.chats.chatsOnly(Graph.chats.sessions.collectAsState().value).filter { it.id !in linked }
    val statuses by Graph.chats.statuses.collectAsState()
    val loaded = Graph.chats.loaded.collectAsState().value
    val pinnedIds = prefs.pinnedSet()
    val pinned = if (prefs.drawerPinned) sessions.filter { it.id in pinnedIds } else emptyList()
    // "Show more" adds 20 at a time, for as long as the menu stays open
    var more by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    var pinOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    val rest = sessions.count { !prefs.drawerPinned || it.id !in pinnedIds }
    val recent = sessions.filter { !prefs.drawerPinned || it.id !in pinnedIds }.let { l -> prefs.drawerRecent.toIntOrNull()?.let { l.take(it + more) } ?: l }
    fun go(r: Route) { nav.root(r); closeAfterSwap(close) }
    fun newChat() { app.ocmobile.data.Conversations.handoff.value = ""; go(Route.Home) }
    fun openConv(id: String) { app.ocmobile.data.Conversations.handoff.value = id; go(Route.Home) }
    val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // settings live in the header, so the list doesn't repeat them
    val sections = DrawerSections.shown().filter { it.key != "settings" }
    // the order rows rise in: header, sections, the line, then headings and chats
    val first = if (prefs.drawerHeader) 1 else 0
    val after = first + sections.size + 1

    Box(Modifier.fillMaxSize().background(c.bg)) {
        androidx.compose.runtime.key(prefs.group()) {
            LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 116.dp + navBar)) {
                if (prefs.drawerHeader) item {
                    // just the name on top, as in Claude: settings moved down to the thumb, next to search
                    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 22.dp, bottom = 18.dp).rise(0, shown), verticalAlignment = Alignment.CenterVertically) {
                        CloudMark(32.sp, Modifier.weight(1f))
                    }
                }
                item {
                    Box(Modifier.padding(top = 4.dp)) {
                        androidx.compose.foundation.layout.Column {
                            sections.forEachIndexed { k, s -> Line(s.label, s.icon, Modifier.rise(first + k, shown)) { go(s.route) } }
                        }
                    }
                    if (sections.isNotEmpty()) Spacer(Modifier.height(10.dp))
                }
                if (elianeConvs.any { !it.archived }) {
                    item { Label("Conversas da Eliane", Modifier.rise(after, shown)) }
                    itemsIndexed(elianeConvs.filter { !it.archived }.take(30), key = { _, it -> "c" + it.id }) { k, conv ->
                        Row(
                            Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .tap(scale = 1f) { openConv(conv.id) }
                                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp).rise(after + 1 + k, shown),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt(conv.title, Modifier.weight(1f), size = 17.sp, maxLines = 1, raw = true)
                        }
                    }
                }
                if (pinned.isNotEmpty()) {
                    // folds away with its arrow, as in Claude
                    item {
                        val turn by animateFloatAsState(if (pinOpen) 0f else -90f, tween(Mo.SMALL, easing = Mo.Out), label = "pinTurn")
                        Row(
                            Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).tap(scale = 1f) { pinOpen = !pinOpen }
                                .padding(start = 12.dp, end = 12.dp).rise(after, shown),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt("Pinned", Modifier.weight(1f).padding(top = 18.dp, bottom = 8.dp), size = 14.sp, color = c.textDim, weight = FontWeight.Medium)
                            Ico(Ic.ChevronDown, Modifier.padding(top = 10.dp).graphicsLayer { rotationZ = turn }, tint = c.textDim, size = 18.dp)
                        }
                    }
                    if (pinOpen) itemsIndexed(pinned, key = { _, it -> "p" + it.id }) { k, it -> Box(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = tween(Mo.MEDIUM, easing = Mo.Out), fadeOutSpec = tween(Mo.TAP, easing = Mo.Out))) { ChatLine(it, statuses[it.id], nav, close, Modifier.rise(after + 1 + k, shown), pinnedRow = true) }}
                }
                if (!loaded && recent.isEmpty() && pinned.isEmpty()) {
                    item(key = "loading") { app.ocmobile.ui.components.Skeleton(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = null, fadeOutSpec = tween(Mo.TAP, easing = Mo.Out)).padding(horizontal = 24.dp, vertical = 14.dp), lines = 5, height = 16.dp) }
                } else if (prefs.group() != "none") {
                    val needIds = (Graph.chats.questions.value.map { it.sessionID } + Graph.chats.permissions.value.map { it.sessionID }).toSet()
                    listGroups(recent, prefs.group(), statuses.keys, needIds, Graph.chats.doneUnseen.value).forEach { (label, list) ->
                        item(key = "h$label") { Label(label, Modifier.rise(after, shown)) }
                        itemsIndexed(list, key = { _, it -> "r" + it.id }) { k, it -> Box(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = tween(Mo.MEDIUM, easing = Mo.Out), fadeOutSpec = tween(Mo.TAP, easing = Mo.Out))) { ChatLine(it, statuses[it.id], nav, close, Modifier.rise(after + 1 + k, shown)) }}
                    }
                } else {
                    item { Label("Chats", Modifier.rise(after, shown)) }
                    itemsIndexed(recent, key = { _, it -> "r" + it.id }) { k, it -> Box(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = tween(Mo.MEDIUM, easing = Mo.Out), fadeOutSpec = tween(Mo.TAP, easing = Mo.Out))) { ChatLine(it, statuses[it.id], nav, close, Modifier.rise(after + 1 + k, shown)) }}
                }
                // the list is cut (Settings → Side menu → Recent chats): the next ones open right here, like in Claude
                if (loaded && recent.size < rest) item {
                    Txt("Show more", Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(Oc.round(12.dp)).tap(scale = 1f) { more += 20 }.padding(horizontal = 14.dp, vertical = 15.dp), size = 16.sp, color = c.textDim)
                }
                if (loaded && recent.isEmpty() && pinned.isEmpty()) item { Txt("No chats yet", Modifier.padding(start = 24.dp, top = 6.dp), size = 15.sp, color = c.textDim) }
            }
        }

        // search and a new chat: the list fades out under them on a flat gradient of the page color
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(0f to c.bg.copy(alpha = 0f), 0.42f to c.bg, 1f to c.bg))
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // as in ChatGPT: a new chat on the left under the thumb, search and settings together on the right
            Row(
                Modifier.height(56.dp).clip(CircleShape).background(c.text).tap { newChat() }.padding(start = 18.dp, end = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(Ic.Edit, tint = c.bg, size = 21.dp)
                Spacer(Modifier.width(10.dp))
                Txt("New chat", size = 17.sp, color = c.bg, weight = FontWeight.Medium, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.height(56.dp).clip(CircleShape).background(c.surface), verticalAlignment = Alignment.CenterVertically) {
                if (prefs.drawerSearch) Box(Modifier.size(56.dp).clip(CircleShape).tap { SearchHandoff.pending = true; go(Route.Recents) }, contentAlignment = Alignment.Center) {
                    Ico(Ic.Search, tint = c.text, size = 23.dp, contentDescription = app.ocmobile.data.I18n.t("Search"))
                }
                Box(Modifier.size(56.dp).clip(CircleShape).tap { go(Route.Settings) }, contentAlignment = Alignment.Center) {
                    Ico(Ic.Settings, tint = c.text, size = 23.dp, contentDescription = app.ocmobile.data.I18n.t("Settings"))
                }
            }
        }
    }
}

/**
 * The new screen is built under the menu first and the menu slides away after two frames, as in Claude: closing
 * first and building the screen during the slide cost the slide its frames, and the home screen flashed between.
 */
private fun closeAfterSwap(close: () -> Unit) {
    // the system's frame clock, not the row's: the row that was tapped may leave the list before the frames pass
    val ch = android.view.Choreographer.getInstance()
    ch.postFrameCallback { ch.postFrameCallback { close() } }
}

/** A row rises 8 dp into place and fades in when the menu opens; the first eight go one after another. */
private fun Modifier.rise(index: Int, shown: Boolean): Modifier = composed {
    if (!rememberMotionEnabled()) return@composed this
    val p by animateFloatAsState(
        if (shown) 1f else 0f,
        if (shown) tween(150, delayMillis = 20 * index.coerceAtMost(8), easing = FastOutSlowInEasing) else tween(0),
        label = "rise",
    )
    val dy = with(LocalDensity.current) { 8.dp.toPx() }
    graphicsLayer { alpha = p; translationY = (1f - p) * dy }
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) =
    Txt(text, modifier.padding(start = 24.dp, top = 18.dp, bottom = 8.dp), size = 14.sp, color = Oc.c.textDim, weight = FontWeight.Medium)

/** A section of the menu: a line icon and the name. */
@Composable
private fun Line(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Oc.c
    Row(
        modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).tap(scale = 0.98f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = if (Graph.prefs.drawerCompact) 9.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // large, as in ChatGPT: the places of the app read as headings over the list of chats
        Ico(icon, tint = c.text, size = 26.dp)
        Spacer(Modifier.width(18.dp))
        Txt(label, Modifier.weight(1f), size = 23.sp, weight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun ChatLine(s: Session, status: String?, nav: Nav, close: () -> Unit, modifier: Modifier = Modifier, pinnedRow: Boolean = false) {
    val c = Oc.c
    var actions by remember { mutableStateOf(false) }
    val current = (nav.current as? Route.Chat)?.id == s.id
    val needs = Graph.chats.questions.collectAsState().value.any { it.sessionID == s.id } || Graph.chats.permissions.collectAsState().value.any { it.sessionID == s.id }
    Row(
        modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (current || actions) c.surfaceHigh else Color.Transparent)
            .tap(scale = 1f, onLongClick = { actions = true }) { nav.openChatInstant(s.id); closeAfterSwap(close) }
            .padding(horizontal = 12.dp, vertical = if (Graph.prefs.drawerCompact) 11.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        SessionActionsMenu(s, actions) { actions = false }
        if (Graph.prefs.drawerChatIcons && pinnedRow) {
            Ico(
                when (ChatKind.of(s)) {
                    ChatKind.Code -> Ic.Code
                    ChatKind.Task -> Ic.ListCheck
                    ChatKind.Research -> Ic.Globe
                    ChatKind.Writing -> Ic.Edit
                    ChatKind.Talk -> Ic.Chat
                },
                tint = c.textDim, size = 20.dp,
            )
            Spacer(Modifier.width(14.dp))
        }
        Txt(s.displayTitle, Modifier.weight(1f), size = 17.sp, maxLines = 1, raw = true)
        val all = Graph.chats.allSessions.collectAsState().value
        val helpers = remember(all, s.id) { all.values.count { it.parentID == s.id } }
        if (helpers > 0 && Graph.prefs.drawerHelpers) {
            Spacer(Modifier.width(10.dp))
            Row(Modifier.clip(CircleShape).border(1.dp, c.border, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Ico(Ic.Users, tint = c.textDim, size = 12.dp); Spacer(Modifier.width(4.dp))
                Txt("$helpers", size = 12.sp, color = c.textDim)
            }
        }
        val done = s.id in Graph.chats.doneUnseen.collectAsState().value
        if (Graph.prefs.drawerStatus && (needs || status != null || done)) {
            Spacer(Modifier.width(12.dp))
            if (needs) Box(Modifier.size(9.dp).clip(CircleShape).background(c.text))
            else WorkDot(working = status != null && !done, size = 9.dp)
        }
    }
}
