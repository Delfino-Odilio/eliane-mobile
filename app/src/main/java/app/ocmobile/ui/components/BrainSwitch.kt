package app.ocmobile.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.Hybrid
import app.ocmobile.data.OpenRouter
import app.ocmobile.runtime.RuntimeState
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc

/**
 * The brain button in the chat: ONE button that toggles the single active brain.
 * Local on = online off; tap it and online turns on while the local server is turned
 * off (and the other way around) — exclusive, via [Hybrid.switchBrain], which never
 * restarts the server in a loop. Tapping towards online without an OpenRouter key
 * opens the connection screen instead of switching. The conversation context travels.
 */
@Composable
fun BrainSwitchBar(nav: Nav, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrainToggleButton(enabled = enabled, onNeedOnline = { nav.push(Route.OpenRouter) })
    }
}

/** The brain button itself, also used on the voice screen. */
@Composable
fun BrainToggleButton(enabled: Boolean = true, onNeedOnline: () -> Unit) {
    val c = Oc.c
    val mode by Hybrid.modeFlow.collectAsState()
    val rt by Graph.runtime.state.collectAsState()
    val localOn = rt is RuntimeState.Running
    val localStarting = rt is RuntimeState.Starting
    val onlineOn = OpenRouter.connected
    // "auto" shows the brain it resolves to; one tap makes the other one explicit
    val active = if (mode == "auto") Hybrid.chosenBrain() else mode
    val toOnline = active != "online"
    fun toggle() {
        // switching mid-answer used to stop the local server under a running reply
        if (!enabled) { Graph.chats.toasts.tryEmit("Espere a resposta terminar para trocar de cérebro."); return }
        val target = if (toOnline) "online" else "local"
        if (!Hybrid.switchBrain(target)) { onNeedOnline(); return }
        Graph.chats.toasts.tryEmit(
            if (target == "online")
                "Cérebro online ligado · OpenRouter — IA local desligada. Contexto levado junto."
            else
                "Cérebro local ligado, no aparelho — online desligado. Contexto levado junto."
        )
    }
    Row(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(c.accent.copy(alpha = 0.14f))
            .border(1.dp, c.accent.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
            .tap(onClick = ::toggle).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(if (active == "online") Ic.Globe else Ic.Cpu, tint = c.accent, size = 19.dp)
        Spacer(Modifier.width(8.dp))
        Txt(
            if (active == "online") "Cérebro: Online" else "Cérebro: IA local",
            size = 14.sp, weight = FontWeight.SemiBold, color = c.accent, raw = true,
        )
        Spacer(Modifier.width(7.dp))
        Box(
            Modifier.size(8.dp).clip(CircleShape).background(
                when {
                    active == "online" && onlineOn -> Color(0xFF3FA796)
                    active == "local" && localOn -> Color(0xFF3FA796)
                    active == "local" && localStarting -> Color(0xFFE0A33E)
                    else -> c.textDim.copy(alpha = 0.45f)
                }
            )
        )
        Spacer(Modifier.width(8.dp))
        Txt(
            when {
                active == "online" -> if (onlineOn) OpenRouter.modelName else "não conectado"
                localOn -> "conectada"
                localStarting -> "iniciando…"
                else -> "desligada"
            } + " · toque para trocar para " + if (toOnline) "online" else "local",
            size = 12.sp, color = c.textDim, raw = true, maxLines = 1,
        )
    }
}

/**
 * Small brain button for the home screen top bar, beside the usage ring: one tap
 * turns the online brain on and the local off (and back). Icon shows which brain
 * is active (chip = local, globe = online); the dot shows connected/starting/off.
 */
@Composable
fun BrainTopButton(nav: Nav) {
    val c = Oc.c
    val mode by Hybrid.modeFlow.collectAsState()
    val rt by Graph.runtime.state.collectAsState()
    val active = if (mode == "auto") Hybrid.chosenBrain() else mode
    val toOnline = active != "online"
    val dot = when {
        active == "online" && OpenRouter.connected -> Color(0xFF3FA796)
        active == "local" && rt is RuntimeState.Running -> Color(0xFF3FA796)
        active == "local" && rt is RuntimeState.Starting -> Color(0xFFE0A33E)
        else -> c.textDim.copy(alpha = 0.45f)
    }
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(c.surface)
            .border(1.dp, c.border, CircleShape)
            .tap {
                val target = if (toOnline) "online" else "local"
                if (!Hybrid.switchBrain(target)) nav.push(Route.OpenRouter)
                else Graph.chats.toasts.tryEmit(
                    if (target == "online") "Cérebro online ligado — IA local desligada."
                    else "Cérebro local ligado — online desligado."
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Ico(if (active == "online") Ic.Globe else Ic.Cpu, tint = c.accent, size = 18.dp)
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 7.dp)
                .size(7.dp).clip(CircleShape).background(dot)
        )
    }
}

/**
 * "Wait for her" indicator while a reply is loading: pulsing brain dot, animated
 * typing dots and a plain "aguarde" — so the user knows she is working, not stuck.
 */
@Composable
fun WaitingBubble(label: String = "Eliane está pensando… aguarde") {
    val c = Oc.c
    val t = rememberInfiniteTransition(label = "waiting")
    val ph by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
        label = "waiting-phase",
    )
    Row(
        Modifier.clip(RoundedCornerShape(18.dp)).background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(Ic.Sparkle, tint = c.accent, size = 17.dp)
        Spacer(Modifier.width(8.dp))
        Txt(label, size = 15.sp, color = c.textDim, raw = true)
        Spacer(Modifier.width(7.dp))
        repeat(3) { i ->
            val on = ((ph * 3).toInt() % 3) == i
            Box(
                Modifier.size(7.dp).graphicsLayer { alpha = if (on) 1f else 0.3f; scaleX = if (on) 1.25f else 1f; scaleY = scaleX }
                    .clip(CircleShape).background(c.accent)
            )
            if (i < 2) Spacer(Modifier.width(4.dp))
        }
    }
}
