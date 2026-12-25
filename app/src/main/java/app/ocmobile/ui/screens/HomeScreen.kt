package app.ocmobile.ui.screens

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import app.ocmobile.ui.theme.Mo

import app.ocmobile.ui.components.bottomBarPadding
import app.ocmobile.ui.theme.kimiLike
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import app.ocmobile.data.CHAT_DIR
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.ComposerHost
import app.ocmobile.ui.components.Heading
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.Logo
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.rememberComposerState
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.lookBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * The home screen's top bar: the menu and the model pill on the left, usage and the anonymous chat on the right.
 * The pill takes what the buttons leave and ends with "…" on a narrow phone.
 */
@Composable
internal fun HomeTopBar(state: app.ocmobile.ui.components.ComposerState, nav: Nav, ghost: Boolean, onMenu: () -> Unit, onGhost: () -> Unit) {
    val c = Oc.c
    TopBar(
        left = { Row(verticalAlignment = Alignment.CenterVertically) { app.ocmobile.ui.components.MenuBtn(onMenu); app.ocmobile.ui.components.TopModelPill(state) } },
        right = {
            app.ocmobile.ui.components.BrainTopButton(nav)
            app.ocmobile.ui.components.UsageRing(null, nav)
            if (Oc.look.id == "cloud") app.ocmobile.ui.components.GhostCloudButton(ghost, onGhost)
            else IconBtn(Ic.Ghost, onGhost, tint = if (ghost) c.text else c.textDim)
        },
    )
}

@Composable
fun HomeScreen(nav: Nav, onMenu: () -> Unit, code: Boolean = false) {
    val c = Oc.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberComposerState()
    var sending by remember { mutableStateOf(false) }
    // the online/command turn in flight, so Stop can cancel it
    var sendJob by remember { mutableStateOf<Job?>(null) }
    var voiceHome by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var ghost by remember { mutableStateOf(false) }
    // coming back to home it's already there: no fading in again (that read as a dark blink after back)
    val settled = app.ocmobile.ui.components.LocalSettled.current
    var shown by remember { mutableStateOf(settled) }
    androidx.compose.runtime.LaunchedEffect(Unit) { shown = true; app.ocmobile.data.Hybrid.prewarm() }
    val activeDevice by Graph.devices.activeId.collectAsState()
    val connected by Graph.events.connected.collectAsState()
    var dirRev by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(activeDevice, connected) {
        if (activeDevice.isNotEmpty() && connected && Graph.prefs.currentDir.isBlank()) {
            runCatching { Graph.api.serverDirectory() }.getOrNull()?.let { Graph.prefs.currentDir = it; dirRev++ }
        }
    }
    val dirName = remember(dirRev, picker) { Graph.prefs.currentDir.trimEnd('/').substringAfterLast('/').ifBlank { "/" } }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()

    // send animation: the text from the input "flies" to the bubble's place in the chat, the rest fades
    var flightText by remember { mutableStateOf<String?>(null) }
    // Unified Eliane chat on this very screen, ChatGPT-style: the app always opens on a
    // NEW empty chat; each conversation has its own id/history saved separately and old
    // ones are only opened from the history, never automatically. Each entry is
    // (role, content, brain label); persisted with its origin in its own conversation.
    val unified = remember { mutableStateListOf<Triple<String, String, String>>() }
    var activeConvId by remember { mutableStateOf<String?>(null) }
    var activeLocalSession by remember { mutableStateOf<String?>(null) }
    var deletedChat by remember { mutableStateOf(false) }
    var showDeletedPopup by remember { mutableStateOf(false) }
    var unifiedStreaming by remember { mutableStateOf("") }
    var unifiedSource by remember { mutableStateOf("") }
    fun newChat() {
        activeConvId = null; activeLocalSession = null; deletedChat = false; showDeletedPopup = false
        unified.clear(); unifiedStreaming = ""; unifiedSource = ""
        state.clear()
    }
    fun openConversation(id: String) {
        val conv = app.ocmobile.data.Conversations.get(id) ?: return
        activeConvId = conv.id; activeLocalSession = conv.localSessionId; deletedChat = conv.trashed
        unified.clear()
        conv.turns.forEach { unified.add(Triple(it.role, it.content, it.source)) }
        unifiedStreaming = ""; unifiedSource = ""
    }
    // the drawer asks for a new chat ("") or a saved conversation by id
    androidx.compose.runtime.LaunchedEffect(Unit) {
        app.ocmobile.data.Conversations.ensureLoaded()
        app.ocmobile.data.Conversations.handoff.collect { id ->
            if (id != null) {
                if (id.isBlank()) newChat() else openConversation(id)
                app.ocmobile.data.Conversations.handoff.value = null
            }
        }
    }
    val convList by app.ocmobile.data.Conversations.list.collectAsState()
    val hubDeleted by Graph.chats.deleted.collectAsState()
    androidx.compose.runtime.LaunchedEffect(convList, activeConvId, activeLocalSession, hubDeleted) {
        val id = activeConvId
        deletedChat = (id != null && convList.firstOrNull { it.id == id }?.trashed == true) ||
            (activeLocalSession != null && activeLocalSession in hubDeleted)
    }
    var composerRect by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }

    // "Share → Ask OpenCode": text and files go straight into the input
    // only the screen that's visible now takes it: "Share" may open a second instance on top of the old one
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(life) {
        life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { app.ocmobile.data.ShareInbox.pending.collect { sh ->
            if (sh == null) return@collect
            state.text = if (state.text.isBlank()) sh.text else state.text.trimEnd() + "\n" + sh.text
            sh.uris.forEach { u -> state.attachments.add(app.ocmobile.data.Attachments.describe(ctx, u)) }
            app.ocmobile.data.ShareInbox.pending.value = null
        } }
    }
    Box(Modifier.fillMaxSize().lookBackdrop(home = true)) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.graphicsLayer { alpha = 1f - prog.value }) {
            HomeTopBar(state, nav, ghost, onMenu) { ghost = !ghost }
        }
        app.ocmobile.ui.components.InterruptedBanner { nav.openChat(it) }
        app.ocmobile.ui.components.AccessBanner()
        Box(Modifier.weight(1f).fillMaxWidth()) {
        // winter: snow falls behind the greeting and settles into a drift right over the input
        var heroRect by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
        if (!ghost) app.ocmobile.ui.components.SnowField(Modifier.matchParentSize().graphicsLayer { alpha = 1f - prog.value * 1.6f }) { heroRect }
        if (!code && !ghost && (unified.isNotEmpty() || sending)) {
            val listState = rememberLazyListState()
            androidx.compose.runtime.LaunchedEffect(unified.size, unifiedStreaming) {
                val last = unified.size + if (sending) 1 else 0
                if (last > 0) runCatching { listState.animateScrollToItem(last - 1) }
            }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Txt("Eliane · um cérebro por vez", Modifier.weight(1f), size = 14.sp, color = c.textDim, raw = true)
                    Box(Modifier.clip(CircleShape).clickable { if (!sending) newChat() }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Txt("Novo chat", size = 14.sp, color = c.textDim, raw = true)
                    }
                }
                LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp)) {
                    items(unified) { (role, content, source) ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = if (role == "user") Alignment.End else Alignment.Start) {
                            val bus = if (role == "user") null else app.ocmobile.data.BusCard.parse(content)
                            if (bus?.card != null) {
                                // Controle de Ônibus card above, organized text below;
                                // a payload that fails to parse falls back to text only.
                                app.ocmobile.ui.components.BusCardView(bus.card)
                                Spacer(Modifier.height(8.dp))
                                Box(
                                    Modifier.fillMaxWidth().clip(Oc.round(18.dp))
                                        .background(c.surface)
                                        .border(1.dp, c.border, Oc.round(18.dp))
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                ) { Txt(bus.text, size = 15.sp, lineHeight = 21.sp, raw = true) }
                            } else Box(
                                Modifier.clip(Oc.round(18.dp))
                                    .background(if (role == "user") c.userBubble else c.surface)
                                    .border(1.dp, c.border, Oc.round(18.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) { Txt(bus?.text ?: content, size = 15.sp, lineHeight = 21.sp, raw = true) }
                            if (role != "user" && source.isNotBlank())
                                Txt(source, size = 12.sp, color = c.textDim, modifier = Modifier.padding(top = 3.dp, start = 4.dp), raw = true)
                        }
                    }
                    if (sending) item {
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.Start) {
                            Box(
                                Modifier.clip(Oc.round(18.dp)).background(c.surface).border(1.dp, c.border, Oc.round(18.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                if (unifiedStreaming.isBlank()) app.ocmobile.ui.components.WaitingBubble()
                                else Txt(app.ocmobile.data.BusCard.strip(unifiedStreaming), size = 15.sp, lineHeight = 21.sp, raw = true)
                            }
                            if (unifiedSource.isNotBlank())
                                Txt(unifiedSource, size = 12.sp, color = c.textDim, modifier = Modifier.padding(top = 3.dp, start = 4.dp), raw = true)
                        }
                    }
                }
            }
        }
        // centered while it fits; on a short screen (large text, split screen, landscape) it scrolls instead of running under the top bar
        if (code || ghost || (unified.isEmpty() && !sending))
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val fitH = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).graphicsLayer { alpha = 1f - prog.value * 1.6f; translationY = -prog.value * 40f }, horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().heightIn(min = fitH), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            androidx.compose.animation.AnimatedContent(ghost, label = "home-mode", transitionSpec = { fadeIn() togetherWith fadeOut() }) { g ->
                androidx.compose.animation.AnimatedVisibility(
                    shown, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Mo.SCREEN, easing = Mo.Out)) +
                        androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(Mo.SCREEN, easing = Mo.Out)) { it / 8 },
                ) {
                    Column(Modifier.onGloballyPositioned { heroRect = it.boundsInRoot() }, horizontalAlignment = Alignment.CenterHorizontally) {
                        if (g) {
                            if (Oc.look.id == "cloud") {
                                // anonymous chat: a ghost cloud, nothing is saved
                                app.ocmobile.ui.components.GhostCloud(112.dp, eyesLook = state.text.isNotEmpty())
                                Spacer(Modifier.height(26.dp))
                                Txt("Anonymous chat", size = 24.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                Spacer(Modifier.height(10.dp))
                                Txt("Nothing is kept: it stays out of your history and memory, and it's deleted as soon as you leave.", Modifier.padding(horizontal = 40.dp), size = 16.sp, color = c.textDim, align = TextAlign.Center, lineHeight = 23.sp)
                            } else {
                            Ico(Ic.Ghost, tint = c.textDim, size = 56.dp)
                            Spacer(Modifier.height(22.dp))
                            Txt("Incognito chats stay out of your recents and are deleted when you leave them.", Modifier.padding(horizontal = 40.dp), size = 18.sp, color = c.textDim, align = TextAlign.Center)
                            }
                        } else {
                            if (Oc.look.id.kimiLike) {
                                app.ocmobile.ui.components.KimiHero(code, typing = state.text.isNotEmpty()) { nav.push(app.ocmobile.ui.Route.Providers) }
                                androidx.compose.animation.AnimatedVisibility(state.text.isEmpty(), enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Mo.SMALL, easing = Mo.Out)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(Mo.TAP, easing = Mo.Out))) {
                                    Column { Spacer(Modifier.height(22.dp)); app.ocmobile.ui.components.AskIdeas(code) { state.text = it } }
                                }
                            } else if (Oc.look.id in lookHomes) {
                                LookHome(Oc.look.id, code) { state.text = it }
                            } else if (Oc.desktop) {
                                // desktop: a dim label without captions, project chips under the input
                                app.ocmobile.ui.components.PixelWordmark(Modifier.padding(horizontal = 20.dp).graphicsLayer { alpha = 0.32f })
                            } else {
                                app.ocmobile.ui.components.PixelWordmark(Modifier.padding(horizontal = 20.dp))
                                Spacer(Modifier.height(28.dp))
                                ModeLine(code)
                                Spacer(Modifier.height(20.dp))
                                TipLine(code)
                            }
                        }
                    }
                }
            }
            // in December the countdown to midnight, on 1 January the greeting
            if (!ghost) app.ocmobile.ui.components.NewYearLine(Modifier.padding(top = 22.dp))
            Spacer(Modifier.height(80.dp))
        }
        }
        }
        }
        Column(
            Modifier.bottomBarPadding().onGloballyPositioned { composerRect = it.boundsInRoot() }
                .graphicsLayer { alpha = 1f - prog.value * 1.4f; translationY = prog.value * 90f },
        ) {
            // no quick chips above the field (New project, Code, Scheduled…): the home screen stays clean.
            // A code chat shows its folder and branch here, as in the chat; a tap picks another folder.
            if (code && Graph.prefs.composerChips) Box(Modifier.padding(bottom = 6.dp)) { ComposerChips(Graph.prefs.currentDir, git = !Graph.devices.isRemote) { picker = true } }
            // brain toggle lives as the small button in the top bar (BrainTopButton), not a big bar here
            if (deletedChat) Txt("Chat excluído — você pode ler, mas para conversar crie outro chat.", Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp), size = 13.sp, color = c.textDim, raw = true)
            if (!code && !ghost) Txt("Dica: pergunte “qual ônibus tá perto de mim?” · botão de cérebro troca local/online · /ajuda", Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp), size = 12.sp, color = c.textDim, raw = true)
            ComposerHost(
                state = state, nav = nav, busy = sending, dashed = ghost,
                placeholder = if (code) "Describe a task" else if (Oc.look.id.kimiLike) "Ask anything" else "Chat with OpenCode…",
                onStop = { sendJob?.cancel() },
                onVoice = if (code || ghost) null else ({ if (deletedChat) showDeletedPopup = true else voiceHome = true }),
                onSend = {
                  if (deletedChat) {
                    // insistir no chat apagado: popup, rascunho fica, nada é enviado nem ressuscitado
                    showDeletedPopup = true
                  } else {
                    val text = state.text.trim()
                    val atts = state.attachments.toList()
                    // OpenRouter connected: she answers HERE in the current chat, no new screen.
                    // Online is the main brain, local server stopped. Device/offline task:
                    // online sends the request to the local brain, which takes over.
                    // documents the app can read (TXT/CSV/DOCX/XLSX) go as extracted text to
                    // whichever brain is chosen; images/PDF keep the existing local path
                    // extraction itself runs on IO inside the send job below: parsing a
                    // DOCX/XLSX on the UI thread froze the bubble before anything sent
                    val docsExtractable = atts.isNotEmpty() && atts.all { app.ocmobile.data.DocExtract.canExtract(it.name) }
                    val onlinePath = !code && !ghost && (atts.isEmpty() || docsExtractable) &&
                        (app.ocmobile.data.BrainCommands.isCommand(text) ||
                            app.ocmobile.data.Hybrid.chosenBrain() == "online")
                    if (onlinePath && sending) {
                        // one online/command turn at a time: keep the draft, send nothing
                    } else if (onlinePath) {
                        state.clear(); sending = true; unifiedStreaming = ""; unifiedSource = ""
                        val history = unified.map { it.first to app.ocmobile.data.BusCard.strip(it.second) }
                        // the conversation exists (and is saved) before the first message goes:
                        // a failure or a closed app never loses it, and it never mixes with another
                        // Bubble first; saving the conversation can never block sending.
                        unified.add(Triple("user", text, ""))
                        val isNewConv = activeConvId == null
                        val convId = activeConvId ?: runCatching {
                            app.ocmobile.data.Conversations.create(text).id.also { activeConvId = it }
                        }.getOrNull()
                        if (!isNewConv && convId != null)
                            runCatching { app.ocmobile.data.Conversations.append(convId, app.ocmobile.data.ConvTurn("user", text)) }
                        sendJob = scope.launch {
                            try {
                                val docText = if (!docsExtractable) "" else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    atts.joinToString("\n\n") { a ->
                                        val t = app.ocmobile.data.DocExtract.extract(ctx, a.uri, a.name)
                                        if (t == null) "[Não consegui ler ${a.name} — formato ou tamanho não suportado]"
                                        else "[Arquivo anexado: ${a.name}]\n$t"
                                    }
                                }
                                val reply = app.ocmobile.data.Hybrid.ask(ctx, if (docText.isBlank()) text else text + "\n\n" + docText, history, sessionId = activeLocalSession) { soFar, source ->
                                    unifiedStreaming = soFar; unifiedSource = source
                                }
                                reply.sessionId?.let { activeLocalSession = it }
                                unified.add(Triple("assistant", reply.text, reply.source))
                                if (convId != null) runCatching {
                                    app.ocmobile.data.Conversations.append(
                                        convId, app.ocmobile.data.ConvTurn("assistant", reply.text, reply.source),
                                        localSessionId = reply.sessionId,
                                    )
                                }
                            } catch (e: CancellationException) {
                                // Stop: the partial reply goes (finally clears it), the user's
                                // bubble stays saved, no error toast
                                throw e
                            } catch (e: Exception) {
                                // error: the typed text comes back to the field for a retry
                                // (the saved user turn is not duplicated on resend)
                                if (state.text.isBlank()) state.text = text
                                val err = e.message ?: "Não consegui responder. Tente de novo."
                                unified.add(Triple("assistant", "⚠️ $err", ""))
                                Graph.chats.toasts.tryEmit(err)
                            } finally { sending = false; unifiedStreaming = ""; unifiedSource = ""; sendJob = null }
                        }
                    } else {
                    state.clear(); sending = true
                    scope.launch {
                        try {
                            val dir = if (code || Graph.devices.isRemote) Graph.prefs.currentDir else CHAT_DIR
                            if (!Graph.devices.isRemote) Graph.paths.host(dir).mkdirs()
                            // right after setup OpenCode may still be starting: the message waits on the home screen
                            // (the input shows it's busy) instead of flying off into an empty chat that hangs
                            if (!Graph.devices.isRemote && Graph.runtime.state.value !is app.ocmobile.runtime.RuntimeState.Running) {
                                runCatching { Graph.runtime.startServer() }
                                kotlinx.coroutines.withTimeoutOrNull(75_000) { Graph.runtime.state.first { it is app.ocmobile.runtime.RuntimeState.Running } }
                                    ?: throw IllegalStateException("O servidor local não iniciou em 75 s. Veja Configurações → Servidor local → Log, ou troque para o cérebro online em /provedor. Sua mensagem voltou para o campo.")
                            }
                            if (!app.ocmobile.data.MegaSearch.ready(null)) throw app.ocmobile.data.MegaSearch.Cancelled()
                            val s = kotlinx.coroutines.withTimeoutOrNull(30_000) { Graph.chats.createSession(dir) }
                                ?: throw IllegalStateException("O OpenCode não respondeu ao criar a conversa (servidor ocupado/iniciando). Sua mensagem voltou para o campo: tente de novo ou use o cérebro online em /provedor.")
                            flightText = text
                            val flight = launch { prog.animateTo(1f, androidx.compose.animation.core.tween(Mo.SCREEN, easing = Mo.Out)) }
                            if (ghost) Graph.chats.markIncognito(s.id)
                            // the chat opens when the bubble lands, whatever the send does: with a model that doesn't
                            // answer, waiting for it here left the home screen faded out with the bubble stuck in the corner.
                            // A send that fails or hangs shows in the chat as "didn't go, send again".
                            Graph.scope.launch {
                                runCatching { kotlinx.coroutines.withTimeout(60_000) { Graph.chats.send(ctx, s.id, text, atts) } }.onFailure { e ->
                                    val msg = if (e is kotlinx.coroutines.TimeoutCancellationException) app.ocmobile.data.I18n.t("OpenCode didn't answer, try again in a moment") else e.message
                                    Graph.chats.stalled.update { it + (s.id to app.ocmobile.data.ChatHub.Stall(text, atts, msg)) }
                                }
                            }
                            flight.join()
                            nav.openChatInstant(s.id)
                        } catch (e: Exception) {
                            Graph.chats.toasts.tryEmit(e.message ?: "Could not start the chat")
                            state.text = text; state.attachments.addAll(atts)
                            flightText = null; prog.snapTo(0f)
                        } finally { sending = false }
                    }
                    }
                  }
                },
            )
            if (Oc.desktop) DesktopChips(code, dirName, onProject = { picker = true }, onMemory = { nav.push(Route.Memory) })
        }
    }
    if (showDeletedPopup) app.ocmobile.ui.components.DeletedChatDialog(
        onCreate = {
            val draft = state.text
            newChat()
            state.text = draft
        },
        onDismiss = { showDeletedPopup = false },
    )
    if (voiceHome) VoiceMode(activeLocalSession, conversationId = activeConvId) { sid ->
        voiceHome = false
        when {
            sid == null -> Unit
            app.ocmobile.data.Conversations.isConversationId(sid) -> openConversation(sid)
            else -> nav.openChatInstant(sid)
        }
    }
    flightText?.let { text ->
        // bubble position and size: from the input to the top right corner, where it will be in the chat
        val bubbleMaxW = screenW * 0.88f
        val maxTextPx = with(density) { (bubbleMaxW - 36.dp).roundToPx() }
        val bodyFont = Oc.body
        val layout = remember(text, maxTextPx) {
            measurer.measure(text, androidx.compose.ui.text.TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontFamily = bodyFont), constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxTextPx))
        }
        val toW = if (Oc.terminal) screenW - 32.dp else with(density) { layout.size.width.toDp() } + 36.dp
        val toH = with(density) { layout.size.height.toDp() } + 24.dp
        val e = prog.value
        val fromW = with(density) { composerRect.width.toDp() }
        val fromH = 64.dp
        val fromX = with(density) { composerRect.left.toDp() }
        val fromY = with(density) { composerRect.top.toDp() }
        val toX = if (Oc.terminal) 16.dp else screenW - 16.dp - toW
        val toY = 168.dp
        fun lerpDp(a: androidx.compose.ui.unit.Dp, b: androidx.compose.ui.unit.Dp) = a + (b - a) * e
        Box(
            Modifier.offset(lerpDp(fromX, toX), lerpDp(fromY, toY)).size(lerpDp(fromW, toW), lerpDp(fromH, toH))
                .clip(Oc.round(lerpDp(32.dp, 22.dp)))
                .background(androidx.compose.ui.graphics.lerp(c.surface, c.userBubble, e)),
        ) {
            Text(
                text, color = c.text, fontSize = 16.sp, lineHeight = 23.sp, fontFamily = Oc.body,
                modifier = Modifier.padding(horizontal = lerpDp(24.dp, 18.dp), vertical = lerpDp(18.dp, 12.dp)),
            )
        }
    }
    }
    if (picker) ProjectPicker({ picker = false })
}

/** "Build, Model  Provider", like the mode line in terminal OpenCode. */
@Composable
private fun ModeLine(code: Boolean) {
    val c = Oc.c
    val prefs = Graph.prefs
    val providers by Graph.catalog.providers.collectAsState()
    val provider = providers.firstOrNull { it.id == prefs.providerId }
    val model = provider?.models?.get(prefs.modelId)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(if (code) prefs.agent.replaceFirstChar { it.uppercase() } else "Chat", size = 15.sp, color = c.link, family = Oc.mono)
            Txt(", ", size = 15.sp, color = c.textDim, family = Oc.mono)
            Txt(model?.name?.ifBlank { null } ?: if (providers.isEmpty()) "…" else prefs.modelId.ifBlank { "no model" }, size = 15.sp, family = Oc.mono, maxLines = 1)
        }
        provider?.let { Txt(it.name, Modifier.padding(top = 4.dp), size = 13.sp, color = c.textDim, family = Oc.mono, maxLines = 1) }
    }
}

private val tips = listOf(
    "Say \"remember that…\" and OpenCode keeps it on a memory shelf.",
    "Hold a message to copy it, edit it or select text.",
    "Tap the ghost for a chat that leaves no trace.",
    "Scheduled runs a prompt every day at a time you pick.",
    "Switch the model right from the composer.",
    "Attach screenshots and photos: OpenCode can read them.",
)

private val codeTips = listOf(
    "Pick the project in the corner before you start.",
    "Code → Add device lets you steer OpenCode on your computer.",
    "Permissions decide what OpenCode may change without asking.",
    "Artifacts collects the files OpenCode wrote for you.",
)

@Composable
private fun TipLine(code: Boolean) {
    val c = Oc.c
    var i by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(6000); i = (i + 1) % tips.size } }
    val tips = if (code) codeTips else tips
    Row(Modifier.padding(horizontal = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Box(Modifier.width(8.dp).height(8.dp).clip(CircleShape).background(c.warn))
        Spacer(Modifier.width(10.dp))
        Txt("Tip", size = 15.sp, color = c.warn, family = Oc.mono)
        Spacer(Modifier.width(10.dp))
        androidx.compose.animation.AnimatedContent(
            i, label = "tip",
            transitionSpec = { (fadeIn(androidx.compose.animation.core.tween(350)) + androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(350)) { it / 3 }) togetherWith fadeOut(androidx.compose.animation.core.tween(Mo.MEDIUM, easing = Mo.Out)) },
        ) { k -> Txt(tips[k], size = 15.sp, color = c.textDim, family = Oc.mono, maxLines = 2, lineHeight = 21.sp) }
    }
}


/** The line under the input in the desktop look: project and Git (or memory for a regular chat). */
@Composable
private fun DesktopChips(code: Boolean, dirName: String, onProject: () -> Unit, onMemory: () -> Unit) {
    val c = Oc.c
    val git = remember(dirName) {
        !Graph.devices.isRemote && runCatching { java.io.File(Graph.paths.host(Graph.prefs.currentDir), ".git").exists() }.getOrDefault(false)
    }
    @Composable fun chip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, filled: Boolean, onClick: (() -> Unit)?) {
        Row(
            Modifier.clip(Oc.pill).then(if (filled) Modifier.background(c.surfaceHigh) else Modifier)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ico(icon, tint = c.textDim, size = 15.dp); Spacer(Modifier.width(6.dp)); Txt(text, size = 13.sp, color = c.textDim, maxLines = 1)
        }
    }
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (code) {
            chip(dirName, Ic.Folder, false, onProject)
            Spacer(Modifier.width(8.dp))
            chip(if (git) "Git" else "No Git", Ic.Code, true, null)
        } else {
            chip("Chat", Ic.Chat, false, null)
            Spacer(Modifier.width(8.dp))
            chip(if (Graph.prefs.memoryEnabled) "Memory on" else "Memory off", Ic.Server, true, onMemory)
        }
    }
}
