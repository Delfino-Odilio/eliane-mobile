package app.ocmobile.ui.components

import app.ocmobile.ui.theme.rememberSlowClock
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.ocmobile.Graph
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The Eliane look. The mascot is two glowing pink eyes on the dark blue sky, the same face as the
 * Eliane voice assistant: they follow the finger, blink, float and change shape with the mood.
 */

// ---------- mascot ----------

// icon geometry in its original units (box 748 × 428) kept for helpers and layouts
internal const val CW = 748f
internal const val CH = 428f
private val WHITE = Color(0xFFFFFFFF)
private val GREY = Color(0xFFBABABC)
internal val INK = Color(0xFF18181A)

// Eliane palette
internal val EYE_GLOW = Color(0xFFFF3FA4)
internal val EYE_MID = Color(0xFFFFB3D9)
internal val EYE_DARK = Color(0xFFFF2D8F)
internal val ELIANE_BG = Color(0xFF050B18)

enum class CloudMood { Idle, Happy, Angry, Sleep, Love, Wink, Surprised, Dizzy, Drowsy }

/**
 * Draws Eliane's two glowing pink eyes centered at [cx], [cy] with size [R] (like index.html:
 * R = min(W * .13, H * .2)). [lookX]/[lookY] are -1..1, [blink] 0..1 closes the eyes, [cut] is
 * the background color used to carve the happy arc.
 */
internal fun DrawScope.drawEyes(
    cx: Float, cy: Float, R: Float, mood: CloudMood, lookX: Float, lookY: Float = 0f, blink: Float = 0f,
    cut: Color = ELIANE_BG, level: Float = 0f, talk: Boolean = false,
) {
    val gap = R * 1.9f
    val lx = lookX.coerceIn(-1.2f, 1.2f) * R * 0.8f
    val ly = lookY.coerceIn(-1.2f, 1.2f) * R * 0.8f
    val pulse = 1f + level * (if (talk) 0.45f else 0.3f)
    for (i in 0..1) {
        val x = cx + (if (i == 0) -gap else gap) + lx
        // per-mood shape, following index.html expressions
        var w = 1f
        var o = 1f
        var dy = 0f
        var arc = 0f
        var tilt = 0f
        when (mood) {
            CloudMood.Idle -> {}
            CloudMood.Surprised -> { w = 1.25f; o = 1.4f }
            CloudMood.Happy -> { arc = 1f }
            CloudMood.Love -> { w = 1.1f; o = 1.1f; arc = 1f }
            CloudMood.Wink -> if (i == 0) arc = 1f
            CloudMood.Angry -> { o = 0.72f; tilt = if (i == 0) -14f else 14f; dy = if (i == 0) 0.08f else -0.08f }
            CloudMood.Drowsy -> o = 0.5f
            CloudMood.Sleep -> o = 0.08f
            CloudMood.Dizzy -> { o = 0f }
        }
        val y = cy + ly + dy * R
        val rx = R * w * pulse
        var ry = R * o * pulse
        if (blink > 0.02f) ry *= (1f - blink * 0.92f)
        ry = max(R * 0.07f, ry)
        if (mood == CloudMood.Dizzy) {
            // dizzy: a pink "x" for each eye
            val s = R * 0.66f
            val sw = (R * 0.28f).coerceAtLeast(1.5f)
            for (k in -1..1 step 2) {
                drawLine(EYE_GLOW.copy(alpha = 0.25f), Offset(x - s, y - k * s), Offset(x + s, y + k * s), sw * 2.4f, StrokeCap.Round)
                drawLine(EYE_DARK, Offset(x - s, y - k * s), Offset(x + s, y + k * s), sw, StrokeCap.Round)
            }
            continue
        }
        // glow halo: a few soft pink ovals behind the eye
        val halo = (0.14f + level * 0.2f)
        val gy = max(ry, R * 0.22f)
        drawOval(EYE_GLOW.copy(alpha = halo * 0.32f), Offset(x - rx * 2.5f, y - gy * 2.5f), Size(rx * 5f, gy * 5f))
        drawOval(EYE_GLOW.copy(alpha = halo * 0.55f), Offset(x - rx * 1.85f, y - gy * 1.85f), Size(rx * 3.7f, gy * 3.7f))
        drawOval(EYE_GLOW.copy(alpha = halo * 0.85f), Offset(x - rx * 1.35f, y - gy * 1.35f), Size(rx * 2.7f, gy * 2.7f))
        // the eye itself: radial gradient white → pale pink → hot pink
        val brush = Brush.radialGradient(
            0f to Color.White, 0.45f to EYE_MID, 1f to EYE_DARK,
            center = Offset(x - rx * 0.25f, y - ry * 0.3f), radius = max(rx, ry).coerceAtLeast(1f),
        )
        rotate(tilt, Offset(x, y)) {
            drawOval(brush, Offset(x - rx, y - ry), Size(rx * 2f, ry * 2f))
            if (arc > 0.02f) {
                // joy: the background color cuts the lower half, leaving an upward arc
                val ay = y + ry * (2.2f - 1.55f * arc)
                drawOval(cut, Offset(x - rx * 1.3f, ay - ry * 1.15f), Size(rx * 2.6f, ry * 2.3f))
            }
        }
    }
}

/**
 * Two glowing eyes in a box [w] wide (height by proportion), top left corner at [x], [y].
 * [eyeDx] is a sideways glance (share of width), [blink] 0..1 how closed the eyes are.
 * [eye] is the background color used to cut the happy arcs; [outline]/[body]/[shade] are kept
 * for compatibility with older call sites and ignored.
 */
internal fun DrawScope.drawIconCloud(
    x: Float, y: Float, w: Float, mood: CloudMood, eyeDx: Float, blink: Float, eye: Color,
    eyeDy: Float = 0f, outline: Color? = null, body: Color = WHITE, shade: Color = GREY,
    level: Float = 0f, talk: Boolean = false,
) {
    val h = w * CH / CW
    val R = minOf(w * 0.13f, h * 0.2f)
    val cx = x + w / 2f
    val cy = y + h * 0.47f
    val lookX = if (R > 0f) eyeDx * w / (R * 0.8f) else 0f
    val lookY = if (R > 0f) eyeDy * w / (R * 0.8f) else 0f
    drawEyes(cx, cy, R, mood, lookX, lookY, blink, cut = eye, level = level, talk = talk)
}

/**
 * Step counter: jerky motion, redrawn only a few times a second. Read it while drawing (not in composition),
 * so a tick redraws the canvas and recomposes nothing. Stands still with motion off or the app in the background.
 */
@Composable
private fun rememberSteps(periodMs: Long): androidx.compose.runtime.State<Int> {
    val n = remember { mutableIntStateOf(0) }
    if (app.ocmobile.ui.theme.rememberMotionEnabled()) app.ocmobile.ui.theme.WhileStarted(periodMs) { while (true) { delay(periodMs); n.intValue++ } }
    return n
}

/** The mascot's endless idle motion: blinking, looking around, floating. Null with motion off: a still frame. */
private class IdleMotion(private val clock: androidx.compose.runtime.State<Float>) {
    private fun ms(period: Int) = ((clock.value * 1000f) % period)
    private fun ease(f: Float) = androidx.compose.animation.core.FastOutSlowInEasing.transform(f.coerceIn(0f, 1f))
    /** 1 for a moment every 4.4 seconds. */
    val blink: Float get() = if (ms(4400) in 4140f..4300f) 1f else 0f
    /** Looks around rarely and calmly: every 12 seconds to the left, then right, and back. */
    val look: Float get() {
        val m = ms(12000)
        return when {
            m < 6000f -> 0f
            m < 6400f -> -ease((m - 6000f) / 400f)
            m < 7600f -> -1f
            m < 8200f -> -1f + 2f * ease((m - 7600f) / 600f)
            m < 9400f -> 1f
            m < 9800f -> 1f - ease((m - 9400f) / 400f)
            else -> 0f
        }
    }
    /** Up and down over 2.6 seconds each way. */
    val bob: Float get() { val p = ms(5200) / 2600f; return if (p <= 1f) ease(p) else ease(2f - p) }
}

@Composable
private fun rememberIdleMotion(): IdleMotion {
    val clock = rememberSlowClock(30)
    return remember { IdleMotion(clock) }
}

/**
 * Eliane's mascot: two glowing pink eyes. They float, blink, now and then look around; [watching]
 * means they look down at the input while someone types. While thinking, the eyes orbit and
 * pixel rain falls under them.
 *
 * You can play with them:
 * - tap: they cheer and bounce; two in a row: a wink; five: angry and shake;
 * - hold: they fall asleep ("z" float up); tap a sleeping one: they wake wide open;
 * - pet them (move a finger back and forth): happy arcs, hearts float up;
 * - pull and release: they stretch after the finger and spring back, the eyes follow the finger;
 * - flick up: they jump;
 * - shake the phone: dizzy ("x" eyes); tilt it: they look toward the tilt;
 * - leave them alone for long: first drowsy, then asleep by themselves; at night drowsy.
 */
@Composable
fun PixelCloud(modifier: Modifier, thinking: Boolean = false, interactive: Boolean = true, watching: Boolean = false, onReact: ((String) -> Unit)? = null, cue: Any? = null) {
    val c = Oc.c
    val vibrate = rememberHaptic()
    // it never buzzes from the background (a plug-in, a pocket): only while the app is in front
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val haptic = { if (Graph.prefs.mascotHaptics && life.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) vibrate() }
    val scope = rememberCoroutineScope()
    var mood by remember { mutableStateOf(CloudMood.Idle) }
    val taps = remember { ArrayDeque<Long>() }
    var calmJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val squash = remember { Animatable(1f) }
    val shake = remember { Animatable(0f) }
    val pullX = remember { Animatable(0f) }
    val pullY = remember { Animatable(0f) }
    val jump = remember { Animatable(0f) }
    var touchLook by remember { mutableStateOf<Offset?>(null) }   // where to look while a finger is on the eyes (-1..1)
    var tilt by remember { mutableStateOf(0f) }
    var lastTouch by remember { mutableStateOf(System.currentTimeMillis()) }
    val hearts = remember { androidx.compose.runtime.mutableStateListOf<Bit>() }   // hearts, notes, stars, drops, "?"
    val flip = remember { Animatable(1f) }       // spinning around
    val dartX = remember { Animatable(0f) }      // eyes darting / looking up
    val dartY = remember { Animatable(0f) }
    var lastTapKind by remember { mutableIntStateOf(-1) }
    var upside by remember { mutableStateOf(false) }
    var lowBattery by remember { mutableStateOf(false) }
    val holiday = Holiday.chosen()
    val prefs = Graph.prefs
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var clock by remember { mutableStateOf(0L) }
    fun calm(ms: Long) {
        // an interrupted reaction must not leave the eyes off to the side or the mascot turned around
        if (calmJob?.isActive == true) scope.launch { dartX.snapTo(0f); dartY.snapTo(0f); flip.snapTo(1f) }
        calmJob?.cancel(); calmJob = scope.launch { delay(ms); mood = CloudMood.Idle }
    }
    fun set(m: CloudMood, ms: Long) { mood = m; calm(ms) }
    fun boing(depth: Float = 0.84f) = scope.launch { squash.snapTo(depth); squash.animateTo(1f, spring(0.4f, 600f)) }
    fun wobble(amp: Float) = scope.launch {
        shake.snapTo(0f)
        listOf(amp, -amp, amp * 0.7f, -amp * 0.7f, amp * 0.3f, 0f).forEach { shake.animateTo(it, tween(45)) }
    }
    fun heart(x: Float = 0.2f + Math.random().toFloat() * 0.6f) { hearts.add(Bit('h', x, System.currentTimeMillis())) }
    fun bit(kind: Char, x: Float, delayMs: Long = 0) { hearts.add(Bit(kind, x, System.currentTimeMillis() + delayMs)) }
    // one tap: a different reaction each time, never the same one twice in a row
    fun tapReaction() {
        onReact?.invoke("tap")
        var kind: Int
        do kind = (0..9).random() while (kind == lastTapKind)
        lastTapKind = kind
        calmJob?.cancel()
        calmJob = scope.launch {
            when (kind) {
                // cheers and bounces
                0 -> { mood = CloudMood.Happy; boing(); delay(1000) }
                // hops
                1 -> { mood = CloudMood.Happy; jump.animateTo(-0.28f, tween(110)); jump.animateTo(0f, tween(110)); boing(0.82f); delay(700) }
                // spins around
                2 -> { mood = CloudMood.Surprised; flip.animateTo(-1f, tween(140)); flip.animateTo(1f, tween(140)); boing(0.9f); mood = CloudMood.Happy; delay(600) }
                // dances to notes
                3 -> { mood = CloudMood.Happy; bit('n', 0.75f); bit('n', 0.25f, 260)
                    repeat(2) { shake.animateTo(0.035f, tween(90)); shake.animateTo(-0.035f, tween(90)) }; shake.animateTo(0f, tween(60)); delay(500) }
                // hums
                4 -> { mood = CloudMood.Happy; bit('n', 0.7f); bit('n', 0.45f, 220); bit('n', 0.8f, 440); delay(1200) }
                // sparkles around, eyes wider
                5 -> { mood = CloudMood.Surprised; listOf(0.05f, 0.95f, 0.5f, 0.2f, 0.8f).forEachIndexed { i, x -> bit('s', x, i * 70L) }; boing(0.9f); delay(800) }
                // eyes dart back and forth
                6 -> { mood = CloudMood.Idle; listOf(-1f, 1f, -1f, 0f).forEach { dartX.animateTo(it, tween(90)); delay(60) } }
                // peekaboo: closes and pops open its eyes
                7 -> { mood = CloudMood.Sleep; delay(320); mood = CloudMood.Surprised; boing(0.8f); delay(600) }
                // sneezes a little rain
                8 -> { mood = CloudMood.Sleep; delay(180); mood = CloudMood.Angry; boing(0.75f)
                    shake.animateTo(0.04f, tween(50)); shake.animateTo(0f, tween(80))
                    listOf(0.25f, 0.45f, 0.65f, 0.35f, 0.55f).forEachIndexed { i, x -> bit('d', x, i * 40L) }; delay(500) }
                // wonders: "?" and a look up
                else -> { mood = CloudMood.Idle; bit('q', 0.82f); dartY.animateTo(-1f, tween(120)); dartX.animateTo(0.6f, tween(120)); delay(900); dartX.animateTo(0f, tween(120)); dartY.animateTo(0f, tween(120)) }
            }
            mood = CloudMood.Idle
        }
    }

    // a cue from outside (a new tour page): answers with a random reaction, like a tap
    LaunchedEffect(cue) {
        if (cue == "beta-wink") {
            // final beta welcome: Eliane winks with one eye, calmly, while the popup is open
            while (true) { mood = CloudMood.Wink; delay(1100); mood = CloudMood.Idle; delay(900) }
        } else if (cue != null) { delay(250); tapReaction() }
    }
    // the agent finished: a happy hop; an error: eyes down and a small settle
    val outcome = MascotSignals.outcome
    val hop = app.ocmobile.ui.theme.rememberMotionEnabled()
    LaunchedEffect(outcome) {
        if (outcome == null || !interactive || System.currentTimeMillis() - outcome.at > 3000) return@LaunchedEffect
        calmJob?.cancel()
        if (outcome.ok) {
            mood = CloudMood.Happy
            if (hop) { jump.animateTo(-0.22f, tween(110)); jump.animateTo(0f, tween(110)); boing(0.85f) }
            delay(900)
        } else {
            mood = CloudMood.Drowsy
            if (hop) boing(0.93f)
            delay(1200)
        }
        mood = CloudMood.Idle
    }
    // hearts float up for ~0.9 s; the clock ticks only while they exist
    LaunchedEffect(hearts.isNotEmpty()) {
        while (hearts.isNotEmpty()) {
            androidx.compose.runtime.withFrameMillis { }
            clock = System.currentTimeMillis()
            hearts.removeAll { clock - it.born > it.life }
            // in a holiday its flakes (leaves, bats) drift round it all the time, so this never stopped and the whole
            // screen was drawn on every frame; while only they are there, 30 steps a second are enough
            if (holiday?.ambient != null && hearts.all { it.kind == holiday.ambient }) app.ocmobile.ui.theme.awaitSlowTick(30)
        }
    }
    // someone started typing: the eyes wake up (if they dozed off) and look down at the input
    val typing by androidx.compose.runtime.rememberUpdatedState(watching)
    LaunchedEffect(watching) {
        if (!watching) return@LaunchedEffect
        lastTouch = System.currentTimeMillis()
        if (mood == CloudMood.Sleep || mood == CloudMood.Drowsy) { onReact?.invoke("wake"); set(CloudMood.Surprised, 600) }
    }
    // bored: after 40 s without touches the eyes get drowsy, after 80 s they fall asleep (never while you type)
    app.ocmobile.ui.theme.WhileStarted(interactive) {
        if (!interactive) return@WhileStarted
        while (true) {
            delay(2000)
            if (typing) { lastTouch = System.currentTimeMillis(); continue }
            val idle = System.currentTimeMillis() - lastTouch
            if (!prefs.mascotSleepy) continue
            if (mood == CloudMood.Idle && idle > 40_000) mood = CloudMood.Drowsy
            if (mood == CloudMood.Drowsy && idle > 80_000) { calmJob?.cancel(); mood = CloudMood.Sleep }
        }
    }
    // phone turned over: they stare and shake until turned back
    LaunchedEffect(upside) {
        if (!upside) { if (mood == CloudMood.Surprised) mood = CloudMood.Idle; return@LaunchedEffect }
        calmJob?.cancel(); mood = CloudMood.Surprised; haptic()
        while (true) { shake.animateTo(0.02f, tween(40)); shake.animateTo(-0.02f, tween(40)) }
    }
    // charging: plugged in, they cheer with sparks; battery under 15 %, drowsy
    androidx.compose.runtime.DisposableEffect(interactive) {
        if (!interactive || !prefs.mascotBattery) return@DisposableEffect onDispose { }
        var plugged: Boolean? = null
        val r = object : android.content.BroadcastReceiver() {
            override fun onReceive(cx: android.content.Context, i: android.content.Intent) {
                val now = i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
                val lvl = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                lowBattery = !now && lvl in 0 until scale * 15 / 100
                if (plugged == false && now) {
                    lastTouch = System.currentTimeMillis(); haptic(); set(CloudMood.Happy, 1500); boing(0.8f)
                    bit('z', 0.78f); bit('z', 0.78f, 450); bit('z', 0.78f, 900)
                }
                plugged = now
            }
        }
        ctx.registerReceiver(r, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    // morning: the first launch of the day after 6 am, they stretch and hop
    LaunchedEffect(interactive) {
        if (!interactive) return@LaunchedEffect
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        if (!prefs.mascotMorning || CloudTalk.currentHour() < 6 || Graph.prefs.lastMorning == day) return@LaunchedEffect
        Graph.prefs.lastMorning = day
        delay(500)
        calmJob?.cancel(); mood = CloudMood.Drowsy
        squash.animateTo(1.22f, tween(260)); delay(350)
        mood = CloudMood.Happy
        squash.animateTo(1f, tween(90))
        jump.animateTo(-0.35f, tween(130)); jump.animateTo(0f, tween(130)); boing(0.8f)
        delay(700); mood = CloudMood.Idle
    }
    // holiday: its own things fly around (snow, confetti, leaves, bats); in autumn it "sneezes" by itself; on April 1 it suddenly turns around
    app.ocmobile.ui.theme.WhileStarted(holiday, interactive) {
        if (!interactive || holiday == null || !prefs.mascotSeasonal) return@WhileStarted
        var tick = 0
        while (true) {
            delay(if (holiday.ambient != null) holiday.every else 4000)
            tick++
            holiday.ambient?.let { a -> bit(a, -0.3f + Math.random().toFloat() * 1.6f) }
            if (mood != CloudMood.Idle) continue
            if (holiday.sneezes && tick % 23 == 0) {
                mood = CloudMood.Sleep; delay(160); mood = CloudMood.Angry; boing(0.78f)
                listOf(0.3f, 0.5f, 0.7f).forEachIndexed { i, x -> bit('d', x, i * 40L) }
                delay(400); mood = CloudMood.Idle
            }
            if (holiday == Holiday.AprilFools && tick % 5 == 0) { flip.animateTo(-1f, tween(140)); delay(1200); flip.animateTo(1f, tween(140)) }
        }
    }
    // dictation: while you speak, the eyes pulse with the voice
    val listening = MascotSignals.listening && interactive
    // phone shake and tilt (not with motion off: battery saver or animations turned off)
    val motion = app.ocmobile.ui.theme.rememberMotionEnabled()
    // the side menu: eyes follow it out; fully open, a short wide-eyed look; closed again, back to normal
    val drawerOut = MascotSignals.drawer
    val drawerOpen = interactive && drawerOut > 0.9f
    LaunchedEffect(drawerOpen) { if (drawerOpen && mood == CloudMood.Idle) set(CloudMood.Surprised, 500) }
    // only while the app is in front: in the background a shaken pocket made it react and vibrate
    val resumed = app.ocmobile.ui.theme.rememberResumed()
    androidx.compose.runtime.DisposableEffect(interactive, motion, resumed) {
        val sm = ctx.getSystemService(android.content.Context.SENSOR_SERVICE) as? android.hardware.SensorManager
        val acc = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
        if (!interactive || !motion || !resumed || !prefs.mascotSensors || sm == null || acc == null) return@DisposableEffect onDispose { }
        var lastShake = 0L; var jolts = 0; var gx = 0f
        val l = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                val (ax, ay, az) = e.values
                gx = gx * 0.85f + ax * 0.15f
                val nt = (-gx / 6f).coerceIn(-1f, 1f)
                if (kotlin.math.abs(nt - tilt) > 0.08f) tilt = nt
                // upside down: gravity pulls toward the top of the screen
                val up = if (upside) ay < -4f else ay < -7f
                if (up != upside) upside = up
                val g = kotlin.math.sqrt(ax * ax + ay * ay + az * az)
                if (g > 19f) {
                    val now = System.currentTimeMillis()
                    jolts = if (now - lastShake < 450) jolts + 1 else 1
                    lastShake = now
                    if (jolts >= 3 && mood != CloudMood.Dizzy && !upside) { lastTouch = now; onReact?.invoke("dizzy"); set(CloudMood.Dizzy, 2200); wobble(0.06f); haptic() }
                }
            }
            override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
        }
        sm.registerListener(l, acc, android.hardware.SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(l) }
    }

    val frameS = rememberSteps(if (thinking) 130 else 240)
    // asleep the eyes lie still: nothing to animate, so no frames are drawn for them
    val idleMotion = if (motion && mood != CloudMood.Sleep) rememberIdleMotion() else null
    val down by androidx.compose.animation.core.animateFloatAsState(if (watching) 1f else 0f, tween(200), label = "down")
    val tiltA by androidx.compose.animation.core.animateFloatAsState(tilt, tween(150), label = "tilt")
    val night = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) in 0..4 }

    Canvas(
        modifier
            .graphicsLayer {
                scaleX = (2f - squash.value) * flip.value; scaleY = squash.value
                translationX = shake.value * size.width + pullX.value * size.width
                translationY = pullY.value * size.height + jump.value * size.height
                transformOrigin = TransformOrigin(0.5f, 0.75f)
            }
            .then(if (!interactive) Modifier else Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    MascotGrab.held = true
                    try {
                    val wasAsleep = mood == CloudMood.Sleep || mood == CloudMood.Drowsy
                    lastTouch = System.currentTimeMillis()
                    fun look(p: Offset) = Offset((p.x / size.width * 2 - 1).coerceIn(-1f, 1f), (p.y / size.height * 2 - 1).coerceIn(-1f, 1f))
                    if (!wasAsleep) touchLook = look(first.position)
                    val slop = viewConfiguration.touchSlop
                    var moved = false
                    var lastX = first.position.x; var dir = 0; var run = 0f; var turns = 0; var travel = 0f
                    val vt = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    vt.addPosition(first.uptimeMillis, first.position)
                    var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
                    // wait: released (tap), moved (gesture) or held (sleep)
                    val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull() ?: continue
                            if (!ch.pressed) { up = ch; return@withTimeoutOrNull true }
                            if ((ch.position - first.position).getDistance() > slop) { moved = true; ch.consume(); return@withTimeoutOrNull true }
                            ch.consume()
                        }
                        @Suppress("UNREACHABLE_CODE") true
                    }
                    if (decided == null) {
                        // held: the eyes fall asleep
                        haptic(); calmJob?.cancel(); touchLook = null; mood = CloudMood.Sleep; onReact?.invoke("sleep")
                        boing(0.92f)
                        do { val ev = awaitPointerEvent() } while (ev.changes.any { it.pressed })
                        return@awaitEachGesture
                    }
                    if (!moved) {
                        touchLook = null
                        val now = System.currentTimeMillis()
                        taps.addLast(now); while (taps.isNotEmpty() && now - taps.first() > 1800) taps.removeFirst()
                        haptic()
                        when {
                            wasAsleep -> { taps.clear(); onReact?.invoke("wake"); set(CloudMood.Surprised, 900); scope.launch { jump.animateTo(-0.22f, tween(90)); jump.animateTo(0f, tween(110)); boing(0.8f) } }
                            taps.size >= 5 || mood == CloudMood.Angry -> { if (mood != CloudMood.Angry) onReact?.invoke("angry"); set(CloudMood.Angry, 2600); wobble(0.05f); boing() }
                            taps.size >= 2 && now - taps[taps.size - 2] < 320 -> { set(CloudMood.Wink, 1100); boing(0.9f) }
                            else -> tapReaction()
                        }
                        return@awaitEachGesture
                    }
                    // the finger moved: the eyes stretch after it; moved back and forth: they're being petted
                    if (wasAsleep) set(CloudMood.Surprised, 600)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull() ?: break
                        vt.addPosition(ch.uptimeMillis, ch.position)
                        if (!ch.pressed) break
                        ch.consume()
                        val d = ch.position - first.position
                        touchLook = look(ch.position)
                        scope.launch { pullX.snapTo((d.x / size.width) * 0.22f); pullY.snapTo((d.y / size.height) * 0.22f) }
                        val step = ch.position.x - lastX; lastX = ch.position.x
                        travel += kotlin.math.abs(step)
                        val nd = if (step > 0) 1 else if (step < 0) -1 else dir
                        if (nd != dir && run > size.width * 0.12f) {
                            turns++; run = 0f
                            if (turns >= 2) {
                                if (mood != CloudMood.Love) { haptic(); onReact?.invoke("pet"); Graph.prefs.petCount = ((Graph.prefs.petCount.toIntOrNull() ?: 0) + 1).toString() }
                                set(CloudMood.Love, 1600); heart()
                            }
                        }
                        if (nd != dir) run = 0f
                        dir = nd; run += kotlin.math.abs(step)
                    }
                    touchLook = null
                    val v = vt.calculateVelocity()
                    when {
                        turns >= 2 -> { heart(); heart() }
                        // flicked up: a jump
                        v.y < -1400f && kotlin.math.abs(v.y) > kotlin.math.abs(v.x) -> scope.launch {
                            set(CloudMood.Happy, 900)
                            pullY.animateTo(0f, tween(60))
                            jump.animateTo(-0.55f, tween(150, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
                            jump.animateTo(0f, tween(140, easing = androidx.compose.animation.core.FastOutLinearInEasing))
                            boing(0.78f)
                        }
                        else -> if (mood == CloudMood.Idle || mood == CloudMood.Surprised) set(CloudMood.Happy, 700)
                    }
                    // released: it springs back
                    scope.launch { pullX.animateTo(0f, spring(0.35f, 700f)) }
                    scope.launch { pullY.animateTo(0f, spring(0.35f, 700f)) }
                    } finally { MascotGrab.held = false }
                }
            }),
    ) {
        // bounding box of the mascot: eyes centered in it; rain, "z" and hearts are drawn beyond the canvas edges
        val frame = frameS.value
        val blinkT = idleMotion?.blink ?: 0f
        val lookT = idleMotion?.look ?: 0f
        val bob = idleMotion?.bob ?: 0f
        val w = minOf(size.width * 0.9f, size.height * 0.85f * CW / CH)
        val k = w / CW
        val step = floor(26f * k).coerceAtLeast(1f)          // the eye's "pixel" for particles
        val lift = if (mood == CloudMood.Sleep) 0f else (bob - 0.5f) * k * 26f * 0.9f
        val x = (size.width - w) / 2
        val y = (size.height - CH * k) / 2 + step * 0.75f - lift
        // at night or on low battery they're drowsy, but not while you type to them
        val shown = if (mood == CloudMood.Idle && (night || lowBattery) && !watching) CloudMood.Drowsy else mood
        val tl = touchLook
        val nowMs = System.currentTimeMillis()
        val eyeR = minOf(w * 0.13f, CH * k * 0.2f)
        val cx = x + w / 2f
        val cy = y + CH * k * 0.47f
        val thinkT = nowMs / 320f
        val eyeLookX: Float
        val eyeLookY: Float
        when {
            thinking -> { eyeLookX = cos(thinkT) * 0.55f; eyeLookY = -0.45f + sin(thinkT) * 0.22f }
            tl != null -> { eyeLookX = tl.x * 0.8f; eyeLookY = tl.y * 0.8f }
            listening -> { eyeLookX = 0.2f; eyeLookY = 0.3f }
            // the side menu comes out from the left: the eyes follow it
            interactive && drawerOut > 0.02f -> { eyeLookX = -0.75f * drawerOut; eyeLookY = 0f }
            watching -> { eyeLookX = 0f; eyeLookY = down * 0.7f }
            else -> {
                eyeLookX = (lookT * 0.55f + tiltA * 0.55f + dartX.value * 0.8f).coerceIn(-0.9f, 0.9f)
                eyeLookY = (dartY.value * 0.8f).coerceIn(-0.9f, 0.9f)
            }
        }
        val voice = if (listening) MascotSignals.level.coerceIn(0f, 1f) else 0f
        val glowLevel = if (thinking) 0.28f + 0.28f * sin(nowMs / 180f) else voice
        drawEyes(
            cx, cy, eyeR, shown, eyeLookX, eyeLookY,
            blink = if (blinkT > 0.5f && tl == null) 1f else 0f,
            cut = c.bg, level = glowLevel, talk = listening,
        )

        val bottom = y + CH * k
        if (thinking) for (i in 0..3) {
            val s = (frame + i * 3) % 6
            if (s < 5) drawRect(EYE_MID.copy(alpha = 1f - s * 0.18f), Offset(cx + (i - 1.5f) * w * 0.22f, bottom + (s * 1.4f + 0.6f) * step), Size(step, step * 1.6f))
        }
        // "z" only during real sleep, not when the eyes shut for a moment (peekaboo, sneeze)
        if (mood == CloudMood.Sleep && calmJob?.isActive != true) for (n in 0..2) {
            val s = (frame + n * 4) % 12
            val glyph = SLEEP_Z[s / 4]
            val zx = cx + w * 0.25f + (s / 2) * step
            val zy = cy - eyeR * 1.6f - glyph.size * step - s * step
            val col = EYE_MID.copy(alpha = 1f - (s / 12f) * (s / 12f))
            glyph.forEachIndexed { r, row -> row.forEachIndexed { cI, ch -> if (ch == 'x') drawRect(col, Offset(zx + cI * step, zy + r * step), Size(step, step)) } }
        }
        // woke up: "!" above the eyes
        if (shown == CloudMood.Surprised) {
            val ex = cx + w * 0.34f; val ey = cy - eyeR * 2f - step * 3
            drawRect(EYE_MID, Offset(ex, ey), Size(step, step * 3)); drawRect(EYE_MID, Offset(ex, ey + step * 4), Size(step, step))
        }
        // dizzy: a dot runs in a circle above the eyes
        if (shown == CloudMood.Dizzy) {
            val a = frame * 1.3f
            for (n in 0..2) {
                val ang = a + n * 2.1f
                drawRect(EYE_MID, Offset(cx + w * 0.28f * cos(ang) - step / 2, cy - eyeR * 2f + sin(ang) * step * 1.2f), Size(step, step))
            }
        }
        // no cloud body anymore: outfits are skipped, holiday particles still drift around the eyes
        if (listening) {
            val lv = MascotSignals.level.coerceIn(0f, 1f)
            listOf(0.6f, 1f, 0.75f).forEachIndexed { i, f ->
                val hgt = floor(step * (1 + (lv * f * 4 + ((frame + i) % 3) * 0.5f)))
                drawRect(EYE_MID, Offset(cx + w * 0.42f + step * (0.6f + i * 1.6f), cy - hgt + step * 2), Size(step, hgt))
            }
        }
        // particles: hearts and notes float up, sparkles flash around, drops fall, "?" hangs above the eyes
        val hs = step * 0.8f
        hearts.forEach { b ->
            if (clock < b.born) return@forEach
            val age = ((clock - b.born).toFloat() / b.life).coerceIn(0f, 1f)
            val fall = CH * k * 1.4f
            val conf = listOf(EYE_MID, Color(0xFFF2C94C), Color(0xFFF08DB0), Color(0xFF7FD1C7))
            val (px, py, col) = when (b.kind) {
                'f' -> Triple(floor(x + b.x * w + sin(age * 6f + b.x * 9f) * step), floor(y - CH * k * 0.5f + age * fall), (if (c.isDark) Color.White else Color(0xFF8FA8C8)).copy(alpha = 0.75f * (1f - age)))
                'c' -> Triple(floor(x + b.x * w + sin(age * 10f + b.x * 31f) * step * 1.5f), floor(y - CH * k * 0.5f + age * fall), conf[((b.x * 997).toInt() and 3)].copy(alpha = 1f - age * age))
                'l' -> Triple(floor(x + b.x * w + sin(age * 7f + b.x * 13f) * step * 2f), floor(y - CH * k * 0.4f + age * fall), Color(0xFFE09A4F).copy(alpha = 0.9f * (1f - age)))
                'b' -> Triple(floor(x - w * 0.4f + age * w * 1.8f), floor(y - step * 4 + sin(age * 12f) * step * 1.5f), EYE_MID.copy(alpha = if (age < 0.85f) 0.9f else (1f - age) * 6f))
                'z' -> Triple(floor(cx + b.x * w * 0.4f), floor(cy - eyeR - step * 4 - age * step * 2), Color(0xFFF2C94C).copy(alpha = 1f - age * age))
                's' -> Triple(floor(x + b.x * w - step), floor(y + (if (b.x in 0.3f..0.7f) -step * 3 else CH * k * 0.35f) - age * step * 2), EYE_MID.copy(alpha = if (age < 0.5f) 1f else 2f - age * 2))
                'd' -> Triple(floor(x + b.x * w), floor(y + CH * k + age * CH * k * 0.9f), EYE_MID.copy(alpha = 1f - age))
                'q' -> Triple(floor(x + b.x * w), floor(y - step * 6), EYE_MID.copy(alpha = if (age < 0.8f) 1f else 5f - age * 5))
                else -> Triple(floor(x + b.x * w + sin(age * 9f + b.x * 20f) * step), floor(y - step - age * CH * k * 0.9f), (if (b.kind == 'n') EYE_MID else EYE_GLOW).copy(alpha = 1f - age * age))
            }
            val pic = when (b.kind) {
                'n' -> NOTE; 's' -> STAR; 'd' -> DROP; 'q' -> QUESTION; 'f' -> FLAKE; 'c' -> if ((clock / 150) % 2 == 0L) CONF_A else CONF_B
                'l' -> LEAF; 'b' -> if ((clock / 120) % 2 == 0L) BAT_A else BAT_B; 'z' -> BOLT; else -> HEART
            }
            pic.forEachIndexed { r, row -> row.forEachIndexed { cI, ch -> if (ch == 'x') drawRect(col, Offset(px + cI * hs, py + r * hs), Size(hs, hs)) } }
        }
    }
}

/** A particle by the mascot: [kind] h heart, n note, s sparkle, d drop, q "?"; [x] is a share of the mascot's width. */
class Bit(val kind: Char, val x: Float, val born: Long, val life: Long = when (kind) { 'd' -> 600; 'z' -> 800; 'f', 'c', 'b', 'l' -> 2200; else -> 900 })

/** A finger is on the mascot: the drawer doesn't open by swipe meanwhile. */
object MascotGrab { var held by mutableStateOf(false) }

private val HEART = listOf(".x.x.", "xxxxx", "xxxxx", ".xxx.", "..x..")
private val NOTE = listOf("..xx", "..x.", "..x.", "xxx.", "xx..")
private val STAR = listOf(".x.", "xxx", ".x.")
private val DROP = listOf("x", "x")
private val QUESTION = listOf("xxx", "..x", ".xx", "...", ".x.")
private val FLAKE = listOf("x")
private val CONF_A = listOf("x", "x")
private val CONF_B = listOf("xx")
private val LEAF = listOf(".x", "xx", "x.")
private val BAT_A = listOf("x...x", "xx.xx", ".xxx.")
private val BAT_B = listOf(".xxx.", "xx.xx", "x...x")
private val BOLT = listOf(".x", "xx", "x.")
// sleeping "Z" in three sizes: a full top and bottom with a clean diagonal, so it doesn't read as "I" or "H"
private val SLEEP_Z = listOf(
    listOf("xxxxx", "...x.", "..x..", ".x...", "xxxxx"),
    listOf("xxxxxx", "....x.", "...x..", "..x...", ".x....", "xxxxxx"),
    listOf("xxxxxxx", ".....x.", "....x..", "...x...", "..x....", ".x.....", "xxxxxxx"),
)

// ---------- pixel colors ----------

// lilac kept for helpers that still reference it
private const val LILAC = 0xFFFF7AC0.toInt()

private fun IntArray.toImage(w: Int, h: Int): ImageBitmap = Bitmap.createBitmap(this, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()

/**
 * Eliane's background: flat deep blue (#050B18) with no clouds; kept as a modifier so every screen
 * keeps calling it the same way.
 */
object CloudBackdrop {
    @Composable
    fun Modifier.backdrop(bg: Color, dark: Boolean, variant: String, topOnly: Boolean): Modifier = this.background(if (dark) ELIANE_BG else bg)
}

// ---------- splash ----------

// 5×9 pixel letters for "Eliane"
private val GLYPHS = mapOf(
    'E' to listOf("#####", "#....", "#....", "####.", "#....", "#....", "#....", "#####", "....."),
    'l' to listOf("##...", ".#...", ".#...", ".#...", ".#...", ".#...", ".#...", "###..", "....."),
    'i' to listOf("..#..", ".....", ".##..", "..#..", "..#..", "..#..", "..#..", ".###.", "....."),
    'a' to listOf(".....", ".....", ".###.", "#...#", "#...#", "#...#", "#...#", ".####", "....."),
    'n' to listOf(".....", ".....", "####.", "#...#", "#...#", "#...#", "#...#", "#...#", "....."),
    'e' to listOf(".....", ".....", ".###.", "#...#", "#####", "#....", "#...#", ".###.", "....."),
    'c' to listOf(".....", ".....", ".###.", "#...#", "#....", "#....", "#...#", ".###.", "....."),
    '0' to listOf(".###.", "#...#", "#..##", "#.#.#", "#.#.#", "##..#", "#...#", ".###.", "....."),
    'u' to listOf(".....", ".....", "#...#", "#...#", "#...#", "#...#", "#..##", ".##.#", "....."),
    'd' to listOf("....#", "....#", ".####", "#...#", "#...#", "#...#", "#...#", ".####", "....."),
    'y' to listOf(".....", ".....", "#...#", "#...#", "#...#", "#...#", ".####", "....#", ".###."),
)
private val GLYPH_W = mapOf('l' to 3, 'i' to 5)

private fun wordWidth(s: String) = s.sumOf { (GLYPH_W[it] ?: 5) + 1 } - 1

/** A word in pixel letters; [shown] is how many letters are visible, the last one slides in from below. */
private fun DrawScope.drawPixelWord(s: String, left: Float, top: Float, px: Float, shown: Float, ink: Color, accent: Color) {
    var gx = 0
    s.forEachIndexed { i, ch ->
        val k = shown - i
        if (k <= 0f) return
        val dy = if (k < 0.5f) 2 else if (k < 1f) 1 else 0
        val g = GLYPHS[ch] ?: return@forEachIndexed
        val col = if (i == 0) accent else ink
        for (y in g.indices) for (x in g[y].indices) if (g[y][x] == '#')
            drawRect(col, Offset(left + (gx + x) * px, top + (y + dy) * px), Size(px, px))
        gx += (GLYPH_W[ch] ?: 5) + 1
    }
}

/**
 * The Eliane splash: deep blue sky, two glowing pink eyes that drop in, blink, look around and
 * smile, while the pixel letters "Eliane" pop up one by one. On exit everything fades.
 */
@Composable
internal fun CloudIntro(t: Float, exit: Float = 0f) {
    val c = Oc.c
    Canvas(Modifier.fillMaxSize()) {
        val e = exit.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        val a = 1f - e
        drawRect(ELIANE_BG.copy(alpha = a))
        val px = floor(size.width / 100f).coerceAtLeast(2f)
        fun snap(v: Float) = floor(v / px) * px
        // a few blinking pixel stars on the deep blue sky
        val beat = (t * 36f).toInt()
        for (i in 0 until 18) {
            if ((beat + i * 5) % 9 > 1) {
                val sx = snap(((i * 37) % 100) / 100f * size.width)
                val sy = snap((0.06f + ((i * 53) % 28) / 100f) * size.height)
                drawRect(EYE_MID.copy(alpha = a * (if (i % 3 == 0) 0.55f else 0.25f)), Offset(sx, sy), Size(px, px))
            }
        }
        val pop = androidx.compose.animation.core.FastOutSlowInEasing.transform((t / 0.28f).coerceIn(0f, 1f))
        val R = size.minDimension * 0.13f * (0.5f + 0.5f * pop)
        val cy = size.height * 0.40f - (1f - pop) * size.height * 0.12f
        val blink = if (t in 0.56f..0.60f) 1f else 0f
        val look = when { t in 0.62f..0.69f -> -0.5f; t in 0.69f..0.76f -> 0.5f; else -> 0f }
        val mood = if (t > 0.82f) CloudMood.Happy else CloudMood.Idle
        if (pop > 0f) drawEyes(size.width / 2f, cy, R, mood, look, 0f, blink, cut = ELIANE_BG, level = 0.15f * pop)
        val word = "Eliane"
        val shown = ((t - 0.45f) / 0.32f).coerceIn(0f, 1f) * word.length
        val wa = (1f - e * 2f).coerceIn(0f, 1f)
        val wy = snap(size.height * 0.66f + e * 40f)
        if (wa > 0f) drawPixelWord(word, snap((size.width - wordWidth(word) * px) / 2), wy, px, shown, c.text.copy(alpha = wa), EYE_DARK.copy(alpha = wa))
    }
}

// ---------- agent work: the little eyes are busy with something ----------

/** Mini eye colors: pink eyes on whatever the background is, accent for the busy details. */
private class MiniInk(val body: Color, val grey: Color, val eye: Color, val accent: Color, val lilac: Color, val dim: Color)

@Composable
private fun miniInk(): MiniInk {
    val c = Oc.c
    return MiniInk(EYE_MID, EYE_GLOW.copy(alpha = 0.6f), EYE_DARK, EYE_DARK, EYE_MID, c.textDim)
}

/**
 * Draws the mini eyes in grid cells on a 12 × 7 grid: [gx], [gy] is the top left corner, [px] the cell size.
 * Eyes: [eyeDx] sideways shift, [eyes] how many eye cells are visible from below (3 open, 2 half, 1 closed slit),
 * [eyesUp] eyes raised (looking up).
 */
private fun DrawScope.drawMini(ink: MiniInk, gx: Int, gy: Int, px: Float, eyeDx: Int = 0, eyes: Int = 3, eyesUp: Boolean = false) {
    // no cloud body: only the two pink eyes, two cells wide each
    val baseRow = if (eyesUp) 1 else 2
    for (ex in intArrayOf(3, 7)) {
        val x = ex + eyeDx
        if (eyes <= 0) continue
        val rows = if (eyes >= 3) 3 else if (eyes == 2) 2 else 1
        val top = baseRow + (3 - rows)
        for (r in 0 until rows) for (cI in 0..1) {
            val col = if (r == 0 && cI == 0 && rows > 1) EYE_MID else EYE_DARK
            drawRect(col, Offset((gx + x + cI) * px, (gy + top + r) * px), Size(px, px))
        }
    }
}

private fun DrawScope.cell(x: Int, y: Int, px: Float, col: Color, w: Int = 1, h: Int = 1) =
    drawRect(col, Offset(x * px, y * px), Size(w * px, h * px))

/** A 16 × 12 cell pixel work icon, frames advance in steps. */
@Composable
fun CloudWorkGlyph(work: Work, size: androidx.compose.ui.unit.Dp) {
    val ink = miniInk()
    val fS = rememberSteps(if (work == Work.Wait) 260 else 150)
    // "thinking" is a little different every time, like in the other looks
    val variant = remember { kotlin.random.Random.nextInt(2) }
    Canvas(Modifier.size(width = size * 16f / 12f, height = size)) {
        val f = fS.value
        val px = floor(this.size.height / 12f).coerceAtLeast(1f)
        when (work) {
            // thinking: looks up, thought dots float up above them one by one
            Work.Think, Work.Other -> {
                drawMini(ink, 0, 4, px, eyeDx = if (variant == 0) 0 else (f / 8) % 2, eyes = 2, eyesUp = true)
                val s = f % 8
                if (s >= 1) cell(12, 3, px, ink.accent)
                if (s >= 3) cell(13, 1, px, ink.accent, 2, 2)
                if (s >= 5 && variant == 1) cell(14, 0, px, ink.lilac)
            }
            // writing: a pen writes, a line appears under the eyes
            Work.Write -> {
                drawMini(ink, 0, 2, px, eyeDx = 1, eyes = 2)
                val n = f % 14
                for (i in 0 until minOf(n, 11)) if (i % 4 != 3) cell(1 + i, 11, px, ink.dim)
                val x = 1 + minOf(n, 11)
                cell(x + 1, 8, px, ink.lilac); cell(x, 9, px, ink.accent); cell(x - 1, 10, px, ink.body)
            }
            // reading: an open book under the eyes, which run along a line, the page turns
            Work.Read -> {
                drawMini(ink, 2, 0, px, eyeDx = if ((f / 3) % 3 == 0) -1 else if ((f / 3) % 3 == 1) 0 else 1, eyes = 2)
                cell(1, 9, px, ink.accent, 7, 3); cell(8, 9, px, ink.accent, 7, 3)
                cell(7, 9, px, ink.grey, 1, 3); cell(8, 9, px, ink.grey, 1, 3)
                for (r in 0..1) { cell(2, 10 + r, px, ink.body.copy(alpha = 0.5f), 4); cell(10, 10 + r, px, ink.body.copy(alpha = 0.5f), 4) }
                val flip = f % 10
                if (flip < 6) cell(8 + flip, 8 + (if (flip in 2..3) 0 else 1), px, ink.lilac, 1, 2)
            }
            // editing: lines on the right, one slides out and settles in a new place
            Work.Edit -> {
                drawMini(ink, 0, 2, px, eyeDx = 1)
                val s = f % 12
                cell(1, 10, px, ink.dim, 5)
                cell(7, 10, px, ink.dim, 3)
                val dy = if (s < 6) s / 2 else 3 - (s - 6) / 2
                cell(12, 3 + dy, px, ink.lilac, 3)
                cell(12, 7 - dy, px, ink.accent, 4)
            }
            // running: rain comes under the eyes, drops step down
            Work.Run -> {
                drawMini(ink, 2, 0, px, eyes = 2)
                for (i in 0..3) {
                    val y = (f + i * 2) % 5
                    cell(3 + i * 3, 8 + y, px, if (i % 2 == 0) ink.accent else ink.lilac, 1, 2)
                }
            }
            // searching: a magnifier circles around, the eyes follow it
            Work.Search -> {
                val pos = intArrayOf(0, 1, 2, 1)[(f / 2) % 4]
                drawMini(ink, 0, 3, px, eyeDx = pos - 1)
                val lx = 10 + pos; val ly = 2 + (if ((f / 2) % 4 == 2) 1 else 0)
                cell(lx + 1, ly, px, ink.accent, 2); cell(lx, ly + 1, px, ink.accent, 1, 2); cell(lx + 3, ly + 1, px, ink.accent, 1, 2)
                cell(lx + 1, ly + 3, px, ink.accent, 2); cell(lx + 4, ly + 4, px, ink.lilac); cell(lx + 5, ly + 5, px, ink.lilac)
            }
            // on the web: the eyes float over a pixel globe, a meridian runs on the globe
            Work.Web -> {
                val gx = 4
                listOf(0 to 3, 1 to 1, 2 to 0, 3 to 0, 4 to 0, 5 to 1, 6 to 3).forEach { (x, top) ->
                    cell(gx + x, 5 + top, px, ink.accent, 1, 7 - 2 * top)
                }
                val m = f % 7
                val mTop = intArrayOf(3, 1, 0, 0, 0, 1, 3)[m]
                cell(gx + m, 5 + mTop, px, ink.lilac, 1, 7 - 2 * mTop)
                cell(gx, 8, px, ink.grey, 7)
                val cx = (f / 2) % 8 - 2
                drawMini(ink, cx, 0, px, eyes = 2)
            }
            // planning: a list beside them, checkmarks appear one by one
            Work.Plan -> {
                drawMini(ink, 0, 3, px, eyeDx = 1)
                val done = (f / 4) % 4
                for (i in 0..2) {
                    val y = 1 + i * 4
                    cell(13, y, px, if (i < done) ink.lilac else ink.dim, 2, 2)
                    if (i < done) cell(13, y, px, ink.body)
                }
            }
            // waiting: the eyes doze, "z" rise above them
            Work.Wait -> {
                drawMini(ink, 0, 4, px, eyes = 1)
                val s = f % 8
                val zx = 12 + s / 3; val zy = 4 - s / 2
                if (s < 7) listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0, 2 to 1, 1 to 2, 0 to 3, 1 to 3, 2 to 3, 3 to 3).forEach { (a, b) -> cell(zx + a, zy + b - 2, px, ink.dim) }
            }
        }
    }
}

/** The Eliane work indicator: the little eyes at work and a label with running dots. */
@Composable
internal fun CloudThinking(work: Work, modifier: Modifier) {
    val c = Oc.c
    val dots = rememberSteps(420).value % 4
    androidx.compose.foundation.layout.Row(modifier.padding(vertical = 2.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        CloudWorkGlyph(work, 32.dp)
        androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
        Txt(app.ocmobile.data.I18n.t(work.label) + ".".repeat(dots), size = 15.sp, color = c.textDim, raw = true)
    }
}

/**
 * The mini eyes right after a reply ends, only by the eyes and a few pixels around them:
 * [ok] closes them into "^ ^" with two sparks rising; a failed reply looks down, a drop slides off.
 */
@Composable
fun CloudOutcomeGlyph(ok: Boolean, size: androidx.compose.ui.unit.Dp) {
    val ink = miniInk()
    val fS = rememberSteps(160)
    Canvas(Modifier.size(width = size * 16f / 12f, height = size)) {
        val f = fS.value
        val px = floor(this.size.height / 12f).coerceAtLeast(1f)
        if (ok) {
            drawMini(ink, 0, 3, px, eyes = 0)
            for (ex in intArrayOf(3, 7)) { cell(ex + 1, 5, px, ink.eye); cell(ex, 6, px, ink.eye, 3, 1) }
            val s = f % 8
            if (s < 6) cell(12, 4 - s / 2, px, ink.accent)
            if (s in 2..7) cell(14, 6 - (s - 2) / 2, px, ink.lilac)
        } else {
            drawMini(ink, 0, 3, px, eyes = 1)
            val s = f % 6
            cell(11, 4 + s, px, ink.accent, 1, if (s < 4) 2 else 1)
        }
    }
}

/** A still pair of mini eyes: the icon instead of the asterisk next to "Thinking". */
@Composable
fun MiniCloudIcon(size: androidx.compose.ui.unit.Dp) {
    val ink = miniInk()
    Canvas(Modifier.size(width = size, height = size * 7f / 12f)) {
        drawMini(ink, 0, 0, this.size.width / 12f)
    }
}

/** What the little eyes in an empty screen or an error are doing: only the eyes and a few pixels around them move. */
enum class MiniMood {
    /** Nothing here yet: they glance aside now and then and blink. */
    Idle,
    /** Nothing found: the eyes go side to side, looking. */
    Search,
    /** No network, something broke: a squint and a little rain falling under them. */
    Rain,
    /** The server stopped: eyes shut, a "z" rising. */
    Sleep,
}

/** The mini eyes with a reaction; only the eyes and the pixels around them move. */
@Composable
fun MiniCloudIcon(size: androidx.compose.ui.unit.Dp, mood: MiniMood) {
    val ink = miniInk()
    val motion = app.ocmobile.ui.theme.rememberMotionEnabled()
    var tick by remember { mutableIntStateOf(0) }
    if (motion) app.ocmobile.ui.theme.WhileStarted(mood) { while (true) { kotlinx.coroutines.delay(if (mood == MiniMood.Rain) 130L else 160L); tick++ } }
    // the eyes are 12 × 7 cells; rain needs 3 rows below, the "z" 3 rows above
    val rows = when (mood) { MiniMood.Rain, MiniMood.Sleep -> 10f; else -> 7f }
    Canvas(Modifier.size(width = size, height = size * rows / 12f)) {
        val px = this.size.width / 12f
        val t = tick
        when (mood) {
            MiniMood.Idle -> {
                val cyc = t % 44
                val dx = when (cyc) { in 12..18 -> -1; in 28..34 -> 1; else -> 0 }
                drawMini(ink, 0, 0, px, eyeDx = dx, eyes = if (cyc == 22 || cyc == 40) 1 else 3)
            }
            MiniMood.Search -> {
                val seq = intArrayOf(-1, -1, -1, -1, 0, 1, 1, 1, 1, 0)
                drawMini(ink, 0, 0, px, eyeDx = seq[(t / 2) % seq.size])
            }
            MiniMood.Rain -> {
                drawMini(ink, 0, 0, px, eyes = 2)
                // three drops, each falling its own way down the three rows under the eyes
                for (i in 0 until 3) {
                    val y = 7 + (t + i * 3) % 4
                    if (y < 10) cell(3 + i * 3, y, px, ink.accent)
                }
            }
            MiniMood.Sleep -> {
                drawMini(ink, 0, 3, px, eyes = 1)
                // a pixel "z" above the right side, there for a while, then gone for a breath
                if ((t / 4) % 3 != 2) {
                    cell(9, 0, px, ink.dim, w = 3); cell(10, 1, px, ink.dim); cell(9, 2, px, ink.dim, w = 3)
                }
            }
        }
    }
}

// ---------- anonymous chat ----------

/**
 * A ghost face for anonymous chat: a dashed outline around two pink eyes.
 * [active] means anonymous mode is on: the outline is brighter. [blinks] blinks (not in the header button).
 */
@Composable
fun GhostCloud(size: androidx.compose.ui.unit.Dp, active: Boolean = true, eyesLook: Boolean = false, blinks: Boolean = true) {
    val c = Oc.c
    val line = if (active) c.text else c.textDim
    val t = rememberInfiniteTransition(label = "ghost")
    val blinkT by t.animateFloat(0f, 1f, infiniteRepeatable(keyframes { durationMillis = 5200; 0f at 0; 0f at 4900; 1f at 4980; 1f at 5080; 0f at 5160 }), label = "gblink")
    Canvas(Modifier.size(width = size, height = size * CH / CW)) {
        val sw = (this.size.width / 22f).coerceAtLeast(1.5f)
        val dash = sw * 1.6f
        val inset = sw / 2 + sw
        drawRoundRect(
            line, Offset(inset, inset), Size(this.size.width - inset * 2, this.size.height - inset * 2),
            androidx.compose.ui.geometry.CornerRadius(this.size.height * 0.4f),
            style = Stroke(sw, join = StrokeJoin.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(dash, dash * 0.8f))),
        )
        val R = minOf(this.size.width * 0.16f, this.size.height * 0.26f)
        val look = if (eyesLook) 0.55f else 0f
        drawEyes(
            this.size.width / 2f, this.size.height / 2f, R, CloudMood.Idle, look, 0f,
            blink = if (blinks && blinkT > 0.5f) 1f else 0f, cut = c.bg,
        )
    }
}

/** Round header button with the ghost eyes: turns anonymous chat on and off. */
@Composable
fun GhostCloudButton(active: Boolean, onClick: () -> Unit) {
    val c = Oc.c
    androidx.compose.foundation.layout.Box(
        Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (active) c.text.copy(alpha = 0.12f) else c.surfaceHigh.copy(alpha = 0.7f))
            .border(1.dp, if (active) c.textDim else c.border, androidx.compose.foundation.shape.CircleShape).tap(onClick = onClick),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) { GhostCloud(26.dp, active, blinks = false) }
}
