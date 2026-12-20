package app.ocmobile.ui.components

import app.ocmobile.ui.theme.Mo

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc

/** How much a notice asks for attention: the color of its mark, never of the whole card. */
enum class Tone { Calm, Wait, Bad }

/**
 * One look for everything the chat has to say about itself (a stopped reply, a limit, a provider that
 * doesn't answer, an error), the same as the input and the Progress card: a lifted flat surface with a
 * hairline, a small round mark in the tone's color, the title, a line on what to do, and compact buttons.
 * No red slabs: even a bad case is a dot of color, the way on is in ink.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Notice(
    icon: ImageVector,
    title: String,
    body: String? = null,
    tone: Tone = Tone.Calm,
    modifier: Modifier = Modifier,
    /** A live line under the text, like "Next attempt in 12 min". */
    meta: (@Composable () -> Unit)? = null,
    /** The raw error, behind "Details". */
    details: String? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val c = Oc.c
    val mark = when (tone) { Tone.Calm -> c.textDim; Tone.Wait -> c.warn; Tone.Bad -> c.danger }
    var open by remember(details) { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().clip(Oc.round(20.dp))
            .background(androidx.compose.ui.graphics.lerp(c.surface, c.surfaceHigh, 0.5f))
            .border(1.dp, c.border, Oc.round(20.dp)).animateContentSize(tween(Mo.SMALL, easing = Mo.Out))
            .padding(start = 14.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(mark.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                Ico(icon, tint = mark, size = 16.dp)
            }
            Spacer(Modifier.width(12.dp))
            Txt(title, Modifier.weight(1f), size = 16.sp, weight = FontWeight.Medium, lineHeight = 21.sp)
        }
        // the text lines up with the title, not with the mark
        Column(Modifier.padding(start = 42.dp)) {
            body?.let { Txt(it, Modifier.padding(top = 4.dp), size = 14.sp, color = c.textDim, lineHeight = 20.sp) }
            meta?.let { Box(Modifier.padding(top = 8.dp)) { it() } }
            if (actions != null || details != null) FlowRow(
                Modifier.padding(top = 12.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                actions?.invoke()
                if (details != null) Row(
                    Modifier.height(36.dp).clip(Oc.pill).tap(scale = 1f) { open = !open }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Txt("Details", size = 14.sp, color = c.textDim)
                    Spacer(Modifier.width(2.dp))
                    Ico(Ic.ChevronDown, tint = c.textDim, size = 16.dp, modifier = Modifier.rotate(if (open) 180f else 0f))
                }
            }
            if (open && details != null) Txt(
                details, Modifier.padding(top = 8.dp).fillMaxWidth().clip(Oc.round(12.dp)).background(c.text.copy(alpha = 0.05f)).padding(10.dp),
                size = 12.sp, color = c.textDim, family = Oc.mono, lineHeight = 17.sp, raw = true,
            )
        }
    }
}

/** A notice's button: ink for the way on, a hairline for the rest, danger only in the words' color. */
@Composable
fun NoticeButton(text: String, onClick: () -> Unit, primary: Boolean = false, danger: Boolean = false) {
    val c = Oc.c
    val fg: Color = if (primary) c.bg else if (danger) c.danger else c.text
    Box(
        Modifier.height(36.dp).clip(Oc.pill)
            .then(if (primary) Modifier.background(c.text) else Modifier.border(1.dp, if (danger) c.danger.copy(alpha = 0.35f) else c.border, Oc.pill))
            .tap(onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, size = 14.sp, color = fg, weight = FontWeight.Medium, maxLines = 1) }
}

/** A live line with a clock: "Next attempt in 12 min". */
@Composable
fun NoticeMeta(text: String) {
    val c = Oc.c
    Row(verticalAlignment = Alignment.CenterVertically) {
        Ico(Ic.Clock, tint = c.textDim, size = 14.dp)
        Spacer(Modifier.width(6.dp))
        Txt(text, size = 13.sp, color = c.textDim)
    }
}
