package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.rememberMotionEnabled

/**
 * Charts and pictures the agent draws with text, like in the Claude app: a ```chart block becomes a line,
 * bar or pie chart from its numbers, a ```svg block becomes the picture. While the block is still being
 * written the card shows a drawing animation over its whole area instead of half a chart.
 */
object Charts {
    const val INSTRUCTION = "To show a chart, write a ```chart block: `type: line` (or bar, pie), `title: ...`, " + // i18n-ignore
        "`x: label1, label2, ...` (the categories), optional `y: axis name`, then one series per line as `name: 1, 2, 3` " + // i18n-ignore
        "(numbers only, as many as the x labels). To show a picture, write it as SVG in a ```svg block (viewBox, flat " + // i18n-ignore
        "shapes, no scripts or external images). The app draws both; don't add code or links to them."

    data class Spec(val type: String, val title: String?, val x: List<String>, val yName: String?, val series: List<Pair<String, List<Double>>>)

    fun parse(src: String): Spec {
        var type = "line"; var title: String? = null; var x = emptyList<String>(); var yName: String? = null
        val series = ArrayList<Pair<String, List<Double>>>()
        src.lines().forEach { raw ->
            val l = raw.trim(); val i = l.indexOf(':'); if (i <= 0) return@forEach
            val k = l.substring(0, i).trim(); val v = l.substring(i + 1).trim()
            when (k.lowercase()) {
                "type" -> type = v.lowercase()
                "title" -> title = v
                "x", "labels" -> x = v.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                "y", "ylabel" -> yName = v
                else -> v.split(',').mapNotNull { it.trim().replace(" ", "").toDoubleOrNull() }.takeIf { it.isNotEmpty() }?.let { series += k to it }
            }
        }
        val n = series.maxOfOrNull { it.second.size } ?: 0
        if (x.size < n) x = x + (x.size until n).map { "${it + 1}" }
        return Spec(type, title, x, yName, series)
    }

    /** A round step for the y grid: 1, 2 or 5 times a power of ten. */
    fun step(range: Double, lines: Int = 5): Double {
        if (range <= 0) return 1.0
        val raw = range / lines
        val p = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(raw)))
        return listOf(1.0, 2.0, 5.0, 10.0).first { it * p >= raw } * p
    }

    fun label(v: Double): String = if (v == kotlin.math.floor(v) && kotlin.math.abs(v) < 1e12) v.toLong().toString() else "%.1f".format(v)
}

/** The card around a chart or a picture: an icon in a ring and the title on top, like in Claude. */
@Composable
private fun RichCard(icon: ImageVector, title: String?, content: @Composable () -> Unit) {
    val c = Oc.c
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().widthIn(max = 640.dp).clip(shape).background(c.surface).border(1.dp, c.border, shape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, c.border, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Ico(icon, tint = c.text, size = 20.dp) }
            Spacer(Modifier.width(14.dp))
            Txt(title ?: "", Modifier.weight(1f), size = 18.sp, weight = FontWeight.SemiBold, maxLines = 2)
        }
        Spacer(Modifier.padding(top = 12.dp))
        content()
    }
}

/**
 * The animation while a block is still being written, over the whole area of the card: a faint grid, and a line
 * (for a chart) or a wave of dots (for a picture) drawing itself across, again and again. Flat, no glow.
 */
@Composable
fun DrawingArea(picture: Boolean, modifier: Modifier = Modifier) {
    val c = Oc.c
    val motion = rememberMotionEnabled()
    val t by if (motion) rememberInfiniteTransition(label = "draw").animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "t")
        else remember { androidx.compose.runtime.mutableFloatStateOf(0.6f) }
    Canvas(modifier.fillMaxWidth().aspectRatio(1.45f).clip(RoundedCornerShape(14.dp))) {
        val w = size.width; val h = size.height
        if (picture) {
            // a dot grid; a diagonal wave sweeps over it and lifts the dots it passes
            val gap = 18.dp.toPx(); val cols = (w / gap).toInt(); val rows = (h / gap).toInt()
            val ox = (w - (cols - 1) * gap) / 2; val oy = (h - (rows - 1) * gap) / 2
            for (i in 0 until cols) for (j in 0 until rows) {
                val d = ((i.toFloat() / cols + j.toFloat() / rows) / 2f)
                val k = (1f - kotlin.math.abs(((t * 1.4f - 0.2f) - d)) * 6f).coerceIn(0f, 1f)
                drawCircle(androidx.compose.ui.graphics.lerp(c.border, c.text, k), radius = (1.4f + 1.8f * k).dp.toPx(), center = Offset(ox + i * gap, oy + j * gap))
            }
        } else {
            // a quiet grid, and a line that draws itself left to right with a dot at its tip
            for (i in 1..4) drawLine(c.border, Offset(0f, h * i / 5f), Offset(w, h * i / 5f), 1f)
            for (i in 1..5) drawLine(c.border, Offset(w * i / 6f, 0f), Offset(w * i / 6f, h), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            val p = Path(); val end = (t * 1.15f).coerceAtMost(1f)
            var last = Offset.Zero
            val steps = 60
            for (s in 0..(steps * end).toInt()) {
                val x = s / steps.toFloat()
                val y = 0.55f - 0.25f * kotlin.math.sin(x * 5.2f + 0.6f) * (0.6f + 0.4f * x) - 0.18f * x
                last = Offset(x * w, y * h)
                if (s == 0) p.moveTo(last.x, last.y) else p.lineTo(last.x, last.y)
            }
            val fade = if (t > 0.87f) 1f - (t - 0.87f) / 0.13f else 1f
            drawPath(p, c.text.copy(alpha = fade), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(c.text.copy(alpha = fade), 4.dp.toPx(), last)
        }
    }
}

private val SERIES = listOf(Color(0xFF4A7DFB), Color(0xFFE0A33A), Color(0xFF3FB98B), Color(0xFFE46AA0), Color(0xFF8B7CF6))

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ChartBlock(src: String, done: Boolean) {
    val c = Oc.c
    val spec = remember(src) { Charts.parse(src) }
    val ok = done && spec.series.isNotEmpty() && spec.x.isNotEmpty()
    RichCard(Ic.Chart, spec.title ?: if (done) null else "Drawing a chart…") {
        AnimatedContent(ok, label = "chart", transitionSpec = { fadeIn(tween(Mo.MEDIUM, easing = Mo.Out)) togetherWith fadeOut(tween(Mo.SMALL, easing = Mo.Out)) }) { ready ->
            if (!ready) DrawingArea(picture = false)
            else Column {
                val colors = if (spec.series.size == 1) listOf(c.accent) else SERIES
                if (spec.type == "pie") PieChart(spec, colors) else AxisChart(spec, colors)
                if (spec.type == "pie" || spec.series.size > 1 || spec.series.first().first.isNotBlank()) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val names = if (spec.type == "pie") spec.x else spec.series.map { it.first }
                    names.forEachIndexed { i, n ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(colors[i % colors.size])); Spacer(Modifier.width(8.dp))
                            Txt(n, size = 14.sp, color = c.textDim, raw = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AxisChart(spec: Charts.Spec, colors: List<Color>) {
    val c = Oc.c
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = c.textDim, fontSize = 11.sp)
    val all = spec.series.flatMap { it.second }
    val lo0 = if (spec.type == "bar") minOf(0.0, all.min()) else all.min(); val hi0 = all.max()
    val st = Charts.step((hi0 - lo0).takeIf { it > 0 } ?: 1.0)
    val lo = kotlin.math.floor(lo0 / st) * st; val hi = kotlin.math.ceil(hi0 / st) * st + if (hi0 == lo0) st else 0.0
    // the chart grows in once, from the baseline
    val grow = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { grow.animateTo(1f, tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1.45f)) {
        val left = 36.dp.toPx(); val bottom = 22.dp.toPx(); val top = 6.dp.toPx(); val right = 6.dp.toPx()
        val w = size.width - left - right; val h = size.height - top - bottom
        fun py(v: Double) = (top + (hi - v) / (hi - lo) * h).toFloat()
        var g = lo
        while (g <= hi + 1e-9) {
            val y = py(g); drawLine(c.border, Offset(left, y), Offset(left + w, y), 1f)
            val t = measurer.measure(Charts.label(g), style); drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y - t.size.height / 2f))
            g += st
        }
        val n = spec.x.size
        val slot = w / n
        spec.x.forEachIndexed { i, lab ->
            val cx = left + slot * (i + 0.5f)
            if (spec.type != "bar") drawLine(c.border, Offset(cx, top), Offset(cx, top + h), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            val t = measurer.measure(lab, style, maxLines = 1)
            if (n <= 8 || i % ((n + 7) / 8) == 0) drawText(t, topLeft = Offset(cx - t.size.width / 2f, top + h + 5.dp.toPx()))
        }
        val k = grow.value
        val base = py(maxOf(lo, 0.0))
        spec.series.forEachIndexed { si, (_, vals) ->
            val col = colors[si % colors.size]
            if (spec.type == "bar") {
                val bw = slot * 0.7f / spec.series.size
                vals.take(n).forEachIndexed { i, v ->
                    val x = left + slot * i + slot * 0.15f + bw * si
                    val y = base + (py(v) - base) * k
                    drawRoundRect(col, Offset(x, minOf(y, base)), Size(bw * 0.86f, kotlin.math.abs(base - y)), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
                }
            } else {
                val p = Path()
                vals.take(n).forEachIndexed { i, v ->
                    val o = Offset(left + slot * (i + 0.5f), base + (py(v) - base) * k)
                    if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y)
                }
                drawPath(p, col, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                if (n <= 16) vals.take(n).forEachIndexed { i, v -> drawCircle(col, 3.dp.toPx(), Offset(left + slot * (i + 0.5f), base + (py(v) - base) * k)) }
            }
        }
    }
    spec.yName?.let { Txt(it, Modifier.padding(top = 2.dp), size = 12.sp, color = c.textDim, raw = true) }
}

@Composable
private fun PieChart(spec: Charts.Spec, colors: List<Color>) {
    val c = Oc.c
    val vals = spec.series.first().second.map { maxOf(it, 0.0) }
    val sum = vals.sum().takeIf { it > 0 } ?: 1.0
    val grow = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { grow.animateTo(1f, tween(480, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth(0.62f).aspectRatio(1f)) {
            var a = -90f
            val stroke = size.minDimension * 0.18f
            vals.forEachIndexed { i, v ->
                val sweep = (v / sum * 360f).toFloat() * grow.value
                drawArc(colors[i % colors.size], a, (sweep - 1.5f).coerceAtLeast(0f), false, Offset(stroke / 2, stroke / 2), Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
                a += sweep
            }
        }
    }
}

/** A picture the agent wrote as SVG: drawn once the block is complete, the drawing animation until then. */
@Composable
fun SvgBlock(src: String, done: Boolean) {
    val ctx = LocalContext.current
    val title = remember(src) { Regex("<title>([^<]{1,80})</title>").find(src)?.groupValues?.get(1)?.trim() }
    RichCard(Ic.Image, title ?: if (done) "Picture" else "Drawing a picture…") {
        AnimatedContent(done, label = "svg", transitionSpec = { fadeIn(tween(Mo.SCREEN, easing = Mo.Out)) togetherWith fadeOut(tween(Mo.SMALL, easing = Mo.Out)) }) { ready ->
            if (!ready) DrawingArea(picture = true)
            else {
                val req = remember(src) {
                    coil3.request.ImageRequest.Builder(ctx).data(src.toByteArray()).decoderFactory(coil3.svg.SvgDecoder.Factory()).build()
                }
                coil3.compose.AsyncImage(req, contentDescription = title, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth)
            }
        }
    }
}
