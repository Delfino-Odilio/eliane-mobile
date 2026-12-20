package app.ocmobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.Levels
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.launch

/**
 * The reasoning level list, the same in every look: a heading, one row per level with its strength in bars
 * and a line on what it is for, and at the end the tester, which asks the model at each level and keeps
 * the ones that answer. [mark] draws the selected mark in the look's own way.
 */
@Composable
fun EffortMenu(onPicked: () -> Unit, pad: Dp = 24.dp, mark: @Composable () -> Unit) {
    val c = Oc.c
    val prefs = Graph.prefs
    val scope = rememberCoroutineScope()
    val providers by Graph.catalog.providers.collectAsState()
    val pid = prefs.providerId
    val mid = prefs.modelId
    val m = providers.firstOrNull { it.id == pid }?.models?.get(mid)
    val testing = Levels.running == "$pid/$mid"
    Column(Modifier.fillMaxWidth()) {
        Txt("How long the model thinks before it answers", Modifier.padding(horizontal = pad, vertical = 10.dp), size = 14.sp, color = c.textDim, lineHeight = 19.sp)
        LevelRow("Auto", "Let the model decide", null, prefs.variant.isBlank(), null, pad, mark) { prefs.variant = ""; app.ocmobile.data.ChatModels.picked(); onPicked() }
        val names = Levels.ordered(m)
        // while the test runs, every tried level shows, the ones it has just added too
        val shown = if (testing) (names + Levels.TESTED).distinct().sortedBy { n -> Levels.ALL.indexOfFirst { it.id == n } } else names
        shown.forEach { n ->
            val lv = Levels.of(n)
            LevelRow(lv.title, lv.sub.ifBlank { null }, lv.bars, prefs.variant == n, Levels.result(pid, mid, n), pad, mark) {
                if (!testing) { prefs.variant = n; app.ocmobile.data.ChatModels.picked(); onPicked() }
            }
        }
        Row(
            Modifier.fillMaxWidth().tap(scale = 1f, enabled = !testing && m != null) { scope.launch { Levels.test(pid, mid) } }.padding(horizontal = pad, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Txt(if (testing) "Testing levels…" else "Test levels", size = 17.sp, weight = FontWeight.Medium, color = c.link, maxLines = 1)
                Txt("Asks the model once at each level and keeps the ones it answers", Modifier.padding(top = 3.dp), size = 14.sp, color = c.textDim, lineHeight = 19.sp)
            }
            if (testing) { Spacer(Modifier.width(12.dp)); Spinner(20.dp) }
        }
    }
}

@Composable
private fun LevelRow(
    title: String, sub: String?, bars: Int?, selected: Boolean, result: Levels.Result?, pad: Dp,
    mark: @Composable () -> Unit, onClick: () -> Unit,
) {
    val c = Oc.c
    Row(Modifier.fillMaxWidth().tap(scale = 1f, onClick = onClick).padding(horizontal = pad, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Bars(bars, if (selected) c.link else c.text)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 18.sp, weight = FontWeight.Medium, color = if (selected) c.link else c.text, maxLines = 1)
            if (sub != null) Txt(sub, Modifier.padding(top = 3.dp), size = 14.sp, color = c.textDim, lineHeight = 19.sp, maxLines = 2)
            if (result is Levels.Result.Failed) Txt(result.why, Modifier.padding(top = 3.dp), size = 13.sp, color = c.danger, lineHeight = 17.sp, maxLines = 2, raw = true)
        }
        when (result) {
            is Levels.Result.Running -> { Spacer(Modifier.width(12.dp)); Spinner(18.dp) }
            is Levels.Result.Works -> { Spacer(Modifier.width(12.dp)); Txt("Works", size = 13.sp, color = c.ok, maxLines = 1) }
            is Levels.Result.Failed -> { Spacer(Modifier.width(12.dp)); Txt("Refused", size = 13.sp, color = c.danger, maxLines = 1) }
            null -> Unit
        }
        if (selected) { Spacer(Modifier.width(12.dp)); mark() }
    }
}

/** Strength as four rising bars, as many lit as the level is strong; Auto (null) has a dashed look: all faint. */
@Composable
private fun Bars(lit: Int?, color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width / 7
        for (i in 0 until 4) {
            val h = size.height * (0.3f + 0.7f * (i + 1) / 4)
            val on = lit != null && i < lit
            drawRoundRect(
                if (on) color else color.copy(alpha = .22f),
                Offset(i * w * 2f, size.height - h), Size(w, h), CornerRadius(w / 2, w / 2),
            )
        }
    }
}
