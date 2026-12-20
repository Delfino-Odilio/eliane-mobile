package app.ocmobile.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import app.ocmobile.data.ChessEntry
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.roundToInt
import app.ocmobile.data.I18n
import app.ocmobile.Graph
import app.ocmobile.data.Chess
import app.ocmobile.data.ChessGame
import app.ocmobile.ui.components.CloudMood
import app.ocmobile.ui.components.INK
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.drawIconCloud
import app.ocmobile.ui.components.rememberHaptic
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc

/**
 * Chess against Eliane: the built-in engine at a level, or a model you pick, who can trash talk or stay quiet.
 * The board takes its colors from the app's accent. Tap a piece and then a square, or drag it. The game in
 * progress is saved after every move and comes back when you return.
 */
@Composable
fun ChessScreen(start: String? = null) {
    remember { ChessGame.load(); 0 }
    // "new": the new game page, "history": the games so far, null: the board
    var page by remember { mutableStateOf(start ?: if (ChessGame.hasGame) null else "new") }
    // the result page comes up when a game ends while you play it, not for one opened finished
    val endedBefore = remember { ChessGame.ended }
    var result by remember { mutableStateOf(false) }
    LaunchedEffect(ChessGame.ended) { if (ChessGame.ended != endedBefore) result = true }
    LaunchedEffect(ChessGame.current) { if (!ChessGame.finished) result = false }
    // back closes a page over the board first; with nothing open it leaves chess
    androidx.activity.compose.BackHandler(result && ChessGame.finished) { result = false }
    androidx.activity.compose.BackHandler(page != null && ChessGame.hasGame) { page = null }
    val v = ChessGame.version

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 8.dp)) {
            PlayerStrip(you = false)
            Box(Modifier.fillMaxWidth()) { Board() }
            PlayerStrip(you = true)
            MoveList(v)
            Spacer(Modifier.weight(1f))
            Controls(onNew = { page = "new" }, onHistory = { page = "history" })
        }
        AnimatedVisibility(result && ChessGame.finished, enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
            ResultPage(onBoard = { result = false }, onNew = { result = false; page = "new" })
        }
        AnimatedVisibility(page == "history", enter = fadeIn(tween(140)) + slideInVertically(tween(160)) { it / 12 }, exit = fadeOut(tween(100))) {
            HistoryPage(onClose = { page = null }, onNew = { page = "new" })
        }
        AnimatedVisibility(page == "new", enter = fadeIn(tween(140)) + slideInVertically(tween(160)) { it / 12 }, exit = fadeOut(tween(100))) {
            NewGamePage(onClose = { page = null }) { result = false; page = null }
        }
    }
}

// ---------- board ----------

@Composable
private fun Board() {
    val c = Oc.c
    val haptic = rememberHaptic()
    val measurer = rememberTextMeasurer()
    var selected by remember { mutableIntStateOf(-1) }
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragAt by remember { mutableStateOf(Offset.Zero) }
    var promo by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var dropped by remember { mutableStateOf(false) }
    val slide = remember { Animatable(1f) }
    // a new game on the board: the squares come up in a wave from one corner and the pieces drop in
    val intro = remember { Animatable(0f) }
    LaunchedEffect(ChessGame.current) { intro.snapTo(0f); intro.animateTo(1f, tween(700, easing = LinearEasing)) }
    // a taken piece breaks into its own pixels, which scatter and fall
    val shatter = remember { Animatable(1f) }
    var shard by remember { mutableIntStateOf(0) }
    var shardAt by remember { mutableIntStateOf(-1) }
    val capturesSeen = remember { intArrayOf(ChessGame.captures) }
    LaunchedEffect(ChessGame.captures) {
        if (ChessGame.captures == capturesSeen[0]) return@LaunchedEffect
        capturesSeen[0] = ChessGame.captures
        shard = ChessGame.captured; shardAt = ChessGame.capturedAt
        shatter.snapTo(0f); shatter.animateTo(1f, tween(560, easing = LinearOutSlowInEasing))
    }
    var seen by remember { mutableIntStateOf(-1) }

    val v = ChessGame.version
    val flip = ChessGame.youBlack
    val legal = remember(v, ChessGame.thinking) { if (ChessGame.yourTurn) ChessGame.pos.legal() else emptyList() }
    val targets = remember(legal, selected) { legal.filter { Chess.from(it) == selected }.map { Chess.dest(it) }.toSet() }

    // the rival's move (and a tapped one) slides in; a dropped piece is already where it goes
    val count = ChessGame.moves.size
    LaunchedEffect(count) {
        val grew = seen >= 0 && count == seen + 1
        seen = count
        if (!grew || dropped) { dropped = false; slide.snapTo(1f); return@LaunchedEffect }
        slide.snapTo(0f); slide.animateTo(1f, tween(140, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(v) { if (!ChessGame.yourTurn) selected = -1 }

    val base = if (c.isDark) Color(0xFFDCDCD5) else Color(0xFFF0F0EA)
    // a grey or black-and-white accent gives a slate board, a colored one tints it
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(c.accent.toArgb(), it) }
    val tint = if (hsv[1] < 0.2f) Color(0xFF6F7886) else c.accent
    val light = lerp(base, tint, 0.13f)
    val dark = lerp(base, tint, 0.56f).let { if (c.isDark) lerp(it, Color.Black, 0.08f) else it }
    val mark = Color(0xFFFFE066)
    val danger = c.danger

    fun squareAt(o: Offset, side: Float): Int {
        val col = (o.x / side).toInt(); val row = (o.y / side).toInt()
        if (col !in 0..7 || row !in 0..7) return -1
        return if (flip) row * 8 + (7 - col) else (7 - row) * 8 + col
    }
    fun topLeft(sq: Int, side: Float): Offset {
        val col = if (flip) 7 - Chess.file(sq) else Chess.file(sq)
        val row = if (flip) Chess.rank(sq) else 7 - Chess.rank(sq)
        return Offset(col * side, row * side)
    }
    // the gesture handler outlives recompositions: read the moves now, not the list from when it started
    fun tryMove(from: Int, to: Int, byDrag: Boolean): Boolean {
        val now = if (ChessGame.yourTurn) ChessGame.pos.legal() else emptyList()
        val m = now.filter { Chess.from(it) == from && Chess.dest(it) == to }
        if (m.isEmpty()) return false
        selected = -1
        if (m.size > 1) { promo = from to to; return true }
        dropped = byDrag
        haptic()
        ChessGame.play(m.first())
        return true
    }

    Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(flip) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val side = size.width / 8f
                    val sq = squareAt(down.position, side)
                    if (sq < 0 || promo != null) return@awaitEachGesture
                    val piece = ChessGame.pos.board[sq]
                    val mine = piece != 0 && Chess.isBlack(piece) == ChessGame.youBlack && ChessGame.yourTurn
                    if (!mine) {
                        if (selected >= 0 && !tryMove(selected, sq, false)) selected = -1
                        return@awaitEachGesture
                    }
                    val again = selected == sq
                    selected = sq; dragAt = down.position
                    var moved = false
                    while (true) {
                        val e = awaitPointerEvent()
                        val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        if (!moved && (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) { moved = true; dragFrom = sq }
                        if (moved) { dragAt = ch.position; ch.consume() }
                    }
                    dragFrom = -1
                    val to = squareAt(dragAt, side)
                    if (moved) { if (to != sq) tryMove(sq, to, true) }
                    else if (again) selected = -1
                }
            },
        ) {
            ChessGame.version  // redraw on every change of the game
            val side = size.width / 8f
            val pos = ChessGame.pos
            val last = ChessGame.lastMove()
            // how far the opening wave has reached a square: 0 not yet, 1 done
            fun wave(sq: Int, lag: Float): Float {
                val tl = topLeft(sq, side)
                val d = (tl.x + tl.y) / side / 14f * 0.55f + lag
                val t = ((intro.value - d) / 0.4f).coerceIn(0f, 1f)
                return 1f - (1f - t) * (1f - t) * (1f - t)
            }
            for (sq in 0 until 64) {
                val tl = topLeft(sq, side)
                val isLight = (Chess.file(sq) + Chess.rank(sq)) % 2 == 1
                val w = wave(sq, 0f)
                val inset = (1f - w) * side * 0.3f
                drawRect((if (isLight) light else dark).copy(alpha = w), tl + Offset(inset, inset), Size(side - 2 * inset, side - 2 * inset))
                if (last != null && (sq == Chess.from(last) || sq == Chess.dest(last))) drawRect(mark.copy(alpha = 0.42f), tl, Size(side, side))
                if (sq == selected) drawRect(mark.copy(alpha = 0.6f), tl, Size(side, side))
            }
            if (pos.inCheck()) {
                val k = pos.king(pos.black)
                if (k >= 0) {
                    val tl = topLeft(k, side)
                    drawCircle(danger.copy(alpha = 0.55f), side * 0.48f, tl + Offset(side / 2, side / 2))
                }
            }
            // coordinates in the corner squares, in the other square color, like on a real board
            val style = TextStyle(fontSize = (side * 0.16f / density).sp, fontWeight = FontWeight.SemiBold)
            for (i in 0 until 8) {
                val fileSq = if (flip) 63 - i else i          // bottom row, left to right
                val f = Chess.file(fileSq)
                val fileTl = Offset(i * side, 7 * side)
                val fileLight = (Chess.file(fileSq) + Chess.rank(fileSq)) % 2 == 1
                val t = measurer.measure("${'a' + f}", style.copy(color = if (fileLight) dark else light))
                drawText(t, topLeft = fileTl + Offset(side - t.size.width - side * 0.06f, side - t.size.height - side * 0.02f))
                val r = if (flip) i else 7 - i                 // left column, top to bottom
                val leftSq = r * 8 + (if (flip) 7 else 0)
                val leftLight = (Chess.file(leftSq) + Chess.rank(leftSq)) % 2 == 1
                val tr = measurer.measure("${r + 1}", style.copy(color = if (leftLight) dark else light))
                drawText(tr, topLeft = Offset(side * 0.06f, i * side + side * 0.03f))
            }
            // pieces; the one being dragged and the one sliding in are drawn last, over the rest
            val sliding = if (last != null && slide.value < 1f) Chess.dest(last) else -1
            for (sq in 0 until 64) {
                val p = pos.board[sq]
                if (p == 0 || sq == dragFrom || sq == sliding) continue
                val w = wave(sq, 0.12f)
                drawPiece(p, topLeft(sq, side) - Offset(0f, (1f - w) * side * 0.7f), side, alpha = w)
            }
            if (shatter.value < 1f && shardAt >= 0) drawShards(shard, topLeft(shardAt, side), side, shatter.value, shardAt)
            // where it can go: dots on empty squares, rings around pieces it can take
            for (t in targets) {
                val ctr = topLeft(t, side) + Offset(side / 2, side / 2)
                if (pos.board[t] != 0) drawCircle(Color.Black.copy(alpha = 0.16f), side * 0.44f, ctr, style = Stroke(side * 0.08f))
                else drawCircle(Color.Black.copy(alpha = 0.16f), side * 0.16f, ctr)
            }
            if (sliding >= 0 && last != null) {
                val a = topLeft(Chess.from(last), side); val b = topLeft(sliding, side)
                drawPiece(pos.board[sliding], a + (b - a) * slide.value, side)
            }
            if (dragFrom >= 0) {
                val p = pos.board[dragFrom]
                if (p != 0) {
                    val s = side * 1.15f
                    drawPiece(p, dragAt - Offset(s / 2, s * 0.75f), s)
                }
            }
        }
        promo?.let { (from, to) ->
            PromoPicker(ChessGame.youBlack, onPick = { kind ->
                promo = null
                ChessGame.pos.legal().firstOrNull { Chess.from(it) == from && Chess.dest(it) == to && Chess.promo(it) == kind }?.let { haptic(); ChessGame.play(it) }
            }, onCancel = { promo = null })
        }
    }
}

@Composable
private fun PromoPicker(black: Boolean, onPick: (Int) -> Unit, onCancel: () -> Unit) {
    val c = Oc.c
    Box(Modifier.fillMaxSize().background(c.scrim.copy(alpha = 0.45f)).tap(scale = 1f) { onCancel() }, contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(Oc.round(16.dp)).background(c.surface).border(1.dp, c.border, Oc.round(16.dp)).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(Chess.QUEEN, Chess.ROOK, Chess.BISHOP, Chess.KNIGHT).forEach { k ->
                Box(Modifier.size(60.dp).clip(Oc.round(12.dp)).background(c.surfaceHigh).tap { onPick(k) }) {
                    Canvas(Modifier.fillMaxSize()) { drawPiece(k or (if (black) Chess.BLACK else 0), Offset.Zero, size.width) }
                }
            }
        }
    }
}

// ---------- the rows around the board ----------

/** A player's strip above or below the board, as on chess.com: a picture, the name, what they took. */
@Composable
private fun PlayerStrip(you: Boolean) {
    val c = Oc.c
    ChessGame.version
    // what the rival says sits in its strip for a few seconds, in place of what it took: never over the board
    val line = ChessGame.line
    var said by remember { mutableStateOf("") }
    if (!you) LaunchedEffect(line, ChessGame.talk) {
        if (!ChessGame.talk || line.isEmpty()) { said = ""; return@LaunchedEffect }
        said = line
        kotlinx.coroutines.delay(6000)
        said = ""
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(Oc.round(8.dp)).background(c.surfaceHigh), contentAlignment = Alignment.Center) {
            if (you) {
                val photo = remember { Graph.prefs.avatarPath.takeIf { it.isNotBlank() }?.let { runCatching { android.graphics.BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() } }
                if (photo != null) androidx.compose.foundation.Image(photo, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                else Ico(Ic.User, tint = c.textDim, size = 24.dp)
            } else {
                val mood = when (ChessGame.mood) {
                    "happy" -> CloudMood.Happy; "angry" -> CloudMood.Angry; "surprised" -> CloudMood.Surprised
                    else -> if (ChessGame.thinking) CloudMood.Drowsy else CloudMood.Idle
                }
                Canvas(Modifier.size(width = 32.dp, height = 19.dp)) { drawIconCloud(0f, 0f, size.width, mood, 0f, 0f, c.bg) }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val name = if (you) Graph.prefs.userName.ifBlank { I18n.t("You") } else rivalName()
                Txt(name, size = 15.sp, weight = FontWeight.SemiBold, maxLines = 1, raw = true, modifier = Modifier.weight(1f, fill = false))
                if (!you && ChessGame.rival == "engine") {
                    Spacer(Modifier.width(6.dp))
                    Txt(LEVELS[(ChessGame.level - 1).coerceIn(0, 4)].first, size = 13.sp, color = c.textDim, maxLines = 1)
                }
            }
            AnimatedContent(said, label = "said", transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(90)) }) { t ->
                if (t.isEmpty()) Captured(byYou = you)
                else Txt(t, size = 13.sp, lineHeight = 17.sp, maxLines = 2, raw = true, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (!you && ChessGame.thinking) Spinner(16.dp, color = c.textDim, stroke = 2.dp)
        // whose turn it is: a small dot by the one to move
        if (!ChessGame.finished && !(!you && ChessGame.thinking) && (ChessGame.pos.black == ChessGame.youBlack) == you)
            Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.accent))
    }
}

/** The pieces one side took, smallest first, and how much material it is ahead. */
@Composable
private fun Captured(byYou: Boolean) {
    val c = Oc.c
    ChessGame.version
    val board = ChessGame.pos.board
    val takenColor = if (byYou) !ChessGame.youBlack else ChessGame.youBlack   // whose pieces this side took
    val full = mapOf(Chess.PAWN to 8, Chess.KNIGHT to 2, Chess.BISHOP to 2, Chess.ROOK to 2, Chess.QUEEN to 1)
    fun left(black: Boolean, k: Int) = board.count { it != 0 && Chess.kind(it) == k && Chess.isBlack(it) == black }
    val taken = full.flatMap { (k, n) -> List((n - left(takenColor, k)).coerceAtLeast(0)) { k } }
    fun material(black: Boolean) = board.sumOf { if (it != 0 && Chess.isBlack(it) == black) Chess.worth(Chess.kind(it)) else 0 }
    val lead = material(!takenColor) - material(takenColor)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (taken.isNotEmpty()) Canvas(Modifier.size(width = (taken.size * 11 + 8).dp, height = 18.dp)) {
            val s = size.height
            taken.forEachIndexed { i, k -> drawPiece(k or (if (takenColor) Chess.BLACK else 0), Offset(i * 11.dp.toPx(), 0f), s) }
        }
        if (lead > 0) Txt("+$lead", size = 12.sp, color = c.textDim, raw = true, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun MoveList(v: Int) {
    val c = Oc.c
    val scroll = rememberScrollState()
    val sans = remember(v) { ChessGame.sans.toList() }
    LaunchedEffect(sans.size) { scroll.animateScrollTo(scroll.maxValue) }
    if (sans.isEmpty()) {
        Txt(if (ChessGame.youBlack) "You play black" else "You play white", size = 13.sp, color = c.textDim, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        return
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        sans.chunked(2).forEachIndexed { i, pair ->
            Txt("${i + 1}.", size = 13.sp, color = c.textDim, raw = true)
            Spacer(Modifier.width(4.dp))
            pair.forEachIndexed { j, s ->
                val lastOne = i * 2 + j == sans.size - 1
                Txt(
                    s, size = 13.sp, weight = if (lastOne) FontWeight.SemiBold else null, raw = true,
                    modifier = Modifier.clip(Oc.round(6.dp)).background(if (lastOne) c.surfaceHigh else Color.Transparent).padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
        }
    }
}

@Composable
private fun Controls(onNew: () -> Unit, onHistory: () -> Unit) {
    ChessGame.version
    val talk = ChessGame.talk
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ControlBtn(Ic.Undo, "Undo", enabled = ChessGame.moves.isNotEmpty(), modifier = Modifier.weight(1f)) { ChessGame.takeBack() }
        ControlBtn(Ic.Flag, "Resign", enabled = !ChessGame.finished && ChessGame.moves.isNotEmpty(), modifier = Modifier.weight(1f)) { ChessGame.resign() }
        ControlBtn(if (talk) Ic.Chat else Ic.ChatOff, if (talk) "Talk on" else "Quiet", enabled = true, modifier = Modifier.weight(1f)) { ChessGame.talkOn(!talk) }
        ControlBtn(Ic.Clock, "History", enabled = true, modifier = Modifier.weight(1f)) { onHistory() }
        ControlBtn(Ic.Plus, "New game", enabled = true, primary = true, modifier = Modifier.weight(1f)) { onNew() }
    }
}

@Composable
private fun ControlBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val c = Oc.c
    val fg = when { primary -> c.bg; enabled -> c.text; else -> c.textDim.copy(alpha = 0.5f) }
    Column(
        modifier.clip(Oc.round(14.dp)).background(if (primary) c.accent else c.surface).border(1.dp, if (primary) c.accent else c.border, Oc.round(14.dp))
            .tap(enabled = enabled, onClick = onClick).padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Ico(icon, tint = fg, size = 20.dp)
        Spacer(Modifier.height(3.dp))
        Txt(label, size = 12.sp, color = fg, maxLines = 1)
    }
}

/**
 * The end of a game, over the whole screen: the king that lost tips over (yours or the rival's; at a draw
 * both stand), a big word, what the game was like, and what next.
 */
@Composable
private fun ResultPage(onBoard: () -> Unit, onNew: () -> Unit) {
    val c = Oc.c
    val end = ChessGame.over
    val outcome = ChessGame.outcome()
    val (title, why) = when (outcome) {
        "win" -> "Victory" to "Checkmate"
        "loss" -> "Defeat" to "Checkmate"
        "resigned" -> "You resigned" to "The rival takes it"
        else -> "Draw" to when (end) {
            Chess.End.Stalemate -> "Stalemate"
            Chess.End.FiftyMoves -> "50 moves without a capture"
            Chess.End.Repetition -> "The same position three times"
            Chess.End.Material -> "Not enough pieces to mate"
            else -> "The game is over"
        }
    }
    val tip = remember { Animatable(0f) }
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { rise.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }
        delay(220)
        tip.animateTo(1f, tween(620, easing = androidx.compose.animation.core.CubicBezierEasing(0.5f, 0f, 0.9f, 0.6f)))
        tip.animateTo(0.95f, tween(90)); tip.animateTo(1f, tween(110))   // it lands and rocks once
    }
    val yourKing = Chess.KING or (if (ChessGame.youBlack) Chess.BLACK else 0)
    val theirKing = Chess.KING or (if (ChessGame.youBlack) 0 else Chess.BLACK)
    Column(
        Modifier.fillMaxSize().background(c.bg).tap(scale = 1f) {}.navigationBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(width = 240.dp, height = 120.dp)) {
            val s = size.height * 0.9f
            val floor = size.height
            drawLine(c.border, Offset(0f, floor - 1f), Offset(size.width, floor - 1f), 1.dp.toPx())
            if (outcome == "draw") {
                drawPiece(yourKing, Offset(size.width / 2 - s * 0.95f, floor - s), s)
                drawPiece(theirKing, Offset(size.width / 2 - s * 0.05f, floor - s), s)
            } else {
                val fallen = if (outcome == "win") theirKing else yourKing
                // it tips over the corner of its base, sliding a little, and lies on its side on the floor
                val x = size.width / 2 - s / 2 + s * 0.4f * tip.value
                rotate(-90f * tip.value, pivot = Offset(x + s * 0.2f, floor)) { drawPiece(fallen, Offset(x, floor - s), s) }
            }
        }
        Spacer(Modifier.height(28.dp))
        Box(Modifier.graphicsLayer { alpha = rise.value; translationY = (1f - rise.value) * 24.dp.toPx() }) {
            Txt(title, size = 40.sp, weight = FontWeight.SemiBold, align = TextAlign.Center)
        }
        Spacer(Modifier.height(4.dp))
        Txt(why, size = 15.sp, color = c.textDim, align = TextAlign.Center)
        Spacer(Modifier.height(28.dp))

        // the game in three numbers
        val entry = ChessGame.games.firstOrNull { it.id == ChessGame.current }
        val minutes = entry?.let { ((it.updated - it.started) / 60_000).coerceAtLeast(1) } ?: 1
        val board = ChessGame.pos.board
        fun material(black: Boolean) = board.sumOf { if (it != 0 && Chess.isBlack(it) == black) Chess.worth(Chess.kind(it)) else 0 }
        val lead = material(ChessGame.youBlack) - material(!ChessGame.youBlack)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(Oc.round(16.dp)).border(1.dp, c.border, Oc.round(16.dp))) {
            ResultStat("${(ChessGame.moves.size + 1) / 2}", "moves", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
            ResultStat("$minutes", "minutes", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
            ResultStat(if (lead > 0) "+$lead" else "$lead", "material", Modifier.weight(1f))
        }
        if (ChessGame.talk && ChessGame.line.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val face = if (outcome == "win") CloudMood.Angry else if (outcome == "draw") CloudMood.Idle else CloudMood.Happy
                Canvas(Modifier.size(width = 34.dp, height = 20.dp)) { drawIconCloud(0f, 0f, size.width, face, 0f, 0f, c.bg) }
                Spacer(Modifier.width(10.dp))
                Txt(ChessGame.line, size = 14.sp, color = c.textDim, raw = true, maxLines = 2)
            }
        }
        Spacer(Modifier.height(28.dp))
        Box(
            Modifier.fillMaxWidth().clip(Oc.round(16.dp)).background(c.accent).tap {
                ChessGame.newGame(ChessGame.youBlack, ChessGame.rival, ChessGame.level); onBoard()
            }.padding(vertical = 15.dp),
            contentAlignment = Alignment.Center,
        ) { Txt("Rematch", size = 16.sp, color = c.bg, weight = FontWeight.SemiBold) }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).clip(Oc.round(14.dp)).border(1.dp, c.border, Oc.round(14.dp)).tap { onNew() }.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                Txt("New game", size = 14.sp)
            }
            Box(Modifier.weight(1f).clip(Oc.round(14.dp)).border(1.dp, c.border, Oc.round(14.dp)).tap { onBoard() }.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                Txt("Look at the board", size = 14.sp)
            }
        }
    }
}

@Composable
private fun ResultStat(value: String, label: String, modifier: Modifier) {
    Column(modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Txt(value, size = 22.sp, weight = FontWeight.SemiBold, raw = true)
        Txt(label, size = 12.sp, color = Oc.c.textDim)
    }
}

// ---------- the history ----------

/** Every game kept: open one to play on or look at, or delete it. */
@Composable
private fun HistoryPage(onClose: () -> Unit, onNew: () -> Unit) {
    val c = Oc.c
    val games = ChessGame.games
    Column(Modifier.fillMaxSize().background(c.bg).tap(scale = 1f) {}.navigationBarsPadding()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("Games", size = 24.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (ChessGame.hasGame) Box(Modifier.size(40.dp).clip(Oc.round(20.dp)).tap { onClose() }, contentAlignment = Alignment.Center) { Ico(Ic.Close, tint = c.textDim, size = 22.dp) }
        }
        if (games.isEmpty()) Txt("No games yet", size = 14.sp, color = c.textDim, modifier = Modifier.padding(horizontal = 16.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // a deleted game folds away before the list closes the gap
            val leaving = remember { androidx.compose.runtime.mutableStateListOf<String>() }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            games.forEach { g ->
                androidx.compose.runtime.key(g.id) {
                    androidx.compose.animation.AnimatedVisibility(
                        g.id !in leaving,
                        enter = androidx.compose.animation.EnterTransition.None,
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(app.ocmobile.ui.theme.Mo.TAP, easing = app.ocmobile.ui.theme.Mo.Out)) +
                            androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(app.ocmobile.ui.theme.Mo.MEDIUM, easing = app.ocmobile.ui.theme.Mo.Out)),
                    ) {
                        HistoryRow(g, g.id == ChessGame.current, { ChessGame.open(g.id); onClose() }) {
                            leaving += g.id
                            scope.launch { kotlinx.coroutines.delay(app.ocmobile.ui.theme.Mo.MEDIUM.toLong()); ChessGame.delete(g.id); leaving -= g.id }
                        }
                    }
                }
            }
        }
        Box(
            Modifier.padding(16.dp).fillMaxWidth().clip(Oc.round(16.dp)).background(c.accent).tap { onNew() }.padding(vertical = 15.dp),
            contentAlignment = Alignment.Center,
        ) { Txt("New game", size = 16.sp, color = c.bg, weight = FontWeight.SemiBold) }
    }
}

@Composable
private fun HistoryRow(g: ChessEntry, now: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val c = Oc.c
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) { if (sure) { delay(3000); sure = false } }
    val board = remember(g.id, g.moves.size) { Chess.Position().also { p -> g.moves.forEach { u -> p.parse(u)?.let(p::play) } }.board.copyOf() }
    Row(
        Modifier.fillMaxWidth().clip(Oc.round(16.dp)).background(if (now) c.surfaceHigh else c.surface).border(1.dp, c.border, Oc.round(16.dp))
            .tap(scale = 0.98f) { onOpen() }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(64.dp).clip(Oc.round(8.dp))) { drawMiniBoard(board, g.black, c.surface, c.accent) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(rivalLabel(g.rival, g.level), size = 15.sp, weight = FontWeight.SemiBold, maxLines = 1, raw = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (word, color) = when (g.result) {
                    "win" -> "Victory" to c.accent
                    "loss" -> "Defeat" to c.text
                    "resigned" -> "You resigned" to c.text
                    "draw" -> "Draw" to c.text
                    else -> (if (now) "On the board" else "Not finished") to c.textDim
                }
                Txt(word, size = 13.sp, color = color, weight = FontWeight.Medium)
                Spacer(Modifier.width(8.dp))
                Txt(I18n.t("%d moves").format((g.moves.size + 1) / 2), size = 13.sp, color = c.textDim, raw = true)
            }
            Txt(java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale(I18n.code)).format(java.util.Date(g.updated)), size = 12.sp, color = c.textDim, raw = true)
        }
        if (sure) Box(Modifier.clip(Oc.round(10.dp)).background(c.danger).tap { onDelete() }.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Txt("Delete", size = 13.sp, color = Color.White, weight = FontWeight.Medium)
        } else Box(Modifier.size(40.dp).clip(Oc.round(20.dp)).tap { sure = true }, contentAlignment = Alignment.Center) {
            Ico(Ic.Trash, tint = c.textDim, size = 20.dp)
        }
    }
}

/** A small board with the pieces where a game stands, for the history and the mini game page. */
internal fun DrawScope.drawMiniBoard(board: IntArray, flip: Boolean, surface: Color, accent: Color) {
    val side = size.width / 8f
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(accent.toArgb(), it) }
    val tint = if (hsv[1] < 0.2f) Color(0xFF6F7886) else accent
    val base = Color(0xFFE8E8E2)
    val light = lerp(base, tint, 0.13f); val dark = lerp(base, tint, 0.56f)
    for (sq in 0 until 64) {
        val col = if (flip) 7 - Chess.file(sq) else Chess.file(sq)
        val row = if (flip) Chess.rank(sq) else 7 - Chess.rank(sq)
        val tl = Offset(col * side, row * side)
        drawRect(if ((Chess.file(sq) + Chess.rank(sq)) % 2 == 1) light else dark, tl, Size(side + 0.5f, side + 0.5f))
        if (board[sq] != 0) drawPiece(board[sq], tl, side)
    }
}

internal fun rivalLabel(rival: String, level: Int): String {
    if (rival == "engine") return "Eliane, " + I18n.t(LEVELS[(level - 1).coerceIn(0, 4)].first).lowercase()
    return Graph.catalog.provider(rival.substringBefore('/'))?.models?.get(rival.substringAfter('/'))?.name?.takeIf { it.isNotBlank() } ?: rival.substringAfter('/')
}

private val LEVELS = listOf(
    "Beginner" to "Makes lots of mistakes",
    "Casual" to "Plays like a hobbyist",
    "Club player" to "Spots simple traps",
    "Strong" to "Calculates a few moves ahead",
    "Max" to "No mercy",
)

private fun rivalName(): String {
    val r = ChessGame.rival
    if (r == "engine") return "Eliane"
    val (pid, mid) = r.split('/', limit = 2).let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
    return Graph.catalog.provider(pid)?.models?.get(mid)?.name?.takeIf { it.isNotBlank() } ?: mid
}

// ---------- a new game ----------

/** A new game on its own page: who you play against, how strong, which color, talk or not. */
@Composable
private fun NewGamePage(onClose: () -> Unit, onDone: () -> Unit) {
    val c = Oc.c
    val providers by Graph.catalog.providers.collectAsState()
    var side by remember { mutableStateOf(if (ChessGame.youBlack) "black" else "white") }
    var engine by remember { mutableStateOf(ChessGame.rival == "engine") }
    var level by remember { mutableIntStateOf(ChessGame.level) }
    var model by remember { mutableStateOf(ChessGame.rival.takeIf { it != "engine" }) }
    var talk by remember { mutableStateOf(ChessGame.talk) }
    val ready = engine || model != null

    Column(Modifier.fillMaxSize().background(c.bg).tap(scale = 1f) {}.navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(Modifier.padding(top = 4.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt("New game", size = 24.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (ChessGame.hasGame) Box(Modifier.size(40.dp).clip(Oc.round(20.dp)).tap { onClose() }, contentAlignment = Alignment.Center) {
                    Ico(Ic.Close, tint = c.textDim, size = 22.dp)
                }
            }

            Label("Rival")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChoiceCard("Eliane", "Built-in engine, answers at once", engine, Modifier.weight(1f), { engine = true }) {
                    Canvas(Modifier.size(width = 34.dp, height = 20.dp)) { drawIconCloud(0f, 0f, size.width, CloudMood.Happy, 0f, 0f, c.bg) }
                }
                ChoiceCard("AI model", "Thinks longer, talks better", !engine, Modifier.weight(1f), { engine = false }) {
                    Ico(Ic.Chat, tint = c.text, size = 24.dp)
                }
            }

            Spacer(Modifier.height(22.dp))
            if (engine) {
                Label("Difficulty")
                Column(Modifier.fillMaxWidth().clip(Oc.round(14.dp)).border(1.dp, c.border, Oc.round(14.dp))) {
                    LEVELS.forEachIndexed { i, (name, what) ->
                        val on = level == i + 1
                        Row(
                            Modifier.fillMaxWidth().background(if (on) c.surfaceHigh else Color.Transparent).tap(scale = 1f) { level = i + 1 }.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(26.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (on) c.text else c.surface), contentAlignment = Alignment.Center) {
                                Txt("${i + 1}", size = 13.sp, color = if (on) c.bg else c.textDim, weight = FontWeight.SemiBold, raw = true)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Txt(name, size = 15.sp, weight = if (on) FontWeight.SemiBold else null)
                                Txt(what, size = 12.sp, color = c.textDim)
                            }
                            if (on) Ico(Ic.Check, tint = c.text, size = 18.dp)
                        }
                    }
                }
            } else {
                Label("Model")
                val all = providers.flatMap { p -> p.models.values.map { "${p.id}/${it.id}" to (it.name.ifBlank { it.id }) } }
                if (all.isEmpty()) Txt("No models yet: connect a provider in Settings.", size = 13.sp, color = c.textDim)
                else Column(
                    Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(Oc.round(14.dp)).border(1.dp, c.border, Oc.round(14.dp)).verticalScroll(rememberScrollState()),
                ) {
                    all.forEach { (key, name) ->
                        val on = key == model
                        Row(
                            Modifier.fillMaxWidth().background(if (on) c.surfaceHigh else Color.Transparent).tap(scale = 1f) { model = key }.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt(name, size = 14.sp, maxLines = 1, raw = true, modifier = Modifier.weight(1f))
                            if (on) Ico(Ic.Check, tint = c.text, size = 18.dp)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Txt("The model picks its moves itself. It is slower and plays worse than it talks.", size = 12.sp, color = c.textDim, lineHeight = 16.sp)
            }

            Spacer(Modifier.height(22.dp))
            Label("Your color")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("white" to "White", "random" to "Random", "black" to "Black").forEach { (id, label) ->
                    val on = side == id
                    Column(
                        Modifier.weight(1f).clip(Oc.round(14.dp)).background(if (on) c.surfaceHigh else c.surface)
                            .border(if (on) 2.dp else 1.dp, if (on) c.text else c.border, Oc.round(14.dp)).tap { side = id }.padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Canvas(Modifier.size(44.dp)) {
                            when (id) {
                                "white" -> drawPiece(Chess.KING, Offset.Zero, size.width)
                                "black" -> drawPiece(Chess.KING or Chess.BLACK, Offset.Zero, size.width)
                                else -> {
                                    // half white, half black
                                    clipRect(right = size.width / 2) { drawPiece(Chess.KING, Offset.Zero, size.width) }
                                    clipRect(left = size.width / 2) { drawPiece(Chess.KING or Chess.BLACK, Offset.Zero, size.width) }
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Txt(label, size = 13.sp, weight = if (on) FontWeight.SemiBold else null)
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth().clip(Oc.round(14.dp)).border(1.dp, c.border, Oc.round(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt("Talk during the game", size = 15.sp)
                    Txt("Eliane comments on your moves. You can turn it off during the game too.", size = 12.sp, color = c.textDim, lineHeight = 16.sp)
                }
                Spacer(Modifier.width(10.dp))
                OcSwitch(talk) { talk = it }
            }
            Spacer(Modifier.height(16.dp))
        }
        Box(
            Modifier.padding(16.dp).fillMaxWidth().clip(Oc.round(16.dp)).background(if (ready) c.accent else c.surfaceHigh).tap(enabled = ready) {
                val black = when (side) { "black" -> true; "white" -> false; else -> Math.random() < 0.5 }
                ChessGame.talkOn(talk)
                ChessGame.newGame(black, if (engine) "engine" else model!!, level)
                onDone()
            }.padding(vertical = 15.dp),
            contentAlignment = Alignment.Center,
        ) { Txt("Play", size = 16.sp, color = if (ready) c.bg else c.textDim, weight = FontWeight.SemiBold) }
    }
}

@Composable
private fun Label(text: String) {
    Txt(text, size = 13.sp, color = Oc.c.textDim, weight = FontWeight.Medium, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun ChoiceCard(title: String, sub: String, on: Boolean, modifier: Modifier, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val c = Oc.c
    Column(
        modifier.clip(Oc.round(16.dp)).background(if (on) c.surfaceHigh else c.surface)
            .border(if (on) 2.dp else 1.dp, if (on) c.text else c.border, Oc.round(16.dp)).tap(onClick = onClick).padding(14.dp),
    ) {
        Box(Modifier.height(28.dp), contentAlignment = Alignment.CenterStart) { icon() }
        Spacer(Modifier.height(8.dp))
        Txt(title, size = 15.sp, weight = FontWeight.SemiBold, maxLines = 1)
        Txt(sub, size = 12.sp, color = c.textDim, lineHeight = 16.sp)
    }
}

// ---------- the pieces ----------

/** The "celtic" set by Maurizio Monge (MIT, see assets/chess/LICENSE.txt), drawn from 200 px pictures. */
private object PieceArt {
    private val cache = HashMap<Int, androidx.compose.ui.graphics.ImageBitmap?>()
    fun of(p: Int): androidx.compose.ui.graphics.ImageBitmap? = cache.getOrPut(p) {
        val name = (if (Chess.isBlack(p)) "b" else "w") + " PNBRQK"[Chess.kind(p)]
        runCatching { Graph.app.assets.open("chess/$name.png").use { android.graphics.BitmapFactory.decodeStream(it).asImageBitmap() } }.getOrNull()
    }
}

/** A piece [s] pixels wide, top left corner at [at]. */
internal fun DrawScope.drawPiece(p: Int, at: Offset, s: Float, alpha: Float = 1f) {
    if (p == 0 || alpha <= 0f) return
    val img = PieceArt.of(p) ?: return
    drawImage(
        img, dstOffset = androidx.compose.ui.unit.IntOffset(at.x.roundToInt(), at.y.roundToInt()),
        dstSize = androidx.compose.ui.unit.IntSize(s.roundToInt(), s.roundToInt()), alpha = alpha, filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
    )
}

/**
 * A taken piece at [t] (0..1) of breaking apart: its picture cut into 6 × 6 blocks, Eliane's pixels, that burst
 * out from the middle, fall and fade. The same square always breaks the same way.
 */
private fun DrawScope.drawShards(p: Int, at: Offset, side: Float, t: Float, seed: Int) {
    val img = PieceArt.of(p) ?: return
    val n = 6
    val src = img.width / n
    val cell = side / n
    val rnd = java.util.Random(seed * 7919L + p)
    val e = 1f - (1f - t) * (1f - t)
    for (j in 0 until n) for (i in 0 until n) {
        val cx = (i + 0.5f) / n - 0.5f; val cy = (j + 0.5f) / n - 0.5f
        val vx = cx * 1.8f + (rnd.nextFloat() - 0.5f) * 0.8f
        val vy = cy * 1.8f - 0.9f + (rnd.nextFloat() - 0.5f) * 0.8f
        val x = at.x + i * cell + vx * side * e
        val y = at.y + j * cell + vy * side * e + 1.5f * side * t * t
        val s = cell * (1f - 0.3f * t)
        drawImage(
            img, srcOffset = androidx.compose.ui.unit.IntOffset(i * src, j * src), srcSize = androidx.compose.ui.unit.IntSize(src, src),
            dstOffset = androidx.compose.ui.unit.IntOffset(x.roundToInt(), y.roundToInt()), dstSize = androidx.compose.ui.unit.IntSize(s.roundToInt().coerceAtLeast(1), s.roundToInt().coerceAtLeast(1)),
            alpha = 1f - t * t, filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
        )
    }
}
