package app.ocmobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.Integrations
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.Chip
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcSheet
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop

/** Settings → Integrations (issue #7): bots and bridges in OpenCode's config, started and stopped here. */
@Composable
fun IntegrationsScreen(nav: Nav) {
    val c = Oc.c
    var list by remember { mutableStateOf(emptyList<Integrations.Integration>()) }
    var open by remember { mutableStateOf<Integrations.Integration?>(null) }
    LaunchedEffect(Unit) { Integrations.installSkill(); list = Integrations.all() }
    Column(Modifier.fillMaxSize().screenBackdrop("Integrations")) {
        TopBar("Integrations", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            Txt(
                "Bots and bridges: a Telegram or Discord bot that answers with your agent, a webhook, anything. Their chats show in the chat list with the history. Ask Eliane to \"make a Telegram bot integration\" and it appears here.",
                size = 15.sp, color = c.textDim, lineHeight = 21.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            if (list.isEmpty()) app.ocmobile.ui.components.EmptyState(app.ocmobile.ui.theme.Ic.Puzzle, "No integrations yet", "Ask Eliane in a chat to make one. They live in ~/.config/opencode/integrations inside the environment.", Modifier.padding(top = 24.dp))
            else SettingsGroup {
                list.forEach { i ->
                    SettingsRow(i.name, subtitle = i.description.ifBlank { i.command }, icon = Ic.Bot, chevron = true,
                        trailing = { if (Integrations.isRunning(i.id)) Chip("Running", color = c.ok) }, onClick = { open = i })
                }
            }
        }
    }
    open?.let { i -> IntegrationSheet(i) { open = null; list = Integrations.all() } }
}

@Composable
private fun IntegrationSheet(i: Integrations.Integration, onDone: () -> Unit) {
    val c = Oc.c
    val values = remember(i.id) { mutableStateMapOf<String, String>().apply { putAll(Integrations.values(i)) } }
    var log by remember { mutableStateOf(Integrations.log(i)) }
    val on = Integrations.isRunning(i.id)
    LaunchedEffect(on) { while (on) { kotlinx.coroutines.delay(1500); log = Integrations.log(i) } }
    OcSheet(onDone, i.name, skipHalf = false) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp).heightIn(max = 640.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (i.description.isNotBlank()) Txt(i.description, size = 15.sp, color = c.textDim)
            Txt(app.ocmobile.data.I18n.t("Runs:") + " " + i.command, size = 13.sp, color = c.textDim, family = Oc.mono, raw = true)
            i.settings.forEach { s ->
                Txt(s.label, size = 14.sp, color = c.textDim)
                OcTextField(values[s.key].orEmpty(), { values[s.key] = it }, placeholder = s.key, password = s.secret, mono = true)
            }
            Pill(if (on) "Stop" else "Save and start", {
                if (on) Integrations.stop(i.id)
                else {
                    Integrations.saveValues(i, values.toMap())
                    runCatching { Integrations.start(i) }.onFailure { Graph.chats.toasts.tryEmit(it.message ?: "Couldn't start it") }
                }
            }, modifier = Modifier.fillMaxWidth(), filled = !on)
            if (log.isNotBlank()) {
                Txt("Log", size = 14.sp, color = c.textDim)
                Txt(log.takeLast(2000), size = 12.sp, color = c.textDim, family = Oc.mono, raw = true)
            }
        }
    }
}
