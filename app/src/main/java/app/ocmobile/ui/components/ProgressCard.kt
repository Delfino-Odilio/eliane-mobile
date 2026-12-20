package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.data.Todo
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc

/**
 * The agent's plan over the input while it works, like Claude Code's task list: "Progress 2/4" and the step
 * it is on, and under it every step with an empty ring, a half ring for the current one and a check for the
 * done ones. A tap on the header folds it to one line. It comes from OpenCode's todo list, so it follows the
 * agent live. When the agent stops it folds to one line and stays until the next message asks for something else.
 * The cross puts this plan away; a new plan (other steps) shows again.
 */
@Composable
fun ProgressCard(todos: List<Todo>, working: Boolean, sessionId: String, fresh: Boolean) {
    val c = Oc.c
    val steps = todos.filter { it.status != "cancelled" }
    val done = steps.count { it.status == "completed" }
    // a finished plan stays while it belongs to the last reply
    val key = "plan:$sessionId:" + steps.joinToString("\n") { it.content }.hashCode()
    val show = steps.size >= 2 && (working || done < steps.size || fresh) && !Dismissed.has(key)
    // open while the agent works, folded to one line when it stops; a tap decides for good
    var userOpen by rememberSaveable(sessionId) { mutableStateOf<Boolean?>(null) }
    val open = userOpen ?: working
    AnimatedVisibility(show, enter = fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + expandVertically(tween(Mo.SMALL, easing = Mo.Out)), exit = fadeOut(tween(Mo.TAP, easing = Mo.Out)) + shrinkVertically(tween(Mo.SMALL, easing = Mo.Out))) {
        val current = steps.firstOrNull { it.status == "in_progress" } ?: steps.firstOrNull { it.status == "pending" }
        val turn by animateFloatAsState(if (open) 0f else -90f, tween(Mo.SMALL, easing = Mo.Out), label = "progressChevron")
        val shape = Oc.round(18.dp)
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 3.dp).fillMaxWidth().clip(shape)
                // solid page colour with a hairline: the reply under it must not show through the steps
                .background(c.bg).border(1.dp, c.border, shape).animateContentSize(tween(Mo.SMALL, easing = Mo.Out)),
        ) {
            Row(
                Modifier.fillMaxWidth().tap(scale = 1f) { userOpen = !open }.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProgressRing(done, steps.size)
                Spacer(Modifier.width(10.dp))
                Txt("Progress", size = 14.sp, weight = FontWeight.Medium)
                Txt(" $done/${steps.size}", size = 14.sp, color = c.textDim, raw = true)
                if (current != null && !open) {
                    Spacer(Modifier.width(10.dp))
                    Txt(current.content, Modifier.weight(1f), size = 14.sp, color = c.textDim, maxLines = 1, raw = true)
                } else Spacer(Modifier.weight(1f))
                Ico(Ic.ChevronDown, tint = c.textDim, size = 16.dp, modifier = Modifier.rotate(turn))
                Box(Modifier.size(34.dp).clip(CircleShape).tap(scale = 0.9f) { Dismissed.add(key) }, contentAlignment = Alignment.Center) {
                    Ico(Ic.Close, tint = c.textDim, size = 15.dp)
                }
            }
            if (open) Column(
                Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp, top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                steps.forEach { t ->
                    Row(verticalAlignment = Alignment.Top) {
                        Box(Modifier.padding(top = 2.dp)) { StepMark(t.status) }
                        Spacer(Modifier.width(10.dp))
                        // the agent's own words, never translated; a done step is struck through
                        androidx.compose.material3.Text(
                            t.content, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, fontFamily = Oc.body,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            color = when (t.status) { "completed" -> c.textDim; "in_progress" -> c.text; else -> c.text.copy(alpha = 0.82f) },
                            fontWeight = if (t.status == "in_progress") FontWeight.Medium else null,
                            textDecoration = if (t.status == "completed") TextDecoration.LineThrough else null,
                        )
                    }
                }
            }
        }
    }
}

/** The header's mark: a thin ring that fills up as steps get done. */
@Composable
private fun ProgressRing(done: Int, total: Int) {
    val c = Oc.c
    val part by animateFloatAsState(if (total == 0) 0f else done.toFloat() / total, tween(Mo.SCREEN, easing = Mo.Out), label = "progressRing")
    Box(Modifier.size(16.dp).drawBehind {
        val sw = 1.5.dp.toPx(); val inset = sw / 2
        val tl = androidx.compose.ui.geometry.Offset(inset, inset)
        val sz = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw)
        drawArc(c.text.copy(alpha = 0.16f), 0f, 360f, false, tl, sz, style = Stroke(sw))
        if (part > 0f) drawArc(c.text, -90f, 360f * part, false, tl, sz, style = Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    })
}

/** Empty ring to do, a half-filled ring for the step in hand, a check in a ring when it's done. */
@Composable
internal fun StepMark(status: String) {
    val c = Oc.c
    when (status) {
        // ink only, like the rest of Eliane: a done step is a filled dot with a check cut out of it
        "completed" -> Box(Modifier.size(18.dp).clip(CircleShape).background(c.text.copy(alpha = 0.78f)), contentAlignment = Alignment.Center) {
            Ico(Ic.Check, tint = c.bg, size = 12.dp)
        }
        "in_progress" -> Box(Modifier.size(18.dp).clip(CircleShape).border(1.5.dp, c.text, CircleShape).drawBehind {
            drawArc(c.text, -90f, 180f, true, androidx.compose.ui.geometry.Offset(4.dp.toPx(), 4.dp.toPx()),
                androidx.compose.ui.geometry.Size(size.width - 8.dp.toPx(), size.height - 8.dp.toPx()))
        })
        else -> Box(Modifier.size(18.dp).clip(CircleShape).border(1.5.dp, c.textDim.copy(alpha = 0.6f), CircleShape))
    }
}
