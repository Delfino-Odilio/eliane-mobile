package app.ocmobile.ui.components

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.OpenRouter
import app.ocmobile.runtime.RuntimeState
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.theme.Oc

/**
 * Visible brain switcher right above the composer: IA local x provedor online x automático,
 * each with a connected dot. One tap switches to the provider the user wants (and is
 * connected to); tapping Online without a key opens the OpenRouter connection screen.
 * The conversation context travels with the switch (see Hybrid), both ways.
 */
@Composable
fun BrainSwitchBar(nav: Nav) {
    val c = Oc.c
    var mode by remember { mutableStateOf(Graph.prefs.brainMode) }
    val rt by Graph.runtime.state.collectAsState()
    val localOn = rt is RuntimeState.Running
    val onlineOn = OpenRouter.connected
    fun pick(m: String) {
        if (m == "online" && !onlineOn) { nav.push(Route.OpenRouter); return }
        mode = m; Graph.prefs.brainMode = m
        when (m) {
            "local" -> {
                Graph.prefs.aiMode = "local"
                if (!localOn && !Graph.devices.isRemote) runCatching { Graph.runtime.startServer() }
                Graph.chats.toasts.tryEmit("Agora responde a IA local, no aparelho — contexto da conversa levado junto.")
            }
            "online" -> {
                Graph.prefs.aiMode = "openrouter"
                Graph.chats.toasts.tryEmit("Agora responde o provedor online · OpenRouter — contexto da conversa levado junto.")
            }
            else -> {
                if (onlineOn) Graph.prefs.aiMode = "openrouter"
                Graph.chats.toasts.tryEmit("Automático: um cérebro por vez — online se conectado, senão local.")
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt("Cérebro:", size = 13.sp, color = c.textDim, raw = true)
        Spacer(Modifier.width(8.dp))
        BrainChip("IA local", localOn, mode == "local") { pick("local") }
        Spacer(Modifier.width(6.dp))
        BrainChip("Online", onlineOn, mode == "online") { pick("online") }
        Spacer(Modifier.width(6.dp))
        BrainChip("Auto", null, mode == "auto") { pick("auto") }
        Spacer(Modifier.weight(1f))
        Txt(
            when (mode) {
                "local" -> if (localOn) "local conectada" else "local iniciando…"
                "online" -> if (onlineOn) OpenRouter.modelName else "online não conectado"
                else -> if (onlineOn) "auto: online" else "auto: local"
            },
            size = 12.sp, color = c.textDim, raw = true, maxLines = 1,
        )
    }
}

@Composable
private fun BrainChip(label: String, connected: Boolean?, selected: Boolean, onClick: () -> Unit) {
    val c = Oc.c
    Row(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(if (selected) c.accent.copy(alpha = 0.16f) else c.surfaceHigh.copy(alpha = 0.6f))
            .border(1.dp, if (selected) c.accent.copy(alpha = 0.6f) else c.border, RoundedCornerShape(999.dp))
            .tap(onClick = onClick).padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (connected != null) {
            Box(
                Modifier.size(8.dp).clip(CircleShape)
                    .background(if (connected) Color(0xFF3FA796) else c.textDim.copy(alpha = 0.45f))
            )
            Spacer(Modifier.width(6.dp))
        }
        Txt(
            label, size = 13.sp, raw = true,
            weight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) c.accent else c.text,
        )
        if (selected) Txt(" ✓", size = 13.sp, color = c.accent, weight = FontWeight.SemiBold, raw = true)
    }
}
