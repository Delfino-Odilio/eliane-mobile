package app.ocmobile.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.ocmobile.ui.theme.rememberMotionEnabled
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The sign of 0.0.4, from the almost wallpaper: a ball of dots turning slowly, lit from the upper left, and a thin
 * ring around it with a small moon running along it. Behind the ball the ring and the moon are hidden. Flat dots
 * and one hairline, no glow.
 */
@Composable
fun OrbitMark(modifier: Modifier, dot: Color, line: Color) {
    val motion = rememberMotionEnabled()
    val t = rememberInfiniteTransition(label = "orbit")
    val spin by t.animateFloat(0f, 1f, infiniteRepeatable(tween(48_000, easing = LinearEasing), RepeatMode.Restart), label = "spin")
    val moon by t.animateFloat(0f, 1f, infiniteRepeatable(tween(9_000, easing = LinearEasing), RepeatMode.Restart), label = "moon")
    // points spread evenly over the ball (a Fibonacci spiral), like the wallpaper's grid of dots
    val points = remember {
        val n = 520
        val golden = PI * (3 - sqrt(5.0))
        List(n) { i ->
            val y = 1 - (i + 0.5) / n * 2
            val r = sqrt(1 - y * y)
            val a = golden * i
            Triple((cos(a) * r).toFloat(), y.toFloat(), (sin(a) * r).toFloat())
        }
    }
    Canvas(modifier) {
        val r = size.minDimension * 0.34f
        val cx = size.width / 2; val cy = size.height / 2
        val turn = (if (motion) spin else 0.12f) * 2 * PI.toFloat()
        val tilt = 0.32f
        val dotR = 2.6.dp.toPx()
        // light from the upper left and the front
        val lx = -0.45f; val ly = -0.55f; val lz = 0.70f

        // the ring: a circle on a plane laid almost flat and turned a little, as on the wallpaper
        val ringR = r * 1.62f
        val lay = 0.30f; val roll = -0.21f
        fun ring(a: Float): Triple<Float, Float, Float> {
            val x0 = cos(a) * ringR; val z0 = sin(a) * ringR
            val y1 = -z0 * sin(lay); val z1 = z0 * cos(lay)
            val x2 = x0 * cos(roll) - y1 * sin(roll); val y2 = x0 * sin(roll) + y1 * cos(roll)
            return Triple(x2, y2, z1)
        }
        fun hidden(x: Float, y: Float, z: Float) = z < 0 && x * x + y * y < r * r
        val stroke = 1.dp.toPx()

        fun drawRing(front: Boolean) {
            val steps = 240
            var prev = ring(0f)
            for (i in 1..steps) {
                val cur = ring(i * 2 * PI.toFloat() / steps)
                val isFront = (prev.third + cur.third) / 2 >= 0
                if (isFront == front && !hidden(prev.first, prev.second, prev.third) && !hidden(cur.first, cur.second, cur.third))
                    drawLine(line, Offset(cx + prev.first, cy + prev.second), Offset(cx + cur.first, cy + cur.second), stroke)
                prev = cur
            }
        }

        val m = ring((if (motion) moon else 0.1f) * 2 * PI.toFloat())
        fun drawMoon() { if (!hidden(m.first, m.second, m.third)) drawCircle(dot, 3.2.dp.toPx(), Offset(cx + m.first, cy + m.second)) }

        drawRing(front = false)
        if (m.third < 0) drawMoon()
        for ((px, py, pz) in points) {
            // turn around the vertical axis, then tip the top toward us
            val x = px * cos(turn) + pz * sin(turn)
            val z0 = -px * sin(turn) + pz * cos(turn)
            val y = py * cos(tilt) - z0 * sin(tilt)
            val z = py * sin(tilt) + z0 * cos(tilt)
            if (z <= 0.02f) continue
            val lit = (x * lx + y * ly + z * lz).coerceAtLeast(0f)
            // dots shrink toward the edge and into the shade, as the wallpaper's do
            val k = (0.35f + 0.65f * z) * (0.55f + 0.45f * lit)
            drawCircle(dot.copy(alpha = dot.alpha * (0.35f + 0.65f * lit)), dotR * k, Offset(cx + x * r, cy + y * r))
        }
        drawRing(front = true)
        if (m.third >= 0) drawMoon()
    }
}
