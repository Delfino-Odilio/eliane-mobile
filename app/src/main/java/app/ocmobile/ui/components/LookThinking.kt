package app.ocmobile.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/*
 * "Agent is working": each look has its own character, not just its own color:
 * Terminal: the TUI spinner and seconds; ChatGPT: a pulsing dot; Kimi and eliane: the mascot thinks.
 */

/** Indicator for the look; null means the look uses the shared one (Claude icons). */
@Composable
internal fun lookThinking(work: Work, modifier: Modifier): Boolean {
    when (Oc.look.id) {
        "terminal" -> TerminalThinking(work, modifier)
        "chatgpt" -> ChatGptThinking(work, modifier)
        "kimi" -> KimiThinking(work, modifier)
        "cloud" -> CloudThinking(work, modifier)
        else -> return false
    }
    return true
}

/** Seconds since work started. */
@Composable
private fun elapsed(): Long {
    val start = remember { System.currentTimeMillis() }
    var now by remember { mutableLongStateOf(start) }
    app.ocmobile.ui.theme.WhileStarted { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    return (now - start) / 1000
}

private fun mmss(s: Long) = "%d:%02d".format(s / 60, s % 60)

private val Work.verb get() = when (this) {
    Work.Think -> "thinking"; Work.Read -> "reading files"; Work.Write -> "typing"; Work.Edit -> "editing code"
    Work.Run -> "running a command"; Work.Search -> "searching"; Work.Web -> "browsing the web"; Work.Plan -> "planning"
    Work.Wait -> "waiting for the provider"; Work.Other -> "working"
}

// ---------- Terminal ----------

@Composable
private fun TerminalThinking(work: Work, modifier: Modifier) {
    val c = Oc.c
    val frames = "⠋⠙⠹⠸⠼⠴⠦⠧⠇⠏"
    val t = rememberInfiniteTransition(label = "tui")
    val f by t.animateFloat(0f, frames.length.toFloat(), infiniteRepeatable(tween(800, easing = LinearEasing)), label = "f")
    val s = elapsed()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Txt(frames[f.toInt().coerceIn(0, frames.length - 1)].toString(), size = 15.sp, color = c.accent, family = Oc.mono)
        Spacer(Modifier.width(10.dp))
        Txt(work.label, size = 15.sp, family = Oc.mono)
        Txt("  ${s}s, stop to interrupt", size = 13.sp, color = c.textDim, family = Oc.mono, maxLines = 1)
    }
}

// ---------- ChatGPT ----------

@Composable
private fun ChatGptThinking(work: Work, modifier: Modifier) {
    val c = Oc.c
    val t = rememberInfiniteTransition(label = "gpt")
    val k by t.animateFloat(0.72f, 1f, infiniteRepeatable(tween(650, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "k")
    val x by t.animateFloat(-0.4f, 1.4f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "x")
    Row(modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).graphicsLayer { scaleX = k; scaleY = k }.clip(CircleShape).background(c.text))
        if (work != Work.Think) {
            Spacer(Modifier.width(12.dp))
            val w = 240f
            Text(
                work.label,
                style = TextStyle(
                    fontSize = 15.sp, fontFamily = Oc.body,
                    brush = Brush.linearGradient(0f to c.textDim, 0.5f to c.text, 1f to c.textDim, start = Offset(x * w - w / 2, 0f), end = Offset(x * w + w / 2, 0f)),
                ),
            )
        }
    }
}

// ---------- Kimi ----------

@Composable
private fun KimiThinking(work: Work, modifier: Modifier) {
    val c = Oc.c
    val t = rememberInfiniteTransition(label = "kimi")
    val dots by t.animateFloat(0f, 4f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "dots")
    Row(modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        KimiMascot(Modifier.size(28.dp), c.accent, thinking = true)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.clip(CircleShape).background(c.surfaceHigh).padding(horizontal = 14.dp, vertical = 7.dp)) {
            Txt(app.ocmobile.data.I18n.t(work.label) + ".".repeat(dots.toInt().coerceAtMost(3)), size = 14.sp, color = c.textDim, raw = true)
        }
    }
}

/**
 * The Kimi mascot: a light blue "cushion" with eyes. Usually blinks and looks around;
 * when thinking it looks up and squints.
 */
@Composable
fun KimiMascot(modifier: Modifier, color: Color, thinking: Boolean = false) {
    // battery saver / animations off: open eyes, looking straight
    if (!app.ocmobile.ui.theme.rememberMotionEnabled()) return KimiMascotFrame(modifier, color, thinking, 1f, 0f)
    val t = rememberInfiniteTransition(label = "mascot")
    val blink by t.animateFloat(1f, 1f, infiniteRepeatable(keyframes {
        durationMillis = 3600
        1f at 0; 1f at 3300; 0.1f at 3420; 1f at 3560
    }), label = "blink")
    val look by t.animateFloat(-1f, 1f, infiniteRepeatable(tween(if (thinking) 1200 else 2600), RepeatMode.Reverse), label = "look")
    KimiMascotFrame(modifier, color, thinking, blink, look)
}

@Composable
private fun KimiMascotFrame(modifier: Modifier, color: Color, thinking: Boolean, blink: Float, look: Float) {
    Canvas(modifier) {
        val s = size.minDimension
        drawRoundRect(color, Offset.Zero, Size(s, s), CornerRadius(s * 0.42f))
        val ew = s * 0.11f
        val eh = s * (if (thinking) 0.16f else 0.24f) * blink
        val cy = s * (if (thinking) 0.4f else 0.47f)
        val dx = s * 0.05f * look
        for (x in listOf(s * 0.36f, s * 0.64f)) {
            drawRoundRect(Color.White, Offset(x + dx - ew / 2, cy - eh / 2), Size(ew, eh), CornerRadius(ew / 2))
        }
    }
}
