package app.ocmobile.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Looks that have their own empty screen instead of the OpenCode label. */
val lookHomes = setOf("chatgpt", "claude")

private class Idea(val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val sub: String, val prompt: String)

private fun ideas(code: Boolean) = if (code) listOf(
    Idea(Ic.Search, "Explain", "this project", "Look around this project and explain how it is put together."),
    Idea(Ic.Wrench, "Fix", "a failing build", "Run the build, find what fails and fix it."),
    Idea(Ic.ListCheck, "Plan", "a new feature", "Help me plan a new feature for this project: "),
    Idea(Ic.Diff, "Review", "my changes", "Review my uncommitted changes and point out problems."),
) else listOf(
    Idea(Ic.Edit, "Write", "or edit a text", "Help me write "),
    Idea(Ic.Globe, "Search", "the web", "Search the web for "),
    Idea(Ic.Sparkle, "Brainstorm", "a few ideas", "Brainstorm ideas for "),
    Idea(Ic.Code, "Code", "a small script", "Write a small script that "),
)

/** Empty screen for the look: each with its own character; tapping a suggestion puts the text in the input. */
@Composable
fun LookHome(id: String, code: Boolean, onPick: (String) -> Unit) {
    when (id) {
        "chatgpt" -> ChatGptHome(code, onPick)
        "claude" -> ClaudeHome(code)
    }
}

/**
 * Alternative Claude: a small coral mark over one serif line in the middle, nothing else, like the app.
 * The mark is Eliane's own pixel cloud in coral, not Claude's logo.
 */
@Composable
private fun ClaudeHome(code: Boolean) {
    val c = Oc.c
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.Canvas(Modifier.size(width = 48.dp, height = 28.dp)) {
            val u = size.width / 12f
            // the mascot's silhouette: a step on top, the body under it, two eyes cut out
            fun cell(x: Int, y: Int, w: Int, h: Int) = drawRect(c.accent, androidx.compose.ui.geometry.Offset(x * u, y * u), androidx.compose.ui.geometry.Size(w * u, h * u))
            cell(3, 0, 6, 2); cell(0, 2, 12, 5)
            drawRect(c.bg, androidx.compose.ui.geometry.Offset(4 * u, 3 * u), androidx.compose.ui.geometry.Size(u, 2 * u))
            drawRect(c.bg, androidx.compose.ui.geometry.Offset(7 * u, 3 * u), androidx.compose.ui.geometry.Size(u, 2 * u))
        }
        Spacer(Modifier.height(14.dp))
        Txt(if (code) "What needs fixing?" else "Let's noodle", size = 28.sp, family = app.ocmobile.ui.theme.SerifDisplay)
    }
}

// Hairline: mono label, a wide heading with one blue word, a list separated by 1px lines
@Composable
private fun ChatGptHome(code: Boolean, onPick: (String) -> Unit) {
    val c = Oc.c
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Txt(if (code) "What are we working on?" else "What can I help with?", size = 25.sp, family = Oc.heading, weight = FontWeight.SemiBold, align = TextAlign.Center)
        Spacer(Modifier.height(26.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ideas(code).forEach { i ->
                Row(
                    Modifier.clip(CircleShape).border(1.dp, c.border, CircleShape).tap { onPick(i.prompt) }.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Ico(i.icon, tint = c.textDim, size = 16.dp)
                    Spacer(Modifier.width(8.dp))
                    Txt("${i.title} ${i.sub}", size = 14.sp, color = c.textDim, maxLines = 1)
                }
            }
        }
    }
}

