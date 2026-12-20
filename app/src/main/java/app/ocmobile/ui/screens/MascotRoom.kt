package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import app.ocmobile.data.I18n
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.CH
import app.ocmobile.ui.components.CW
import app.ocmobile.ui.components.CloudMood
import app.ocmobile.ui.components.CloudTalk
import app.ocmobile.ui.components.INK
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.PixelCloud
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.drawIconCloud
import app.ocmobile.ui.components.rememberHaptic
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop
import kotlinx.coroutines.delay

private val LILAC = Color(0xFF9F9DF2)

/**
 * The mascot's room: you can chat with it (it answers taps, pets, sleep), see
 * how many times it was petted, and play ping-pong while the agent works. If a task is running, a
 * "back to chat" chip sits on top.
 */
@Composable
fun MascotRoom(nav: Nav) {
    val c = Oc.c
    var game by remember { mutableStateOf<String?>(null) }
    // the back gesture leaves a game for the mini game page first, not the whole screen
    androidx.activity.compose.BackHandler(game != null) { game = null }
    val statuses by Graph.chats.statuses.collectAsState()
    val busyId = statuses.entries.firstOrNull { it.value == "busy" || it.value == "retry" }?.key
    Column(Modifier.fillMaxSize().screenBackdrop("MascotRoom")) {
        TopBar(GAMES.firstOrNull { it.first == game }?.second ?: "Mini game", left = { IconBtn(Ic.Back, { if (game != null) game = null else nav.pop() }) })
        if (busyId != null) Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(Oc.round(14.dp)).border(1.dp, c.border, Oc.round(14.dp))
                .tap(scale = 0.98f) { nav.openChat(busyId) }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            app.ocmobile.ui.components.Spinner(12.dp, color = c.accent, stroke = 1.5.dp)
            Spacer(Modifier.width(10.dp))
            Txt("Your task is running", size = 14.sp, color = c.textDim, modifier = Modifier.weight(1f))
            Txt("Back to chat", size = 14.sp, color = c.accent)
        }
        AnimatedContent(
            game, Modifier.weight(1f).fillMaxWidth(), label = "game",
            transitionSpec = {
                if (targetState != null) (fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + scaleIn(tween(Mo.SMALL, easing = Mo.Out), initialScale = 0.97f)) togetherWith fadeOut(tween(Mo.TAP, easing = Mo.Out))
                else fadeIn(tween(Mo.SMALL, easing = Mo.Out)) togetherWith (fadeOut(tween(Mo.TAP, easing = Mo.Out)) + androidx.compose.animation.scaleOut(tween(Mo.TAP, easing = Mo.Out), targetScale = 0.97f))
            },
        ) { shown ->
            Box(Modifier.fillMaxSize()) { when (shown) {
                "pong" -> Pong()
                "chess" -> ChessScreen()
                "chess-history" -> ChessScreen("history")
                else -> Room { game = it }
            } }
        }
    }
}

/**
 * The mini game page: the cloud itself on top, then chess, big, with the game in progress on its board;
 * ping-pong with the cloud under it.
 */
@Composable
private fun Room(onPlay: (String) -> Unit) {
    val c = Oc.c
    var line by remember { mutableStateOf(CloudTalk.hello.random()) }
    var said by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var pets by remember { mutableIntStateOf(Graph.prefs.petCount.toIntOrNull() ?: 0) }
    fun say(s: String?) { if (s != null) { line = s; said = System.currentTimeMillis() } }
    // it chats to itself if we stay quiet for long
    app.ocmobile.ui.theme.WhileStarted {
        while (true) {
            delay(4000)
            if (System.currentTimeMillis() - said > 14_000) say(CloudTalk.idle.random())
        }
    }
    remember { app.ocmobile.data.ChessGame.load(); 0 }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        AnimatedContent(line, label = "say", transitionSpec = { (fadeIn(tween(Mo.TAP, easing = Mo.Out)) + scaleIn(tween(Mo.SMALL, easing = Mo.Out), initialScale = 0.9f)) togetherWith fadeOut(tween(Mo.TAP, easing = Mo.Out)) }) { t ->
            Box(
                Modifier.padding(horizontal = 16.dp).widthIn(max = 300.dp).heightIn(min = 44.dp).clip(Oc.round(16.dp)).background(c.surface)
                    .border(1.dp, c.border, Oc.round(16.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Txt(t, size = 15.sp, align = TextAlign.Center, lineHeight = 21.sp) }
        }
        Spacer(Modifier.height(20.dp))
        PixelCloud(Modifier.size(width = 200.dp, height = 136.dp), onReact = { e ->
            if (e == "pet") pets++
            say(CloudTalk.of(e))
        })
        Spacer(Modifier.height(24.dp))
        ChessShowcase(onPlay = { onPlay("chess") }, onHistory = { onPlay("chess-history") })
        Spacer(Modifier.height(14.dp))

        // the one other game: ping-pong with the cloud itself, the one "Play with Eliane while you wait" leads to
        Column(Modifier.fillMaxWidth().clip(Oc.round(16.dp)).border(1.dp, c.border, Oc.round(16.dp))) {
            GAME_CARDS.filter { it.first != "chess" }.forEach { (id, name, what) ->
                MoreRow(name, what, { onPlay(id) }) {
                    val ink = c.text; val dim = c.textDim; val accent = c.accent; val surface = c.surface; val dark = c.isDark
                    Canvas(Modifier.fillMaxSize()) { drawGamePreview(id, ink, dim, accent, surface, dark) }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
            Txt(I18n.t("Petted %d times, best ping-pong rally %s").format(pets, Graph.prefs.pongBest), size = 12.sp, color = c.textDim, raw = true, modifier = Modifier.padding(14.dp))
        }
    }
}

/** Chess in full: the board of the game in progress (or a fresh one), what stands, and the way in. */
@Composable
private fun ChessShowcase(onPlay: () -> Unit, onHistory: () -> Unit) {
    val c = Oc.c
    val v = app.ocmobile.data.ChessGame.version
    val g = app.ocmobile.data.ChessGame
    val board = remember(v, g.current) { g.pos.board.copyOf() }
    val going = g.hasGame && !g.finished
    Column(Modifier.fillMaxWidth().clip(Oc.round(22.dp)).background(c.surface).border(1.dp, c.border, Oc.round(22.dp)).padding(12.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(Oc.round(12.dp)).tap(scale = 0.99f) { onPlay() }) {
            val surface = c.surface; val accent = c.accent
            Canvas(Modifier.fillMaxSize()) { drawMiniBoard(board, g.hasGame && g.youBlack, surface, accent) }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt("Chess", size = 24.sp, weight = FontWeight.SemiBold)
                Txt(
                    if (g.hasGame) rivalLabel(g.rival, g.level) + ", " + I18n.t("%d moves").format((g.moves.size + 1) / 2) else I18n.t("Play against Eliane or an AI model"),
                    size = 13.sp, color = c.textDim, raw = true, maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).clip(Oc.round(14.dp)).background(c.accent).tap { onPlay() }.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                Txt(if (going) "Continue" else "Play", size = 15.sp, color = c.bg, weight = FontWeight.SemiBold)
            }
            Row(
                Modifier.clip(Oc.round(14.dp)).border(1.dp, c.border, Oc.round(14.dp)).tap { onHistory() }.padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(Ic.Clock, tint = c.text, size = 18.dp)
                Spacer(Modifier.width(6.dp))
                Txt("History", size = 15.sp)
            }
        }
    }
}

@Composable
private fun MoreRow(title: String, sub: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val c = Oc.c
    Row(Modifier.fillMaxWidth().tap(scale = 0.99f, onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 56.dp, height = 44.dp).clip(Oc.round(10.dp)).background(c.surfaceHigh), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 15.sp, weight = FontWeight.Medium)
            Txt(sub, size = 12.sp, color = c.textDim, maxLines = 1)
        }
        Ico(Ic.ChevronRight, tint = c.textDim, size = 16.dp)
    }
}

/** The games: id and name. */
private val GAMES = GAME_CARDS.map { it.first to it.second } + ("chess-history" to "Chess")

/**
 * Ping-pong: the mascot is the top paddle, you are the bottom one (drag with a finger). The ball speeds up with every
 * hit; the mascot is quick but not almighty. Miss and it cheers, score on it and it gets angry.
 */
@Composable
private fun Pong() {
    val c = Oc.c
    val haptic = rememberHaptic()
    val d = LocalDensity.current
    var w by remember { mutableFloatStateOf(0f) }
    var h by remember { mutableFloatStateOf(0f) }
    var bx by remember { mutableFloatStateOf(0f) }; var by by remember { mutableFloatStateOf(0f) }
    var vx by remember { mutableFloatStateOf(0f) }; var vy by remember { mutableFloatStateOf(0f) }
    var me by remember { mutableFloatStateOf(0.5f) }     // paddle center, as a share of the width
    var cloud by remember { mutableFloatStateOf(0.5f) }
    var you by remember { mutableIntStateOf(0) }
    var him by remember { mutableIntStateOf(0) }
    var rally by remember { mutableIntStateOf(0) }
    var mood by remember { mutableStateOf(CloudMood.Idle) }
    var line by remember { mutableStateOf("Ready? Drag to move.") }
    LaunchedEffect(mood) { if (mood != CloudMood.Idle) { delay(900); mood = CloudMood.Idle } }
    var serveAt by remember { mutableLongStateOf(System.currentTimeMillis() + 900) }
    val ball = with(d) { 12.dp.toPx() }
    val padH = with(d) { 14.dp.toPx() }
    val bottomGap = with(d) { 72.dp.toPx() }
    val topGap = with(d) { 16.dp.toPx() }

    fun serve(down: Boolean) {
        bx = w / 2; by = h * 0.45f
        val speed = h * when (Graph.prefs.pongLevel) { "easy" -> 0.42f; "hard" -> 0.66f; else -> 0.55f }
        vx = speed * (if (Math.random() < 0.5) -0.45f else 0.45f); vy = if (down) speed else -speed
    }

    LaunchedEffect(w, h) {
        if (w == 0f) return@LaunchedEffect
        serve(true); vx = 0f; vy = 0f
        var last = 0L
        while (true) {
            val t = withFrameNanos { it }
            val dt = if (last == 0L) 0f else ((t - last) / 1e9f).coerceAtMost(0.033f)
            last = t
            val now = System.currentTimeMillis()
            if (vx == 0f && vy == 0f) { if (now >= serveAt) serve(true) else continue }
            // the mascot reaches for the ball, but at a limited speed, so it can be beaten
            val target = (bx / w).coerceIn(0.16f, 0.84f)
            // the level (people asked: "I can't beat it"): easy is slow to reach, hard is almost always there
            val lv = when (Graph.prefs.pongLevel) { "easy" -> 0.5f; "hard" -> 1.3f; else -> 1f }
            val maxStep = ((0.7f + rally * 0.03f).coerceAtMost(1.15f) * lv) * dt
            cloud += (target - cloud).coerceIn(-maxStep, maxStep)
            bx += vx * dt; by += vy * dt
            if (bx < 0) { bx = 0f; vx = -vx }
            if (bx > w - ball) { bx = w - ball; vx = -vx }
            val cw = w * 0.28f; val ch = cw * CH / CW
            val cloudBottom = topGap + ch
            val padTop = h - bottomGap
            val padW = w * 0.26f
            // off the mascot (the bottom of the cloud)
            if (vy < 0 && by <= cloudBottom && by > cloudBottom - ball * 2 && bx + ball > cloud * w - cw / 2 && bx < cloud * w + cw / 2) {
                by = cloudBottom; vy = -vy * 1.05f; vx += ((bx + ball / 2) / w - cloud) * w * 2.2f; rally++
                mood = CloudMood.Happy
            }
            // off the player's paddle
            if (vy > 0 && by + ball >= padTop && by + ball < padTop + padH * 2 && bx + ball > me * w - padW / 2 && bx < me * w + padW / 2) {
                by = padTop - ball; vy = -vy * 1.06f; vx += ((bx + ball / 2) / w - me) * w * 2.6f; rally++
                haptic(); mood = CloudMood.Surprised
            }
            vx = vx.coerceIn(-w * 1.4f, w * 1.4f)
            // point
            if (by > h || by < -ball * 2) {
                val cloudScored = by > h
                if (cloudScored) { him++; mood = CloudMood.Happy; line = CloudTalk.won.random() }
                else { you++; mood = CloudMood.Angry; line = CloudTalk.lost.random(); haptic() }
                if (rally > (Graph.prefs.pongBest.toIntOrNull() ?: 0)) Graph.prefs.pongBest = rally.toString()
                rally = 0
                vx = 0f; vy = 0f; bx = w / 2; by = h * 0.45f
                serveAt = now + 900
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize().onSizeChanged { w = it.width.toFloat(); h = it.height.toFloat() }.pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    me = (first.position.x / size.width).coerceIn(0.13f, 0.87f)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        me = (ch.position.x / size.width).coerceIn(0.13f, 0.87f)
                    }
                }
            },
        ) {
            if (w == 0f) return@Canvas
            // middle of the field: a dashed line
            var x = 0f
            while (x < size.width) { drawRect(c.border, Offset(x, size.height * 0.5f), Size(ball, 2f)); x += ball * 2 }
            // the mascot paddle, eyes follow the ball
            val cw = size.width * 0.28f
            drawIconCloud(
                cloud * size.width - cw / 2, topGap, cw, mood, (((bx / size.width) - cloud) * 0.08f).coerceIn(-0.035f, 0.035f), 0f,
                c.bg, eyeDy = 0.05f,
            )
            // player's paddle and the ball
            val padW = size.width * 0.26f
            drawRect(c.text, Offset(me * size.width - padW / 2, size.height - bottomGap), Size(padW, padH))
            drawRect(LILAC, Offset(bx, by), Size(ball, ball))
        }
        // score and speech line
        Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp)) {
            Txt("$him", size = 28.sp, color = c.textDim, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(40.dp))
            Txt("$you", size = 28.sp, color = c.text, weight = FontWeight.SemiBold)
        }
        Column(Modifier.align(Alignment.CenterEnd).padding(end = 20.dp), horizontalAlignment = Alignment.End) {
            Txt("rally $rally", size = 13.sp, color = c.textDim)
        }
        // the level, along the top: a tap switches it and starts the score again
        Row(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("easy" to "Easy", "normal" to "Normal", "hard" to "Hard").forEach { (k, label) ->
                val on = Graph.prefs.pongLevel == k
                Txt(
                    label,
                    Modifier.clip(androidx.compose.foundation.shape.CircleShape).then(if (on) Modifier.background(c.text.copy(alpha = 0.1f)) else Modifier)
                        .clickable { Graph.prefs.pongLevel = k; you = 0; him = 0; rally = 0 }.padding(horizontal = 10.dp, vertical = 6.dp),
                    size = 13.sp, color = if (on) c.text else c.textDim, weight = if (on) FontWeight.Medium else null,
                )
            }
        }
        AnimatedContent(line, label = "pong-say", modifier = Modifier.align(Alignment.Center).padding(top = 120.dp), transitionSpec = { fadeIn(tween(Mo.TAP, easing = Mo.Out)) togetherWith fadeOut(tween(Mo.TAP, easing = Mo.Out)) }) { t ->
            Txt(t, size = 15.sp, color = c.textDim)
        }
    }
}
