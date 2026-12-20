package app.ocmobile.ui.components

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.ui.theme.Oc
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * The winter season, 1 December to 15 January (Settings → Appearance → Winter turns it or any part of it off):
 * winter icons, snow falling on the home screen, frost runs round the input while the agent
 * works, and the home screen counts down to the New Year, then celebrates it all of 1 January.
 */
object Winter {
    val season: Boolean get() {
        val c = Calendar.getInstance()
        val m = c.get(Calendar.MONTH) + 1
        return m == 12 || (m == 1 && c.get(Calendar.DAY_OF_MONTH) <= 15)
    }
    val on: Boolean get() = Graph.prefs.winter && season
    // each part on its own (Settings → Appearance → Winter)
    val icons: Boolean get() = on && Graph.prefs.winterIcons
    val frost: Boolean get() = on && Graph.prefs.winterFrost
    val snowfall: Boolean get() = on && Graph.prefs.winterSnowfall
    val countdown: Boolean get() = on && Graph.prefs.winterCountdown
    val flake: Boolean get() = on && Graph.prefs.winterFlake

    /** Snow: white in the dark, an icy grey on a light screen where white would vanish. */
    fun snow(dark: Boolean) = if (dark) Color(0xFFF4F7FB) else Color(0xFF9AAABC)

}

// ---------- falling snow ----------

private class Flake(val x: Float, val speed: Float, val size: Float, val alpha: Float, val phase: Float, val sway: Float)

/**
 * Snow falling over the home screen, melting away just above the input. On 1 January small pixel fireworks go up now and then. With motion off the snow stands still.
 */
@Composable
fun SnowField(modifier: Modifier = Modifier, avoid: () -> androidx.compose.ui.geometry.Rect = { androidx.compose.ui.geometry.Rect.Zero }) {
    val falling = Winter.snowfall
    if (!falling && !NewYear.celebrating()) return
    val c = Oc.c
    val col = Winter.snow(c.isDark)
    val motion = app.ocmobile.ui.theme.rememberMotionEnabled()
    val flakes = remember {
        val r = java.util.Random(7)
        List(46) { Flake(r.nextFloat(), 0.018f + r.nextFloat() * 0.03f, if (r.nextInt(4) == 0) 2.4f else 1.6f, 0.25f + r.nextFloat() * 0.55f, r.nextFloat(), 6f + r.nextFloat() * 10f) }
    }
    var now by remember { mutableLongStateOf(0L) }
    val newYear = NewYear.celebrating()
    // the flakes drift slowly, so 30 steps a second look as smooth as every frame and cost a quarter on a 120 Hz screen
    val clock = app.ocmobile.ui.theme.rememberSlowClock(30)
    val sec by clock
    // the fireworks of 1 January are fast: they alone go frame by frame
    LaunchedEffect(motion, newYear) {
        if (!motion || !newYear) return@LaunchedEffect
        while (true) androidx.compose.runtime.withFrameNanos { now = it / 1_000_000 }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Canvas(modifier.onGloballyPositioned { origin = it.boundsInRoot().topLeft }) {
        val h = size.height
        if (falling) flakes.forEach { f ->
            val y = ((f.phase + sec * f.speed) % 1f) * h
            val x = f.x * size.width + sin((sec * 0.6f + f.phase * 6f).toDouble()).toFloat() * f.sway.dp.toPx()
            // they melt away low down, to settle on the input's drift instead of crossing it
            val fade = (1f - ((y - (h - 56.dp.toPx())) / 56.dp.toPx()).coerceIn(0f, 1f))
            val s = f.size.dp.toPx()
            // behind the greeting and the ideas the flakes melt away, so none sits between two words like a dot
            val keep = avoid().takeIf { it.width > 0f }?.translate(-origin.x, -origin.y)?.let { r ->
                val m = 22.dp.toPx()
                val dx = maxOf(r.left - x, x - r.right, 0f); val dy = maxOf(r.top - y, y - r.bottom, 0f)
                val outside = maxOf(dx, dy)
                if (x in r.left..r.right && y in r.top..r.bottom) 0f else (outside / m).coerceIn(0f, 1f)
            } ?: 1f
            if (keep > 0f) drawRect(col.copy(alpha = f.alpha * fade * keep), Offset(x, y), Size(s, s))
        }
        if (newYear && motion) fireworks(now, size)
    }
}

private val FIREWORK = listOf(Color(0xFFF2C94C), Color(0xFFD9575B), Color(0xFF7FA8F5), Color(0xFFF4F4F6))

/** A burst every couple of seconds somewhere up high: twelve pixels fly out, slow down and fade. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.fireworks(now: Long, size: Size) {
    val every = 1700L
    for (back in 0..1) {
        val n = now / every - back
        val age = (now - n * every) / 1400f
        if (age !in 0f..1f) continue
        val r = java.util.Random(n * 31 + 5)
        val cx = size.width * (0.2f + r.nextFloat() * 0.6f)
        val cy = size.height * (0.12f + r.nextFloat() * 0.3f)
        val color = FIREWORK[r.nextInt(FIREWORK.size)]
        val reach = (38 + r.nextInt(26)).dp.toPx() * (1 - (1 - age) * (1 - age))
        val px = 3.dp.toPx()
        for (i in 0 until 12) {
            val a = i * PI * 2 / 12
            val x = cx + cos(a).toFloat() * reach
            val y = cy + sin(a).toFloat() * reach + age * age * 14.dp.toPx()
            drawRect(color.copy(alpha = 1f - age), Offset(x - px / 2, y - px / 2), Size(px, px))
        }
    }
}

// ---------- frost round the input ----------

/**
 * While the agent works, a short line of frost runs round the input's edge, slowly, with a fainter tail.
 * A flat line like the hairline it rides on: no glow.
 */
internal fun Modifier.frostEdge(on: Boolean, radius: Dp): Modifier = composed {
    if (!on || !Winter.frost) return@composed this
    val dark = Oc.c.isDark
    val motion = app.ocmobile.ui.theme.rememberMotionEnabled()
    val t by rememberInfiniteTransition(label = "frost").animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart), label = "frostRun")
    val ice = if (dark) Color(0xFFCFE0F7) else Color(0xFF6E8FB8)
    drawWithCache {
        val sw = 1.5.dp.toPx()
        val path = Path().apply { addRoundRect(RoundRect(sw / 2, sw / 2, size.width - sw / 2, size.height - sw / 2, CornerRadius(radius.toPx()))) }
        val pm = PathMeasure().apply { setPath(path, false) }
        val len = pm.length
        onDrawWithContent {
            drawContent()
            val p = if (motion) t else 0.1f
            fun seg(from: Float, part: Float, a: Float) {
                val start = (from * len) % len
                val end = start + part * len
                val out = Path()
                if (end <= len) pm.getSegment(start, end, out, true)
                else { pm.getSegment(start, len, out, true); pm.getSegment(0f, end - len, out, true) }
                drawPath(out, ice.copy(alpha = a), style = Stroke(sw, cap = StrokeCap.Round))
            }
            seg(p, 0.16f, 0.9f)
            seg(p - 0.12f + 1f, 0.12f, 0.35f)
        }
    }
}

// ---------- the New Year ----------

object NewYear {
    /** The coming 1 January, 00:00 local time. */
    fun next(): Long = Calendar.getInstance().apply {
        add(Calendar.YEAR, if (get(Calendar.MONTH) == Calendar.JANUARY && get(Calendar.DAY_OF_MONTH) == 1) 0 else 1)
        set(Calendar.MONTH, Calendar.JANUARY); set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** All of 1 January. */
    fun celebrating(): Boolean = Winter.countdown && Calendar.getInstance().let { it.get(Calendar.MONTH) == Calendar.JANUARY && it.get(Calendar.DAY_OF_MONTH) == 1 }

    /** All of December: the countdown runs. */
    fun counting(): Boolean = Winter.on && Calendar.getInstance().get(Calendar.MONTH) == Calendar.DECEMBER
}

/**
 * Under the home screen's greeting: in December a countdown to midnight, digits only (days:hours:min:sec) by a
 * pixel tree, ticking every second; at midnight it turns into the greeting, and fireworks go up for the day.
 */
@Composable
fun NewYearLine(modifier: Modifier = Modifier) {
    if (!Winter.countdown) return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000 - System.currentTimeMillis() % 1000); now = System.currentTimeMillis() } }
    val c = Oc.c
    val counting = NewYear.counting()
    val celebrating = NewYear.celebrating()
    if (!counting && !celebrating) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        PixelTree(if (celebrating) Color(0xFFF2C94C) else Winter.snow(c.isDark).copy(alpha = 0.8f))
        Spacer(Modifier.width(10.dp))
        if (celebrating) Txt("Happy New Year!", size = 16.sp, weight = androidx.compose.ui.text.font.FontWeight.Medium)
        else {
            val left = ((NewYear.next() - now) / 1000).coerceAtLeast(0)
            val d = left / 86400; val h = left % 86400 / 3600; val m = left % 3600 / 60; val s = left % 60
            Txt("%02d:%02d:%02d:%02d".format(d, h, m, s), size = 16.sp, color = c.textDim, family = Oc.mono, raw = true)
        }
    }
}

/** A little pixel fir: three tiers and a trunk. */
@Composable
private fun PixelTree(color: Color) {
    val rows = listOf("..x..", ".xxx.", "..x..", ".xxx.", "xxxxx", "..x..")
    Canvas(Modifier.size(15.dp, 18.dp)) {
        val p = size.width / 5
        rows.forEachIndexed { r, row -> row.forEachIndexed { i, ch -> if (ch == 'x') drawRect(color, Offset(i * p, r * p), Size(p, p)) } }
    }
}
