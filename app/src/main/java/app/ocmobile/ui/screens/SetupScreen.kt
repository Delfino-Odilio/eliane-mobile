package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.screenBackdrop
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.runtime.RuntimeState
import app.ocmobile.ui.components.Heading
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.launch

/** The four stages of the install, in order, and the step names the runtime reports for each. */
private val STAGES = listOf(
    "Download Ubuntu" to listOf("Preparing", "Downloading Ubuntu"), // i18n-ignore
    "Unpack it" to listOf("Unpacking Ubuntu"), // i18n-ignore
    "Install OpenCode" to listOf("Downloading OpenCode", "Installing OpenCode"), // i18n-ignore
    "Check that it starts" to listOf("Checking startup"), // i18n-ignore
)

private fun stageOf(step: String) = STAGES.indexOfFirst { (_, steps) -> steps.any { step.startsWith(it) } }.coerceAtLeast(0)

/**
 * First launch: Ubuntu and OpenCode go inside the app. Laid out like the welcome before it: the cloud, a title,
 * then the four stages as a checklist, the one in progress with its bar. The raw log waits under "Details".
 */
@Composable
fun SetupScreen(rt: RuntimeState) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    val log by Graph.runtime.log.collectAsState()
    var details by remember { mutableStateOf(false) }
    val failed = rt is RuntimeState.InstallFailed
    val current = (rt as? RuntimeState.Installing)?.let { stageOf(it.step) } ?: if (failed) -1 else 0
    // the last stage reached, so a failure still shows where it stopped
    var reached by remember { mutableStateOf(0) }
    if (current > reached) reached = current

    Column(Modifier.fillMaxSize().screenBackdrop("SetupScreen1").statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp), verticalArrangement = Arrangement.Center) {
            Spacer(Modifier.height(48.dp))
            app.ocmobile.ui.components.PixelCloud(Modifier.size(width = 150.dp, height = 102.dp), thinking = rt is RuntimeState.Installing, cue = 0)
            Spacer(Modifier.height(28.dp))
            Heading(if (failed) "Setup stopped" else "Setting up Eliane", size = 34.sp)
            Spacer(Modifier.height(10.dp))
            Txt(
                if (failed) (rt as RuntimeState.InstallFailed).message
                else "Ubuntu and OpenCode go inside the app, once. About 110 MB, so Wi-Fi is better.",
                size = 18.sp, color = if (failed) c.danger else c.textDim, lineHeight = 25.sp,
            )
            Spacer(Modifier.height(32.dp))
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                STAGES.forEachIndexed { i, (title, _) ->
                    val state = when {
                        failed -> if (i < reached) Stage.Done else if (i == reached) Stage.Failed else Stage.Waiting
                        rt is RuntimeState.Installing -> if (i < current) Stage.Done else if (i == current) Stage.Now else Stage.Waiting
                        else -> Stage.Waiting
                    }
                    StageRow(title, state, (rt as? RuntimeState.Installing)?.takeIf { i == current })
                }
            }
            if (log.isNotEmpty() && rt !is RuntimeState.NotInstalled) {
                Spacer(Modifier.height(24.dp))
                Txt(if (details) "Hide details" else "Details", Modifier.clip(Oc.pill).tap { details = !details }.padding(vertical = 6.dp), size = 14.sp, color = c.textDim)
                AnimatedVisibility(details, enter = fadeIn(tween(Mo.SMALL, easing = Mo.Out)) + expandVertically(tween(Mo.MEDIUM, easing = Mo.Out)), exit = fadeOut(tween(Mo.TAP, easing = Mo.Out)) + shrinkVertically(tween(Mo.SMALL, easing = Mo.Out))) {
                    Txt(
                        log.takeLast(8).joinToString("\n"), size = 11.sp, color = c.textDim, family = Oc.mono, maxLines = 10, raw = true,
                        modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(Oc.round(14.dp)).background(c.codeBg).padding(12.dp),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        // the main button, where the welcome had its own: only when there is something to press
        if (rt !is RuntimeState.Installing) Box(
            Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp).fillMaxWidth().height(56.dp).clip(Oc.pill).background(c.text)
                .tap { scope.launch { Graph.runtime.install() } },
            contentAlignment = Alignment.Center,
        ) { Txt(if (failed) "Try again" else "Set up", size = 17.sp, color = c.bg, weight = FontWeight.Medium) }
    }
}

private enum class Stage { Waiting, Now, Done, Failed }

@Composable
private fun StageRow(title: String, state: Stage, now: RuntimeState.Installing?) {
    val c = Oc.c
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            when (state) {
                Stage.Done -> Ico(Ic.Check, tint = c.text, size = 20.dp)
                Stage.Now -> Spinner(18.dp, color = c.text, stroke = 2.dp)
                Stage.Failed -> Box(Modifier.size(8.dp).clip(CircleShape).background(c.danger))
                Stage.Waiting -> Box(Modifier.size(6.dp).clip(CircleShape).background(c.border))
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 16.sp, weight = if (state == Stage.Now) FontWeight.Medium else FontWeight.Normal, color = if (state == Stage.Waiting) c.textDim else c.text)
            if (now != null) {
                val p by animateFloatAsState((now.progress ?: 0f).coerceIn(0f, 1f), tween(Mo.MEDIUM, easing = Mo.Out), label = "stage")
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(c.border)) {
                    if (now.progress != null) Box(Modifier.fillMaxWidth(p.coerceAtLeast(0.02f)).height(2.dp).background(c.text))
                }
                val pct = now.progress?.let { "${(it * 100).toInt()}%" }
                val line = listOfNotNull(pct, now.detail.takeIf { it.isNotBlank() }).joinToString(", ")
                if (line.isNotBlank()) Txt(line, Modifier.padding(top = 6.dp), size = 13.sp, color = c.textDim, raw = true)
            }
        }
    }
}
