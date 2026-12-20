package app.ocmobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.data.Plot
import app.ocmobile.ui.theme.Oc

/** Curve colors after the accent: calm, told apart in light and dark. */
private val CURVES = listOf(Color(0xFFE0A33A), Color(0xFF3FB98B), Color(0xFFE46AA0), Color(0xFF8B7CF6), Color(0xFF5EA0F2))

/** A ```plot block drawn as a graph: grid, axes with numbers, the curves and points, a legend under it. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlotBlock(src: String, modifier: Modifier = Modifier) {
    val c = Oc.c
    val spec = remember(src) { Plot.parse(src) }
    val (y0, y1) = remember(spec) { if (spec.y0 != null && spec.y1 != null) spec.y0 to spec.y1 else Plot.autoY(spec) }
    val measurer = rememberTextMeasurer()
    val colors = listOf(c.accent) + CURVES
    val labelStyle = TextStyle(color = c.textDim, fontSize = 10.sp)
    Column(modifier.fillMaxWidth().widthIn(max = 640.dp).clip(Oc.round(14.dp)).background(c.surface).border(1.dp, c.border, Oc.round(14.dp)).padding(12.dp)) {
        spec.title?.let { Txt(it, Modifier.padding(start = 4.dp, bottom = 6.dp), size = 14.sp, weight = androidx.compose.ui.text.font.FontWeight.Medium, raw = true) }
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.45f)) {
            val left = 34.dp.toPx(); val bottom = 18.dp.toPx(); val top = 6.dp.toPx(); val right = 8.dp.toPx()
            val w = size.width - left - right; val h = size.height - top - bottom
            fun px(x: Double) = (left + (x - spec.x0) / (spec.x1 - spec.x0) * w).toFloat()
            fun py(y: Double) = (top + (y1 - y) / (y1 - y0) * h).toFloat()
            // grid and numbers
            val sx = Plot.step(spec.x1 - spec.x0); val sy = Plot.step(y1 - y0, 5)
            var gx = kotlin.math.ceil(spec.x0 / sx) * sx
            while (gx <= spec.x1 + 1e-9) {
                val X = px(gx)
                drawLine(c.border.copy(alpha = 0.5f), Offset(X, top), Offset(X, top + h), 1f)
                val t = measurer.measure(Plot.label(gx), labelStyle)
                drawText(t, topLeft = Offset((X - t.size.width / 2f).coerceIn(left - 4f, size.width - t.size.width.toFloat()), top + h + 3.dp.toPx()))
                gx += sx
            }
            var gy = kotlin.math.ceil(y0 / sy) * sy
            while (gy <= y1 + 1e-9) {
                val Y = py(gy)
                drawLine(c.border.copy(alpha = 0.5f), Offset(left, Y), Offset(left + w, Y), 1f)
                val t = measurer.measure(Plot.label(gy), labelStyle)
                drawText(t, topLeft = Offset(left - t.size.width - 4.dp.toPx(), Y - t.size.height / 2f))
                gy += sy
            }
            // the axes through zero, when zero is on screen
            if (0.0 in spec.x0..spec.x1) drawLine(c.textDim.copy(alpha = 0.7f), Offset(px(0.0), top), Offset(px(0.0), top + h), 1.5f)
            if (0.0 in y0..y1) drawLine(c.textDim.copy(alpha = 0.7f), Offset(left, py(0.0)), Offset(left + w, py(0.0)), 1.5f)
            // curves: broken where the value is undefined or jumps across the whole view (asymptotes)
            val n = (w / 1.5f).toInt().coerceIn(200, 900)
            spec.curves.forEachIndexed { k, cv ->
                val path = Path(); var pen = false; var prev = Double.NaN
                for (j in 0..n) {
                    val x = spec.x0 + (spec.x1 - spec.x0) * j / n
                    val y = cv.f(x)
                    if (!y.isFinite() || (prev.isFinite() && kotlin.math.abs(y - prev) > (y1 - y0) * 2)) { pen = false; prev = y; continue }
                    val Y = py(y.coerceIn(y0 - (y1 - y0) * 3, y1 + (y1 - y0) * 3))
                    if (pen) path.lineTo(px(x), Y) else { path.moveTo(px(x), Y); pen = true }
                    prev = y
                }
                clipRect(left, top, left + w, top + h) { drawPath(path, colors[k % colors.size], style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)) }
            }
            spec.points.forEach { (x, y) ->
                if (x in spec.x0..spec.x1 && y in y0..y1) drawCircle(c.text, 3.5.dp.toPx(), Offset(px(x), py(y)))
            }
        }
        if (spec.curves.size > 1 || spec.errors.isNotEmpty()) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
            spec.curves.forEachIndexed { k, cv ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 14.dp, height = 2.dp).background(colors[k % colors.size]))
                    Spacer(Modifier.width(6.dp))
                    Txt(cv.label, size = 12.sp, color = c.textDim, family = Oc.mono, raw = true)
                }
            }
            spec.errors.forEach { Txt(app.ocmobile.data.I18n.t("Couldn't read:") + " " + app.ocmobile.data.I18n.t(it), size = 12.sp, color = c.danger, raw = true) }
        }
    }
}
