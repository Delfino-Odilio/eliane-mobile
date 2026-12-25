package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.Mo

import app.ocmobile.ui.components.bottomBarPadding
import app.ocmobile.ui.components.tap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.api.arr
import app.ocmobile.api.long
import app.ocmobile.api.str
import app.ocmobile.data.ChatMessage
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.ComposerHost
import app.ocmobile.ui.components.DiffView
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.ImageViewer
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.OcSheet
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.PulsingLogo
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.rememberComposerState
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.lookBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.serialization.json.JsonObject

@Composable
fun ChatScreen(id: String, nav: Nav, onMenu: () -> Unit) {
    val c = Oc.c
    val ctx = LocalContext.current
    val hub = Graph.chats
    val scope = rememberCoroutineScope()
    val chat = remember(id) { hub.chat(id) }
    val sessions by hub.sessions.collectAsState()
    val statuses by hub.statuses.collectAsState()
    val retries by hub.retries.collectAsState()
    val limitNotices by hub.limitNotices.collectAsState()
    val perms by hub.permissions.collectAsState()
    val questions by hub.questions.collectAsState()
    val session = sessions.firstOrNull { it.id == id } ?: hub.session(id)
    val incognito = hub.isIncognito(id)
    val busy = statuses[id] == "busy" || statuses[id] == "retry"
    // a Mega search: the planet and the page cards while it searches, the planet behind the report after
    val megaRun = if (app.ocmobile.data.MegaSearch.isMega(id)) app.ocmobile.data.MegaSearch.run(id) else null
    val megaLive = megaRun?.phase.let { it == app.ocmobile.data.MegaSearch.Phase.Search || it == app.ocmobile.data.MegaSearch.Phase.Paused }
    var megaBand by remember { mutableStateOf(0.dp) }
    val state = rememberComposerState()
    val listState = rememberLazyListState()
    // the room under a just-sent message (see the list below): its item and size, for the follow loop
    val roomAt = remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    // an error card's "Change model" opens this chat's picker
    val pickReq = app.ocmobile.ui.components.UiRequests.pickModel
    val pickStart = remember(id) { pickReq }
    LaunchedEffect(pickReq) { if (pickReq > pickStart) state.showModel = true }
    // warm the chosen brain while the chat loads, not after the user hits send
    LaunchedEffect(id) { app.ocmobile.data.Hybrid.prewarm() }
    var viewer by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletedHere by remember(id) { mutableStateOf(false) }
    var showDeletedPopup by remember(id) { mutableStateOf(false) }
    // Deleted anywhere (drawer/recents/Evolução/server) counts, not only deleting
    // from this screen — that gap is why the popup sometimes never appeared.
    val hubDeleted by hub.deleted.collectAsState()
    val convList by app.ocmobile.data.Conversations.list.collectAsState()
    val linkedTrashed = convList.any { it.localSessionId == id && it.trashed } &&
        convList.none { it.localSessionId == id && !it.trashed }
    // No latch: Undo clears hub.deleted and the screen must unlock with it.
    val deletedChat = id in hubDeleted || linkedTrashed
    var showDiff by remember { mutableStateOf(false) }
    var showTimeline by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    var showGit by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }
    var chapterJump by remember { mutableStateOf<String?>(null) }
    var actionsFor by remember { mutableStateOf<ChatMessage?>(null) }
    var selectText by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<ChatMessage?>(null) }
    val pinned = Graph.prefs.pinnedSet()
    // a finished Mega search opens at its top: the planet, then the report rising over it as you scroll
    var stick by remember { mutableStateOf(!app.ocmobile.data.MegaSearch.isMega(id)) }
    // a finger on the list: the auto-follow waits, so a button doesn't slide away from under a tap
    var touching by remember { mutableStateOf(false) }
    var voice by remember { mutableStateOf(false) }
    var sendingNow by remember { mutableStateOf(false) }
    // the send in flight, so Stop can cancel an online/command turn too, not only the local session
    var sendJob by remember { mutableStateOf<Job?>(null) }
    // this chat's own model in the picker while it is open, the last picked one again after
    androidx.compose.runtime.DisposableEffect(id) {
        app.ocmobile.data.ChatModels.enter(id)
        onDispose { app.ocmobile.data.ChatModels.leave(id) }
    }
    // an older chat with nothing saved yet: its model is read from the replies once they load
    val loaded = chat.messages.isNotEmpty()
    LaunchedEffect(id, loaded) { if (loaded) app.ocmobile.data.ChatModels.enter(id) }
    // what you were typing stays with the chat (across leaving it and closing the app) until you send or erase it
    LaunchedEffect(id) {
        (Graph.chats.drafts.remove(id) ?: Graph.prefs.draft(id).takeIf { it.isNotEmpty() })?.let { state.text = it }
        snapshotFlow { state.text }.collectLatest { t ->
            kotlinx.coroutines.delay(300)
            if (!incognito && editing == null) Graph.prefs.setDraft(id, t)
        }
    }
    DisposableEffect(id) { onDispose { if (!incognito && editing == null) Graph.prefs.setDraft(id, state.text) } }

    LaunchedEffect(id) {
        if (chat.directory == null) chat.directory = hub.session(id)?.directory
        chat.load()
    }

    // An incognito session disappears when the screen closes.
    DisposableEffect(id) {
        hub.viewing = id; hub.seen(id)
        hub.viewers[id] = (hub.viewers[id] ?: 0) + 1
        onDispose {
            if (hub.viewing == id) hub.viewing = null
            hub.viewers[id] = ((hub.viewers[id] ?: 1) - 1).coerceAtLeast(0)
            if (hub.isIncognito(id)) hub.leaveIncognito(id)
        }
    }

    // "Sticking" to the bottom: drag the list and it unsticks; reach the end (yourself or with the button) and it sticks again.
    // "At the bottom" is near it, not exactly at it: while a reply grows, the end moves away under
    // the finger, and an exact check left the chat unstuck after you had scrolled all the way down.
    // But only on the way down: a small pull up from the bottom stays where you left it.
    val density = androidx.compose.ui.platform.LocalDensity.current
    fun nearEnd(): Boolean {
        val i = listState.layoutInfo
        val last = i.visibleItemsInfo.lastOrNull() ?: return true
        if (last.index < i.totalItemsCount - 1) return false
        return last.offset + last.size - (i.viewportEndOffset - i.afterContentPadding) < with(density) { 160.dp.toPx() }
    }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            when (it) {
                is androidx.compose.foundation.interaction.DragInteraction.Start -> stick = false
                is androidx.compose.foundation.interaction.DragInteraction.Stop, is androidx.compose.foundation.interaction.DragInteraction.Cancel ->
                    if (listState.lastScrolledForward && nearEnd()) stick = true
            }
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.canScrollForward }.collect { if (!it) stick = true }
    }
    // a fling that ends by the bottom sticks too
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { if (!it && !stick && listState.lastScrolledForward && nearEnd()) stick = true }
    }
    // While stuck, the bottom is caught up smoothly frame by frame, not with a jump on every incoming chunk.
    LaunchedEffect(listState) {
        var lastViewport = listState.layoutInfo.viewportEndOffset
        while (true) {
            snapshotFlow { stick && !touching && listState.canScrollForward }.first { it }
            androidx.compose.runtime.withFrameNanos { }
            val info = listState.layoutInfo
            // the keyboard is moving and the list got shorter: follow it in the same frame, not behind it
            val viewport = info.viewportEndOffset
            val resized = lastViewport != 0 && viewport != lastViewport
            lastViewport = viewport
            val seen = info.visibleItemsInfo.lastOrNull() ?: continue
            // room under a just-sent message: the reply grows into it, so hold that message at the top and don't
            // chase the end. The room is measured a frame late; chasing it moved the chat up and back on every line.
            info.visibleItemsInfo.firstOrNull { it.index == roomAt.intValue }?.let { top ->
                if (top.offset > 0) listState.scrollBy(if (resized) top.offset.toFloat() else maxOf(2f, top.offset * 0.4f).coerceAtMost(top.offset.toFloat()))
                continue
            }
            // a new message or two just came in below: glide down to them instead of jumping
            if (seen.index < info.totalItemsCount - 2 && seen.index >= info.totalItemsCount - 4) { runCatching { listState.animateScrollToItem(info.totalItemsCount - 1) }; continue }
            // the end is far away (opened an old chat, tapped "down"): go straight there
            if (seen.index < info.totalItemsCount - 2) { listState.scrollToItem(info.totalItemsCount - 1); continue }
            // the last chunk is still past the screen edge: catch up smoothly, not with a jump
            val gap = if (seen.index < info.totalItemsCount - 1) info.mainAxisItemSpacing + 1 else 0
            val rest = (seen.offset + seen.size + gap - (info.viewportEndOffset - info.afterContentPadding)).toFloat()
            if (rest > 0.5f) listState.scrollBy(if (resized) rest else maxOf(2f, rest * 0.4f))
        }
    }
    // first time the chat is shown: straight to the end, without scrolling through the whole history
    // opened from a search result: to that message instead (it lights up for a moment)
    val jumpTo = remember(id) { app.ocmobile.data.Search.jump?.takeIf { it.first == id }?.second.also { if (it != null) app.ocmobile.data.Search.jump = null } }
    var lit by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(chat.messages.isNotEmpty()) {
        if (chat.messages.isNotEmpty() && megaRun == null && jumpTo == null) listState.scrollToItem(chat.messages.size)
    }

    fun imageList(): List<String> = chat.messages.flatMap { m ->
        m.parts.flatMap { p ->
            buildList {
                if (isImagePart(p)) p.raw.str("url")?.let(::add)
                p.raw["state"]?.let { st -> (st as? JsonObject)?.arr("attachments")?.forEach { a ->
                    val o = a as? JsonObject; if (o?.str("mime")?.startsWith("image/") == true) o.str("url")?.let(::add)
                } }
            }
        }
    }

    // going back: the edit or undo waiting for "yes" after the warning of what is lost
    var rewindAsk by remember { mutableStateOf<Pair<ChatMessage, Boolean>?>(null) }
    // files of the message being edited that were taken off with their ×
    var dropped by remember { mutableStateOf(emptySet<String>()) }
    fun startEdit(m: ChatMessage) { editing = m; dropped = emptySet(); state.attachments.clear(); state.text = userText(m) }
    fun beginEdit(m: ChatMessage) {
        // the last message: nothing after it to lose, edit right away
        if (app.ocmobile.data.Rewind.warning(app.ocmobile.data.Rewind.risk(chat.messages.toList(), m.id), editing = true).isEmpty()) startEdit(m)
        else rewindAsk = m to true
    }
    fun retry(m: ChatMessage, effort: String? = null) {
        val parent = chat.messages.firstOrNull { it.id == m.info.parentID } ?: return
        scope.launch {
            // "with deeper thinking": this one answer goes at the model's deepest level, the chosen level stays
            val was = Graph.prefs.variant
            if (effort != null) Graph.prefs.variant = effort
            try { runCatching { hub.edit(ctx, id, parent, userText(parent), emptyList()) }.onFailure { hub.toasts.tryEmit(it.message ?: "Retry failed") } }
            finally { if (effort != null) Graph.prefs.variant = was }
        }
    }
    /** The model's deepest thinking level when it has one above the level in use, as in ChatGPT's "Use Thinking". */
    fun deeper(): String? {
        val have = Graph.catalog.model(Graph.prefs.providerId, Graph.prefs.modelId)?.variantNames.orEmpty()
        return listOf("max", "xhigh", "high").firstOrNull { it in have }?.takeIf { it != Graph.prefs.variant }
    }

    // links to environment files (/root/…) open as files, the rest as usual
    val sysUri = androidx.compose.ui.platform.LocalUriHandler.current
    val uris = remember(sysUri, id) {
        object : androidx.compose.ui.platform.UriHandler {
            override fun openUri(uri: String) {
                when {
                    uri.startsWith("/") && Graph.devices.isRemote -> app.ocmobile.ui.components.FileView.open(app.ocmobile.ui.components.ViewSrc.Remote(uri, hub.session(id)?.directory))
                    uri.startsWith("/") -> app.ocmobile.ui.components.OutFiles.host(uri)?.let { app.ocmobile.ui.components.FileView.open(app.ocmobile.ui.components.ViewSrc.Local(it)) } ?: hub.toasts.tryEmit("File not found: $uri")
                    // web pages open in the app's own browser, like in Claude
                    uri.startsWith("http://") || uri.startsWith("https://") -> nav.push(app.ocmobile.ui.Route.Preview(uri, null))
                    else -> runCatching { sysUri.openUri(uri) }
                }
            }
        }
    }
    val selBar = remember { app.ocmobile.ui.components.ChatTextToolbar() }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalUriHandler provides uris) {
    // the messages run under the top bar and the input, which float over them half see-through:
    // no edge the text stops at, and the padding keeps the first and last lines clear of both
    val dens = androidx.compose.ui.platform.LocalDensity.current
    var topPad by remember { mutableStateOf(0.dp) }
    // the input's height: it changes on every frame while the input opens and folds, so the list and the
    // "to the end" button read it while laying out, not while composing (that rebuilt the whole chat each frame)
    val bottomPadState = remember { mutableStateOf(0.dp) }
    var bottomPad by bottomPadState
    Box(Modifier.fillMaxSize().lookBackdrop().imePadding()) {
        Box(Modifier.fillMaxSize()) {
            val skeleton = chat.loading && chat.messages.isEmpty()
            // the shape of a conversation while it loads, fading out as the messages fade in
            androidx.compose.animation.AnimatedVisibility(skeleton, enter = androidx.compose.animation.fadeIn(tween(Mo.SMALL, easing = Mo.Out)), exit = androidx.compose.animation.fadeOut(tween(Mo.MEDIUM, easing = Mo.Out))) {
                // a short question on the right, a reply under it
                Column(Modifier.fillMaxSize().padding(top = topPad).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
                    Row { Spacer(Modifier.weight(0.4f)); app.ocmobile.ui.components.Skeleton(Modifier.weight(0.6f), lines = 1, height = 40.dp) }
                    app.ocmobile.ui.components.Skeleton(lines = 4)
                    Row { Spacer(Modifier.weight(0.5f)); app.ocmobile.ui.components.Skeleton(Modifier.weight(0.5f), lines = 1, height = 40.dp) }
                    app.ocmobile.ui.components.Skeleton(lines = 3)
                }
            }
            if (skeleton) Unit
            else if (megaLive) {
                app.ocmobile.ui.mega.MegaScene(id, chat, topPad, bottomPad)
            } else {
                if (megaRun != null) app.ocmobile.ui.mega.MegaBackdrop(id, chat, topPad, bottomPad) { megaBand = it }
                // one reply's steps arrive as separate messages: merge them into one turn. Rebuilt only when
                // messages come or go, not on every chunk of text (the text is read inside each item)
                val turns by remember(chat) {
                    androidx.compose.runtime.derivedStateOf {
                        ArrayList<List<ChatMessage>>().apply {
                            chat.messages.forEach { m ->
                                val prev = lastOrNull()
                                if (prev != null && !m.info.isUser && !prev.last().info.isUser) set(lastIndex, prev + m) else add(listOf(m))
                            }
                        }
                    }
                }
                LaunchedEffect(jumpTo, turns.size) {
                    if (jumpTo == null || lit == jumpTo + "/done") return@LaunchedEffect
                    val at = turns.indexOfFirst { t -> t.any { it.id == jumpTo } }
                    if (at < 0) {
                        // older than the 400 loaded, or not here yet: wait for the load, then the end as usual
                        if (chat.live) { lit = jumpTo + "/done"; listState.scrollToItem(chat.messages.size) }
                        return@LaunchedEffect
                    }
                    stick = false
                    listState.scrollToItem(at, -with(dens) { 96.dp.roundToPx() })
                    lit = jumpTo
                    kotlinx.coroutines.delay(1600)
                    lit = jumpTo + "/done"
                }
                // Like in Claude: a message sent here goes to the top of the screen with room below for the reply,
                // instead of sitting at the bottom with nowhere to scroll; the room shrinks as the reply fills it.
                // Only for a message sent since the chat opened (or just before, from Home), so old chats end as they did.
                val openedAt = remember { System.currentTimeMillis() }
                val roomFrom by remember(chat) {
                    androidx.compose.runtime.derivedStateOf {
                        val i = turns.indexOfLast { it.first().info.isUser }
                        if (i >= 0 && turns[i].first().info.time.created >= openedAt - 120_000) i else -1
                    }
                }
                val room by remember(listState) {
                    androidx.compose.runtime.derivedStateOf {
                        val from = roomFrom; val tail = turns.size
                        if (from < 0) 0 else {
                            val info = listState.layoutInfo
                            val seen = info.visibleItemsInfo.filter { it.index in from until tail }
                            // part of the turn is off screen: it already fills more than the screen
                            if (seen.size != tail - from) 0
                            else (info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding - seen.sumOf { it.size } - info.mainAxisItemSpacing * (tail - from)).coerceAtLeast(0)
                        }
                    }
                }
                androidx.compose.runtime.SideEffect { roomAt.intValue = if (room > 0) roomFrom else -1 }
                // the messages read at Kimi's size (measured off their chat: ~17.5 sp text, 29 dp lines),
                // a step above the rest of the app; the app's text size setting still scales it
                val dens = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalTextToolbar provides selBar,
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(dens.density, dens.fontScale * CHAT_TEXT),
                    app.ocmobile.ui.components.LocalChatText provides true,
                ) {
                LaunchedEffect(chapterJump) {
                    val target = chapterJump ?: return@LaunchedEffect
                    val at = turns.indexOfFirst { t -> t.any { it.id == target } }
                    if (at >= 0) { stick = false; listState.animateScrollToItem(at) }
                    chapterJump = null
                }
                LazyColumn(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            touching = e.changes.any { it.pressed }
                        }
                    }
                }, state = listState, verticalArrangement = Arrangement.spacedBy(when (Graph.prefs.chatDensity) { "compact" -> 8.dp; "roomy" -> 30.dp; else -> 18.dp }), contentPadding = remember(topPad, megaRun != null, megaBand) { LivePadding(topPad + 8.dp + (if (megaRun != null) megaBand else 0.dp)) { bottomPadState.value + 12.dp } }) {
                    items(turns, key = { it.first().key }) { turn ->
                        val m = turn.last()
                        val head = turn.first()
                        val open = { u: String -> val l = imageList(); viewer = l to l.indexOf(u).coerceAtLeast(0) }
                        // our own bubble already appeared as a draft (zzzz-local-…); the real one from the server replaces it without appearing twice
                        Appear(animate = chat.live && head.id !in chat.initialIds && !(m.info.isUser && !m.id.startsWith("zzzz-local")), modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                            val found by androidx.compose.animation.core.animateFloatAsState(if (lit != null && turn.any { it.id == lit }) 1f else 0f, tween(if (lit != null) 150 else 600), label = "found")
                            Column(if (found > 0f) Modifier.background(Oc.c.accent.copy(alpha = 0.12f * found), Oc.round(16.dp)) else Modifier) {
                            ChapterLine(id, head.id)
                            if (head !== m) ChapterLine(id, m.id)
                            if (m.info.isUser) {
                                UserBubble(m, open, onSelect = { selectText = userText(m) }, onEdit = { beginEdit(m) })
                                // sent while the agent works: the server hands it over at the next step, until then it says so
                                if (busy && m === chat.messages.lastOrNull { it.info.isUser } && chat.messages.none { it.info.parentID == m.id } &&
                                    chat.messages.any { !it.info.isUser && it.info.time.completed == null && it.info.time.created <= m.info.time.created })
                                    Txt("It reads this after the current step", Modifier.fillMaxWidth().padding(start = 16.dp, end = 22.dp, top = 6.dp), size = 13.sp, color = Oc.c.textDim, align = androidx.compose.ui.text.style.TextAlign.End)
                            } else AssistantBlock(
                                m, m === chat.messages.lastOrNull(), open, onLong = { actionsFor = m },
                                parts = if (turn.size == 1) m.parts else turn.flatMap { it.parts },
                                onRetry = if (m === chat.messages.lastOrNull() && !busy && m.info.time.completed != null) ({ retry(m) }) else null,
                            )
                            }
                        }
                    }
                    item(key = "tail") {
                        // "Thinking…" fades in and out: without it the chat tail jumped in height
                        // the room is a minimum outside the size animation: it gives way as the reply grows, without lagging behind it
                        Column(Modifier.fillMaxWidth().heightIn(min = with(dens) { room.toDp() }).animateContentSize(tween(Mo.SMALL, easing = Mo.Out)).padding(horizontal = 20.dp)) {
                            chat.loadError?.let { Txt(it, size = 14.sp, color = c.danger) }
                            // right after a reply ends the mascot reacts for a moment, by its eyes
                            val outcome = app.ocmobile.ui.components.MascotSignals.outcome
                            var reacting by remember { mutableStateOf(false) }
                            LaunchedEffect(outcome) { if (outcome != null && System.currentTimeMillis() - outcome.at < 1000) { reacting = true; kotlinx.coroutines.delay(1800); reacting = false } }
                            if (!busy && reacting && outcome != null && outcome.sessionId == id && Oc.look.id == "cloud") Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                app.ocmobile.ui.components.CloudOutcomeGlyph(outcome.ok, 32.dp)
                                Spacer(Modifier.width(10.dp))
                                Txt(if (outcome.ok) "Done" else "That didn't work", size = 15.sp, color = c.textDim)
                            }
                            if (sendingNow && !busy) app.ocmobile.ui.components.WaitingBubble(
                                if (app.ocmobile.data.Hybrid.chosenBrain() == "online") "Eliane está pensando no cérebro online… aguarde"
                                else "Eliane está pensando no cérebro local… aguarde"
                            )
                            if (busy) app.ocmobile.ui.components.ThinkingIndicator(
                                if (statuses[id] == "retry") app.ocmobile.ui.components.Work.Wait else workKind(chat.messages.lastOrNull()),
                                Modifier.padding(vertical = 4.dp),
                            )
                            // while the agent works you can go play with the mascot
                            if (busy && Oc.look.id == "cloud") Txt(
                                "Play with Eliane while you wait ›", size = 13.sp, color = c.textDim,
                                modifier = Modifier.clip(Oc.round(8.dp)).clickable { nav.push(app.ocmobile.ui.Route.Mascot) }.padding(vertical = 4.dp),
                            )
                            (limitNotices[id] ?: retries[id])?.let { info ->
                                RetryCard(info, nav,
                                    onFree = {
                                        scope.launch {
                                            val ok = runCatching { Graph.chats.continueWithFree(id, info.cappedProvider) }.getOrDefault(false)
                                            if (!ok) nav.push(app.ocmobile.ui.Route.Login)
                                        }
                                    },
                                    onOnline = {
                                        val lastText = chat.messages.lastOrNull { it.info.isUser }?.parts
                                            ?.filter { it.type == "text" && it.raw.str("synthetic") != "true" }
                                            ?.joinToString("\n") { it.text }.orEmpty()
                                        if (app.ocmobile.data.Hybrid.switchBrain("online")) {
                                            hub.dismissLimit(id)
                                            if (lastText.isNotBlank()) state.text = lastText
                                            hub.toasts.tryEmit("Cérebro online ligado — sua mensagem voltou para o campo, toque em enviar.")
                                        } else {
                                            if (lastText.isNotBlank()) state.text = lastText
                                            nav.push(app.ocmobile.ui.Route.OpenRouter)
                                        }
                                    },
                                    onStop = {
                                        hub.dismissLimit(id)
                                        scope.launch { runCatching { Graph.chats.stop(id) } }
                                    })
                            }
                            val stall = Graph.chats.stalled.collectAsState().value[id]
                            if (stall != null && !busy && !sendingNow) StallCard(stall, onAgain = {
                                Graph.chats.stalled.value = Graph.chats.stalled.value - id
                                stick = true
                                scope.launch {
                                    runCatching { Graph.chats.stop(id) }
                                    runCatching { hub.send(ctx, id, stall.text, stall.atts) }.onFailure { hub.toasts.tryEmit(it.message ?: "Não consegui reenviar") }
                                }
                            }, onFree = {
                                stick = true
                                scope.launch {
                                    val ok = runCatching { Graph.chats.continueWithFree(id, Graph.prefs.providerId) }.getOrDefault(false)
                                    if (!ok) nav.push(app.ocmobile.ui.Route.Login)
                                }
                            }, onOnline = {
                                if (app.ocmobile.data.Hybrid.switchBrain("online")) {
                                    Graph.chats.stalled.value = Graph.chats.stalled.value - id
                                    state.text = stall.text
                                    hub.toasts.tryEmit("Cérebro online ligado — sua mensagem voltou para o campo, toque em enviar.")
                                } else {
                                    state.text = stall.text
                                    nav.push(app.ocmobile.ui.Route.OpenRouter)
                                }
                            }, onHide = { Graph.chats.stalled.value = Graph.chats.stalled.value - id })
                        }
                    }
                }
                }
            }
            // "down": by the right edge so it doesn't cover the text, a 48 dp target around a 40 dp circle
            // only when there is something below: the empty room under a just-sent message is not "more chat"
            val endSeen by remember(listState) { androidx.compose.runtime.derivedStateOf {
                val info = listState.layoutInfo
                info.totalItemsCount == 0 || info.visibleItemsInfo.lastOrNull()?.index == info.totalItemsCount - 1
            } }
            androidx.compose.animation.AnimatedVisibility(
                !stick && !endSeen, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp).offset { androidx.compose.ui.unit.IntOffset(0, -(bottomPadState.value + 8.dp).roundToPx()) },
                enter = androidx.compose.animation.fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.scaleIn(tween(Mo.SMALL, easing = Mo.Out), initialScale = 0.8f),
                exit = androidx.compose.animation.fadeOut(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.scaleOut(tween(Mo.SMALL, easing = Mo.Out), targetScale = 0.8f),
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Scroll down") { stick = true; scope.launch { listState.animateScrollToItem(chat.messages.size) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(c.surfaceHigh).border(1.dp, c.border, CircleShape), contentAlignment = Alignment.Center) {
                        Ico(Ic.ChevronDown, size = 22.dp, contentDescription = app.ocmobile.data.I18n.t("Scroll down"))
                    }
                }
            }
        }
        // the top darkens the messages that go under it, fading out a little below the bar instead of a hard edge
        val shade = c.bg
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().onSizeChanged { topPad = with(dens) { it.height.toDp() } }
                .drawBehind {
                    // solid under the bar, so no message runs into the model's name; soft only below it
                    val h = size.height + 40.dp.toPx()
                    val bar = size.height / h
                    drawRect(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to shade, bar * 0.8f to shade.copy(alpha = 0.97f), bar to shade.copy(alpha = 0.85f), 1f to shade.copy(alpha = 0f), endY = h,
                        ),
                        size = androidx.compose.ui.geometry.Size(size.width, h),
                    )
                },
        ) {
            TopBar(
                title = null,
                left = { Row(verticalAlignment = Alignment.CenterVertically) { if (incognito) IconBtn(Ic.Close, { nav.pop() }) else app.ocmobile.ui.components.MenuBtn(onMenu); app.ocmobile.ui.components.TopModelPill(state, title = if (Oc.almost) hub.session(id)?.displayTitle?.takeIf { it.isNotBlank() } else null) } },
                right = {
                    // eliane: the ring and ⋯ share one pill, as ChatGPT groups its top right buttons
                    val joined = Oc.almost && !megaLive && !incognito
                    Row(
                        if (joined) Modifier.clip(CircleShape).background(c.surfaceHigh.copy(alpha = 0.7f)).border(1.dp, c.border, CircleShape) else Modifier,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                    if (megaLive) app.ocmobile.ui.mega.MegaPauseButton(id) else app.ocmobile.ui.components.UsageRing(chat, nav, bare = joined)
                    if (!incognito) {
                        // no title over the chat: rename, pin, memory, changes, fork, compact, archive and delete live here
                        Box {
                            if (joined) Box(Modifier.size(48.dp).clip(CircleShape).tap { menu = true }, contentAlignment = Alignment.Center) { Ico(Ic.More, size = 22.dp) }
                            // the same round button as the usage ring next to it, so the two sit as a pair
                            else if (Oc.look.id == "kimi" || Oc.look.id == "cloud") {
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier.size(48.dp).clip(CircleShape).background(c.surfaceHigh.copy(alpha = 0.7f)).border(1.dp, c.border, CircleShape).tap { menu = true },
                                    contentAlignment = Alignment.Center,
                                ) { Ico(Ic.More, size = 22.dp) }
                            } else IconBtn(Ic.More, { menu = true })
                            if (menu) ChatMenu(
                                onDismiss = { menu = false },
                                items = listOfNotNull(
                                    // asked for by people: a fresh chat in one tap, set apart at the top
                                    MenuItem("New chat", Ic.Plus, group = QUICK) { app.ocmobile.data.Conversations.handoff.value = ""; nav.root(app.ocmobile.ui.Route.Home) },
                                    MenuItem("Rename", Ic.Edit, group = QUICK) { rename = true },
                                    MenuItem(if (id in pinned) "Unpin" else "Pin", Ic.Pin, group = QUICK) { Graph.prefs.togglePin(id) },
                                    if (!Graph.prefs.memoryEnabled) null else Graph.prefs.memoryOn(id).let { on ->
                                        MenuItem(if (on) "Turn off memory here" else "Turn on memory here", Ic.Sparkle, group = MORE) {
                                            hub.setChatMemory(id, !on)
                                            hub.toasts.tryEmit(if (!on) "Memory is on in this chat" else "This chat won't read or save memory")
                                        }
                                    },
                                    if (Chapters.of(id).none { ch -> chat.messages.any { it.id == ch.messageId } }) null else MenuItem("Chapters", Ic.Menu) { showChapters = true },
                                    MenuItem(if (Graph.prefs.replyCards) "Replies without sections" else "Split replies into sections", Ic.Sections) { Graph.prefs.replyCards = !Graph.prefs.replyCards },
                                    MenuItem("Timeline", Ic.Clock, group = MORE) { showTimeline = true },
                                    if (Graph.devices.isRemote || chat.directory.isNullOrBlank()) null else MenuItem("Git", Ic.Branch) { showGit = true },
                                    MenuItem("Changes", Ic.Diff) { showDiff = true },
                                    MenuItem("Files", Ic.File) { showFiles = true },
                                    MenuItem("Fork", Ic.Branch, group = MORE) { scope.launch { runCatching { Graph.api.forkSession(id, chat.directory, null) }.getOrNull()?.let { nav.openChat(it.id) } } },
                                    MenuItem("Compact context", Ic.Scroll, group = MORE) { scope.launch { runCatching { Graph.api.summarize(id, chat.directory, Graph.prefs.providerId, Graph.prefs.modelId) } } },
                                    // asked for by people: save what matters now, before leaving the chat, not only when the agent decides to
                                    if (!Graph.prefs.memoryEnabled || !Graph.prefs.memoryOn(id)) null else MenuItem("Save to memory", Ic.Sparkle) {
                                        scope.launch { runCatching { hub.send(ctx, id, app.ocmobile.data.I18n.t("Update my memory from this conversation: save what is lasting and worth remembering about me and my projects, briefly. Don't save what is already there."), emptyList()) } }
                                    },
                                    if (Graph.devices.isRemote || !Graph.paths.localSupported) null else MenuItem("Restart server", Ic.Refresh, group = MORE) {
                                        scope.launch { Graph.runtime.stopServer(); kotlinx.coroutines.delay(1200); Graph.runtime.startServer() }
                                        hub.toasts.tryEmit("Restarting the server…")
                                    },
                                    MenuItem("Archive", Ic.Archive, group = MORE) { scope.launch { runCatching { Graph.api.archiveSession(id, chat.directory) }; nav.pop() } },
                                    MenuItem("Delete", Ic.Trash, danger = true) { confirmDelete = true },
                                ),
                            )
                        }
                    }
                    }
                },
            )
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { bottomPad = with(dens) { it.height.toDp() } }) {
            // the chat's own requests first, then its helpers' (they would wait unseen otherwise)
            val allS by hub.allSessions.collectAsState()
            val myPerm = perms.firstOrNull { it.sessionID == id } ?: perms.firstOrNull { p -> allS[p.sessionID]?.parentID == id }
            val myQuestion = questions.firstOrNull { it.sessionID == id }
            if (app.ocmobile.data.Rewind.undone[id] == true && editing == null) Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(Oc.round(18.dp)).background(c.surface).padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(Ic.Refresh, tint = c.textDim, size = 18.dp); Spacer(Modifier.width(10.dp))
                Txt("Undone. Your next message makes it final.", size = 14.sp, color = c.textDim, modifier = Modifier.weight(1f))
                app.ocmobile.ui.components.SmallButton("Restore", { scope.launch { runCatching { hub.restoreUndone(id) }.onFailure { hub.toasts.tryEmit(it.message ?: "Couldn't restore") } } })
            }
            editing?.let {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(Oc.round(18.dp)).background(c.surface).padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Ico(Ic.Edit, tint = c.textDim, size = 18.dp); Spacer(Modifier.width(10.dp))
                    Txt("Editing a message: the chat goes back to it", size = 14.sp, color = c.textDim, modifier = Modifier.weight(1f))
                    IconBtn(Ic.Close, { editing = null; state.clear() }, size = 40.dp, iconSize = 18.dp)
                }
                // the message's own files: they go again with the new text unless taken off here
                val files = it.parts.filter { p -> p.id !in dropped && (p.type == "file" || (p.type == "text" && app.ocmobile.data.Attachments.parseAttached(p.text) != null)) }
                if (files.isNotEmpty()) Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp).fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    files.forEach { p ->
                        val name = if (p.type == "file") p.raw.str("filename") ?: "file" else app.ocmobile.data.Attachments.parseAttached(p.text)?.first ?: "file"
                        Row(
                            Modifier.clip(Oc.pill).background(c.surface).padding(start = 12.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Ico(if (p.raw.str("mime")?.startsWith("image/") == true) Ic.Image else Ic.FileUp, tint = c.textDim, size = 15.dp)
                            Spacer(Modifier.width(6.dp))
                            Txt(name, Modifier.widthIn(max = 160.dp), size = 13.sp, maxLines = 1, raw = true)
                            IconBtn(Ic.Close, { dropped = dropped + p.id }, size = 34.dp, iconSize = 14.dp, contentDescription = app.ocmobile.data.I18n.t("Remove"))
                        }
                    }
                }
            }
            app.ocmobile.ui.components.InterruptedCard(id)
            if (myQuestion == null && myPerm == null) app.ocmobile.ui.components.PreviewChips(chat, id, nav)
            if (myQuestion == null && myPerm == null) app.ocmobile.ui.components.HelperClouds(id)
            // folder · branch of a code chat, a tap opens Git (Settings → Layout)
            val dir = chat.directory
            if (myQuestion == null && myPerm == null && Graph.prefs.composerChips && !dir.isNullOrBlank() && dir.trimEnd('/') != app.ocmobile.data.CHAT_DIR)
                ComposerChips(dir, git = !Graph.devices.isRemote) { showGit = true }
            // the agent's plan, right over the input while it works
            // the plan was written after the last message of yours: it is this reply's, done or not
            val fresh = chat.messages.takeLastWhile { !it.info.isUser }.any { m -> m.parts.any { it.type == "tool" && it.raw.str("tool") == "todowrite" } }
            if (myQuestion == null && myPerm == null) app.ocmobile.ui.components.ProgressCard(chat.todos, busy, id, fresh)
            if (myQuestion != null || myPerm != null) Box(Modifier.bottomBarPadding().padding(bottom = 8.dp)) {
                androidx.compose.animation.AnimatedContent(myQuestion?.id ?: myPerm?.id, label = "ask", transitionSpec = {
                    (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(Mo.SMALL, easing = Mo.Out)) { it / 4 }) togetherWith
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(Mo.TAP, easing = Mo.Out))
                }) { _ ->
                    if (myQuestion != null) QuestionPanel(myQuestion, chat.directory)
                    else if (myPerm != null && myPerm.permission == "task") app.ocmobile.ui.components.TaskPermissionPanel(myPerm, chat.directory)
                    else if (myPerm != null) Column {
                        if (myPerm.sessionID != id) Txt("${app.ocmobile.data.Team.display(allS[myPerm.sessionID]?.agent)} asks", Modifier.padding(start = 24.dp, bottom = 6.dp), size = 13.sp, color = Oc.c.accent)
                        PermissionPanel(myPerm, chat.directory)
                    }
                }
            } else Column(Modifier.bottomBarPadding()) {
                app.ocmobile.ui.components.BrainSwitchBar(nav)
                if (deletedChat) Txt("Chat excluído — você pode ler, mas para conversar crie outro chat.", Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp), size = 13.sp, color = c.textDim, raw = true)
                Txt("Dica: pergunte “qual ônibus tá perto de mim?” · /ajuda comandos · /provedor troca de cérebro", Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp), size = 12.sp, color = c.textDim, raw = true)
                ComposerHost(
                    state = state, nav = nav, busy = busy || sendingNow, sessionId = id,
                    placeholder = if (sendingNow) "Sending…" else if (editing != null) "Edit your message" else if (megaLive) "Add a hint while it searches" else if (busy) "Change something on the way" else if (Oc.look.id == "claude") "Reply or hold to talk" else "Reply to ${if (app.ocmobile.data.Persona.on) "Eliane" else "OpenCode"}…",
                    dashed = incognito, floating = true,
                    onSend = {
                      if (deletedChat) {
                        showDeletedPopup = true // rascunho fica; nada enviado, chat não ressuscita
                      } else {
                        val text = state.text.trim()
                        // Local common chat goes straight through the session (queue,
                        // permissions, code chats intact); Hybrid only for the online
                        // brain or an app command (natural bus included).
                        val onlinePath = editing == null && state.attachments.isEmpty() &&
                            (app.ocmobile.data.BrainCommands.isCommand(text) ||
                                app.ocmobile.data.Hybrid.chosenBrain() == "online")
                        if (onlinePath && sendingNow) {
                            // one online/command turn at a time: keep the draft, send nothing
                        } else {
                        val atts = state.attachments.toList()
                        val e = editing
                        val drop = dropped
                        state.clear(); stick = true; editing = null; sendingNow = true
                        sendJob = scope.launch {
                            var injected: app.ocmobile.data.ChatMessage? = null
                            try {
                                if (e != null) hub.edit(ctx, id, e, text, atts, drop)
                                else if (onlinePath) {
                                    // One brain at a time (see Hybrid): the chosen brain answers HERE,
                                    // in the current chat — no new screen, no race, no hand-off.
                                    val history = app.ocmobile.data.Hybrid.historyOf(chat)
                                    val beforeIds = chat.messages.mapTo(HashSet()) { it.id }
                                    // one brain at a time: local sends through the session (it adds the
                                    // user bubble itself); online/command replies get the bubble here
                                    if (app.ocmobile.data.BrainCommands.isCommand(text) || app.ocmobile.data.Hybrid.chosenBrain() == "online") chat.addLocalUser(text)
                                    val reply = app.ocmobile.data.Hybrid.ask(ctx, text, history, sessionId = id) { soFar, source ->
                                        if (source == app.ocmobile.data.Hybrid.onlineLabel) {
                                            val m = injected ?: app.ocmobile.data.Hybrid.injectAssistant(chat, soFar, source).also { injected = it }
                                            app.ocmobile.data.Hybrid.updateAssistant(m, soFar)
                                        }
                                    }
                                    if (reply.source == app.ocmobile.data.Hybrid.onlineLabel || app.ocmobile.data.BrainCommands.isCommand(text)) {
                                        // online won: block any local reply from this turn, keep only hers
                                        chat.messages.removeAll { it.id !in beforeIds && !it.info.isUser && it !== injected }
                                        val m = injected
                                        if (m == null) app.ocmobile.data.Hybrid.finishAssistant(
                                            app.ocmobile.data.Hybrid.injectAssistant(chat, reply.text, reply.source))
                                        else {
                                            app.ocmobile.data.Hybrid.updateAssistant(m, reply.text)
                                            app.ocmobile.data.Hybrid.finishAssistant(m)
                                        }
                                    } else {
                                        // local won: its reply is already in the chat; drop any online draft
                                        injected?.let { chat.messages.remove(it) }
                                    }
                                } else hub.send(ctx, id, text, atts)
                            } catch (ex: CancellationException) {
                                // Stop: the partial online reply goes, the user's bubble stays, no error toast
                                injected?.let { chat.messages.remove(it) }
                                throw ex
                            } catch (ex: Exception) {
                                // a failed partial reply is finished, so a reload treats it as a
                                // completed bubble (and dedupes it if its turn was stored)
                                injected?.let { app.ocmobile.data.Hybrid.finishAssistant(it) }
                                // the risk notice was declined: the text comes back to the input
                                if (ex is app.ocmobile.data.MegaSearch.Cancelled) { state.text = text; state.attachments.addAll(atts) }
                                else {
                                    // Error as a visible bubble, never only a toast that can be missed.
                                    if (onlinePath && injected == null) runCatching {
                                        app.ocmobile.data.Hybrid.finishAssistant(
                                            app.ocmobile.data.Hybrid.injectAssistant(chat, "⚠️ " + (ex.message ?: "Não consegui responder. Tente de novo."), ""))
                                    }
                                    hub.toasts.tryEmit(ex.message ?: "Send failed")
                                }
                            } finally {
                                sendingNow = false; sendJob = null
                            }
                        }
                        }
                      }
                    },
                    onStop = {
                        if (megaLive) app.ocmobile.data.MegaSearch.finish(id, "the user stopped it")
                        else {
                            // cancel the online/command turn in flight AND abort the local session
                            sendJob?.cancel()
                            scope.launch { runCatching { Graph.chats.stop(id) } }
                        }
                    },
                    onVoice = if (incognito) null else ({ if (deletedChat) showDeletedPopup = true else voice = true }),
                )
            }
        }
    }

    app.ocmobile.ui.components.SelectionBarHost(
        selBar,
        onReply = { t -> state.text = t.trim().lines().joinToString("\n") { "> $it" } + "\n\n" + state.text },
        onRead = { t -> Speaker.toggle(ctx, t) },
    )
    }

    viewer?.let { (urls, i) -> ImageViewer(urls, i) { viewer = null } }
    if (voice) VoiceMode(id) { voice = false }

    actionsFor?.let { m ->
        MessageActionsSheet(
            m, onDismiss = { actionsFor = null },
            onSelect = { selectText = messageText(m) },
            onEdit = if (m.info.isUser) ({ beginEdit(m) }) else null,
            onRetry = if (!m.info.isUser) ({ retry(m) }) else null,
            onRetryDeeper = if (!m.info.isUser && !busy) deeper()?.let { e -> { retry(m, e) } } else null,
            onUndo = if (!m.info.isUser && !Graph.devices.isRemote) ({ rewindAsk = m to false }) else null,
            // the copy keeps everything up to and including this message
            onFork = {
                val next = chat.messages.getOrNull(chat.messages.indexOf(m) + 1)?.id
                scope.launch { runCatching { Graph.api.forkSession(id, chat.directory, next) }.getOrNull()?.let { nav.openChat(it.id) } }
            },
            onDelete = { scope.launch { runCatching { Graph.api.deleteMessage(id, chat.directory, m.id) }.onSuccess { chat.messages.remove(m) } } },
            sessionId = id,
            onQuote = { t -> state.text = t.trim().lines().joinToString("\n") { "> $it" } + "\n\n" + state.text },
        )
    }
    selectText?.let { SelectTextSheet(it) { selectText = null } }
    rewindAsk?.let { (m, isEdit) ->
        val lines = remember(m.id) { app.ocmobile.data.Rewind.warning(app.ocmobile.data.Rewind.risk(chat.messages.toList(), m.id), isEdit) }
        app.ocmobile.ui.components.OcDialog(if (isEdit) "Edit an earlier message?" else "Undo from here?", { rewindAsk = null }, if (isEdit) "Edit" else "Undo", {
            rewindAsk = null
            if (isEdit) startEdit(m)
            else scope.launch { runCatching { hub.undoFrom(id, m) }.onFailure { hub.toasts.tryEmit(it.message ?: "Couldn't undo") } }
        }, danger = !isEdit) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt(if (isEdit) "The chat goes back to this message and the agent answers your new text." else "The chat goes back to before this reply.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                (lines.ifEmpty { listOf("Nothing after it is lost.") }).forEach { Txt("• $it", size = 15.sp, lineHeight = 21.sp) }
                if (!isEdit) Txt("Until you send the next message, Restore brings it all back.", size = 14.sp, color = c.textDim)
            }
        }
    }

    if (rename) {
        var t by remember { mutableStateOf(session?.title.orEmpty()) }
        OcDialog("Rename session", { rename = false }, "Save", {
            rename = false
            scope.launch { runCatching { Graph.api.renameSession(id, chat.directory, t) } }
        }) { OcTextField(t, { t = it }) }
    }
    // no "are you sure?": leave the chat, it disappears, and "Undo" at the bottom brings it back
    if (confirmDelete) LaunchedEffect(Unit) {
        confirmDelete = false
        deletedHere = true // fica na tela para ler; conversar de novo pede criar outro
        hub.deleteWithUndo(listOf(id))
    }
    if (showDeletedPopup) app.ocmobile.ui.components.DeletedChatDialog(
        onCreate = {
            showDeletedPopup = false
            app.ocmobile.data.Conversations.handoff.value = ""
            nav.root(app.ocmobile.ui.Route.Home)
        },
        onDismiss = { showDeletedPopup = false },
    )
    if (showDiff) DiffSheet(id, chat.directory) { showDiff = false }
    if (showTimeline) TimelineSheet(chat) { showTimeline = false }
    if (showGit) chat.directory?.let { GitSheet(it) { showGit = false } }
    if (showFiles) FilesSheet("Files in this chat", remember(chat.messages.size) { chat.messages.flatMap { changedFiles(it.parts) }.distinct() }, chat.directory) { showFiles = false }
    if (showChapters) app.ocmobile.ui.components.FloatMenu({ showChapters = false }, Chapters.of(id).filter { ch -> chat.messages.any { it.id == ch.messageId } }.map { ch ->
        app.ocmobile.ui.components.FloatItem(ch.title) { chapterJump = ch.messageId }
    }, "Chapters")
}

/** Soft appearance of a new message: opacity and a slide from below. */
@Composable
private fun Appear(animate: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    // with animations off a new message is simply there
    val motion = app.ocmobile.ui.theme.rememberMotionEnabled()
    val p = remember { Animatable(if (animate && motion) 0f else 1f) }
    LaunchedEffect(Unit) { if (animate && motion) p.animateTo(1f, tween(Mo.MEDIUM, easing = Mo.Out)) }
    // a sent message rises a little from the input and settles; alpha runs ahead so it never looks half there
    Box(modifier.graphicsLayer {
        val k = p.value
        alpha = (k * 1.6f).coerceAtMost(1f); translationY = (1f - k) * 16.dp.toPx()
        scaleX = 0.97f + 0.03f * k; scaleY = scaleX; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)
    }) { content() }
}

@Composable
private fun DiffSheet(id: String, directory: String?, onDismiss: () -> Unit) {
    val c = Oc.c
    var files by remember { mutableStateOf<List<JsonObject>?>(null) }
    LaunchedEffect(id) { files = runCatching { Graph.api.diff(id, directory).mapNotNull { it as? JsonObject } }.getOrDefault(emptyList()) }
    val scope = rememberCoroutineScope()
    val kept = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }   // file → keep | undone
    var confirm by remember { mutableStateOf<JsonObject?>(null) }
    OcSheet(onDismiss, "Changes", skipHalf = false) {
        val list = files
        if (list == null) Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { Spinner(28.dp) }
        else if (list.isEmpty()) Txt("No file changes in this session yet.", color = c.textDim, modifier = Modifier.padding(24.dp))
        else LazyColumn(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list) { f ->
                var open by remember { mutableStateOf(false) }
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Row(Modifier.fillMaxWidth().clip(Oc.round(16.dp)).background(c.surface).clickable { open = !open }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Ico(Ic.File, tint = c.textDim, size = 20.dp); Spacer(Modifier.width(10.dp))
                        Txt(f.str("file") ?: "", size = 15.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        Txt("+${f.long("additions") ?: 0}", size = 14.sp, color = c.ok); Spacer(Modifier.width(8.dp))
                        Txt("−${f.long("deletions") ?: 0}", size = 14.sp, color = c.danger)
                    }
                    if (open) f.str("patch")?.let { Box(Modifier.padding(top = 8.dp)) { DiffView(it) } }
                    // review: keep or revert (only for the server on the phone, the files are here)
                    val name = f.str("file") ?: ""
                    when (kept[name]) {
                        "keep" -> Txt("Kept", size = 13.sp, color = c.ok, modifier = Modifier.padding(top = 6.dp, start = 6.dp))
                        "undone" -> Txt("Undone, the file is back as it was", size = 13.sp, color = c.textDim, modifier = Modifier.padding(top = 6.dp, start = 6.dp))
                        else -> if (!Graph.devices.isRemote) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            app.ocmobile.ui.components.SmallButton("Keep", { kept[name] = "keep" }, filled = true)
                            app.ocmobile.ui.components.SmallButton("Undo", { confirm = f })
                        }
                    }
                }
            }
        }
    }
    confirm?.let { f ->
        val name = f.str("file") ?: ""
        OcDialog("Undo changes to ${name.substringAfterLast('/')}?", { confirm = null }, "Undo", {
            confirm = null
            scope.launch {
                app.ocmobile.data.Review.undo(directory, name, f.str("before"), f.str("patch"))
                    .onSuccess { kept[name] = "undone" }
                    .onFailure { Graph.chats.toasts.tryEmit(it.message ?: "Couldn't undo") }
            }
        }, danger = true) {
            Txt("The file goes back to how it was before the agent changed it in this chat. The agent won't know unless you tell it.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
        }
    }
}

/** The message went out but the agent never started on it. */
@Composable
private fun StallCard(s: app.ocmobile.data.ChatHub.Stall, onAgain: () -> Unit, onFree: () -> Unit = {}, onOnline: () -> Unit = {}, onHide: () -> Unit) {
    app.ocmobile.ui.components.Notice(
        Ic.Warning, "O OpenCode não respondeu",
        "Parei esse turno para não ficar pensando sem fim. Sua mensagem ficou preservada: tente de novo, troque para outro modelo grátis ou use o cérebro online.",
        app.ocmobile.ui.components.Tone.Wait, Modifier.padding(top = 12.dp),
        details = s.error,
        actions = {
            app.ocmobile.ui.components.NoticeButton("Tentar de novo", onAgain, primary = true)
            app.ocmobile.ui.components.NoticeButton("Opções gratuitas", onFree)
            app.ocmobile.ui.components.NoticeButton("Usar online", onOnline)
            app.ocmobile.ui.components.NoticeButton("Ocultar", onHide)
        },
    )
}

@Composable
private fun RetryCard(r: app.ocmobile.data.RetryInfo, nav: Nav, onFree: () -> Unit = {}, onOnline: () -> Unit = {}, onStop: () -> Unit) {
    val c = Oc.c
    val ctx = LocalContext.current
    val free = r.cappedProvider != null || app.ocmobile.data.Limits.isLimit(null, r.message)
    val vpn = free && app.ocmobile.runtime.Dns.onVpn(ctx)
    val dns = !free && Regex("EAI_AGAIN|ENOTFOUND|getaddrinfo").containsMatchIn(r.message) // i18n-ignore
    app.ocmobile.ui.components.Notice(
        if (free) Ic.Clock else Ic.Warning,
        if (free) "The free limit is used up" else if (dns) "No connection to the provider" else r.title ?: "The provider is not answering",
        if (free) "Parei o turno para não ficar trabalhando até a próxima tentativa. Sua mensagem ficou preservada: troque para outro modelo grátis e reenvie, use o cérebro online, ou pare aqui." +
            (if (vpn) " " + app.ocmobile.data.I18n.t("A VPN shares its address with other people, and the cap counts all of them. Add Eliane to your VPN's exceptions (split tunneling) and the free models go out from your own address while the VPN stays on.") else "")
        else if (dns) "The phone couldn't look up the provider's address. Check the internet, or turn off the VPN or Private DNS for a moment."
        else "OpenCode keeps trying by itself. Stop it to send your next message with another model.",
        app.ocmobile.ui.components.Tone.Wait, Modifier.padding(top = 12.dp),
        meta = if (free) null else r.nextAt?.let { at -> {
            var left by androidx.compose.runtime.remember(at) { androidx.compose.runtime.mutableLongStateOf(at - System.currentTimeMillis()) }
            androidx.compose.runtime.LaunchedEffect(at) { while (left > 0) { kotlinx.coroutines.delay(1000); left = at - System.currentTimeMillis() } }
            if (left > 0) {
                val m = left / 60000
                app.ocmobile.ui.components.NoticeMeta("Next attempt in " + (if (m >= 60) "${m / 60} h ${m % 60} min" else if (m >= 1) "$m min" else "${left / 1000} s"))
            }
        } },
        details = r.message,
        actions = {
            // the exceptions live in the VPN app; the phone's VPN page opens its settings with the gear
            if (vpn) app.ocmobile.ui.components.NoticeButton("VPN settings", { runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_VPN_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }, primary = true)
            if (free) {
                app.ocmobile.ui.components.NoticeButton("Opções gratuitas", onFree, primary = !vpn)
                app.ocmobile.ui.components.NoticeButton("Usar online", onOnline)
            }
            else app.ocmobile.ui.components.NoticeButton("Connect provider", { nav.push(app.ocmobile.ui.Route.Providers) }, primary = true)
            r.link?.let { l -> app.ocmobile.ui.components.NoticeButton(r.label?.replaceFirstChar { it.uppercase() } ?: "Open", { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(l)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }) }
            app.ocmobile.ui.components.NoticeButton(if (free) "Parar" else "Stop", onStop, danger = true)
        },
    )
}

/** What the agent is doing right now, from the last part of the last reply. */
private fun workKind(m: app.ocmobile.data.ChatMessage?): app.ocmobile.ui.components.Work {
    if (m == null || m.info.isUser) return app.ocmobile.ui.components.Work.Think
    val p = m.parts.lastOrNull() ?: return app.ocmobile.ui.components.Work.Think
    return when (p.type) {
        "reasoning" -> app.ocmobile.ui.components.Work.Think
        "text" -> app.ocmobile.ui.components.Work.Write
        "tool" -> when (p.raw.str("tool")) {
            "read" -> app.ocmobile.ui.components.Work.Read
            "edit", "write", "patch", "multiedit" -> app.ocmobile.ui.components.Work.Edit
            "bash" -> app.ocmobile.ui.components.Work.Run
            "grep", "glob", "list" -> app.ocmobile.ui.components.Work.Search
            "webfetch", "websearch" -> app.ocmobile.ui.components.Work.Web
            "todowrite", "todoread" -> app.ocmobile.ui.components.Work.Plan
            else -> app.ocmobile.ui.components.Work.Other
        }
        else -> app.ocmobile.ui.components.Work.Other
    }
}

/** How much bigger the chat's text is than the rest of the app: 18 sp × 0.88 (the default text size) × 1.1 ≈ Kimi's 17.4 sp. */
private const val CHAT_TEXT = 1.1f

private const val QUICK = 0
private const val MAIN = 1
private const val MORE = 2

private class MenuItem(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val danger: Boolean = false, val group: Int = MAIN, val act: () -> Unit)

/**
 * The chat's menu, kept short: three quick actions as small tiles on top, the everyday ones as a list,
 * the rest behind "More" that opens in place, and Delete apart at the bottom.
 */
@Composable
private fun ChatMenu(onDismiss: () -> Unit, items: List<MenuItem>) {
    val c = Oc.c
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    var more by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    val quick = items.filter { it.group == QUICK }
    val main = items.filter { it.group == MAIN && !it.danger }
    val rest = items.filter { it.group == MORE }
    val danger = items.filter { it.danger }
    androidx.compose.ui.window.Popup(
        alignment = Alignment.TopEnd,
        offset = with(dens) { androidx.compose.ui.unit.IntOffset(0, 56.dp.roundToPx()) },
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        androidx.compose.animation.AnimatedVisibility(
            shown,
            // as in ChatGPT: it grows out of the ⋯ button's corner in about 100 ms and settles with a hint of give
            enter = androidx.compose.animation.fadeIn(tween(80, easing = Mo.Out)) +
                androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(0.78f, 1100f), initialScale = 0.8f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)),
        ) {
            Column(
                Modifier.padding(end = 4.dp).width(256.dp).clip(shape).background(c.surface)
                    .border(1.dp, c.border, shape).heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(6.dp),
            ) {
                if (quick.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        quick.forEach { item ->
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.text.copy(alpha = 0.05f))
                                    .tap(scale = 0.96f) { onDismiss(); item.act() }.padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Ico(item.icon, tint = c.text, size = 20.dp)
                                Spacer(Modifier.height(5.dp))
                                // a long word ("Переименовать") gets a little smaller instead of cut with "…"
                                androidx.compose.foundation.text.BasicText(
                                    app.ocmobile.data.I18n.t(item.label), Modifier.padding(horizontal = 2.dp), maxLines = 1,
                                    style = androidx.compose.ui.text.TextStyle(color = c.textDim, fontSize = 12.sp, fontFamily = Oc.body),
                                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                main.forEach { MenuRow(it, onDismiss) }
                if (rest.isNotEmpty()) {
                    val turn by androidx.compose.animation.core.animateFloatAsState(if (more) 90f else 0f, tween(Mo.SMALL, easing = Mo.Out), label = "more")
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { more = !more }.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ico(Ic.More, tint = c.text, size = 19.dp)
                        Spacer(Modifier.width(14.dp))
                        Txt("More", Modifier.weight(1f), size = 15.sp, maxLines = 1)
                        Ico(Ic.ChevronRight, tint = c.textDim, size = 16.dp, modifier = Modifier.rotate(turn))
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        more,
                        enter = androidx.compose.animation.expandVertically(tween(Mo.SMALL, easing = Mo.Out)) + androidx.compose.animation.fadeIn(tween(Mo.SMALL)),
                        exit = androidx.compose.animation.shrinkVertically(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.fadeOut(tween(Mo.TAP)),
                    ) { Column(Modifier.padding(start = 10.dp)) { rest.forEach { MenuRow(it, onDismiss) } } }
                }
                if (danger.isNotEmpty()) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(c.border))
                    danger.forEach { MenuRow(it, onDismiss) }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, onDismiss: () -> Unit) {
    val col = if (item.danger) Oc.c.danger else Oc.c.text
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onDismiss(); item.act() }.padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(item.icon, tint = col, size = 19.dp)
        Spacer(Modifier.width(14.dp))
        Txt(item.label, size = 15.sp, color = col, maxLines = 1)
    }
}

/** Above the input in a code chat: the folder and, in a git repo, its branch. A tap opens the Git panel. */
@Composable
internal fun ComposerChips(dir: String, git: Boolean, onGit: () -> Unit) {
    val c = Oc.c
    val branch by androidx.compose.runtime.produceState<String?>(null, dir, git) {
        value = if (git) runCatching { app.ocmobile.data.Git.status(dir).takeIf { it.repo }?.branch }.getOrNull() else null
    }
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(Ic.Folder, dir.trimEnd('/').substringAfterLast('/').ifBlank { "/" }, Modifier.weight(1f, fill = false), onGit)
        branch?.let { Chip(Ic.Branch, it, Modifier.weight(1f, fill = false), onGit) }
    }
}

@Composable
private fun Chip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Oc.c
    Row(
        modifier.clip(Oc.pill).background(c.surface.copy(alpha = 0.9f)).border(1.dp, c.border, Oc.pill).tap(scale = 0.97f, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, tint = c.textDim, size = 15.dp); Spacer(Modifier.width(7.dp))
        Txt(text, size = 14.sp, maxLines = 1)
    }
}

/** Content padding whose bottom is read while the list lays out, so a moving input only moves the list. */
private class LivePadding(private val top: androidx.compose.ui.unit.Dp, private val bottom: () -> androidx.compose.ui.unit.Dp) : PaddingValues {
    override fun calculateTopPadding() = top
    override fun calculateBottomPadding() = bottom()
    override fun calculateLeftPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 0.dp
    override fun calculateRightPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 0.dp
}
