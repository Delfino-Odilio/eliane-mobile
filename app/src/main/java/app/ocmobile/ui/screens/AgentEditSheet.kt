package app.ocmobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.AgentSettings
import app.ocmobile.ui.components.OcSheet
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.Segmented
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.launch

private val PERMS = listOf("" to "Mode", "allow" to "Allow", "ask" to "Ask", "deny" to "Never")

/** One agent's model, instructions, temperature and permissions; [name] null creates a new agent. */
@Composable
fun AgentEditSheet(name: String?, onDone: () -> Unit) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(name.orEmpty()) }
    var description by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var temperature by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf("") }
    var bash by remember { mutableStateOf("") }
    var web by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(name) {
        if (name == null) return@LaunchedEffect
        val a = AgentSettings.read(name)
        description = a.description; model = a.model; prompt = a.prompt; temperature = a.temperature; edit = a.edit; bash = a.bash; web = a.webfetch
    }
    val modelName = model.takeIf { it.contains('/') }?.let { k -> Graph.catalog.model(k.substringBefore('/'), k.substringAfter('/'))?.name ?: k.substringAfter('/') }
    OcSheet(onDone, if (name == null) "New agent" else name.replaceFirstChar { it.uppercase() }, skipHalf = false) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp).heightIn(max = 660.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (name == null) OcTextField(title, { title = it }, placeholder = "Name, e.g. reviewer")
            OcTextField(description, { description = it }, placeholder = "What it's for (shown in the agent list)")
            SettingsGroup {
                SettingsRow("Model", subtitle = modelName ?: "The one picked in the chat", icon = Ic.Sparkle, chevron = true, onClick = { picking = true })
            }
            Txt("Instructions", size = 15.sp, color = c.textDim)
            OcTextField(prompt, { prompt = it }, placeholder = "How it should work, added to OpenCode's own prompt", singleLine = false, minLines = 4)
            OcTextField(temperature, { temperature = it.filter { ch -> ch.isDigit() || ch == '.' }.take(4) }, placeholder = "Temperature 0–2 (empty: the model's default)", keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
            Txt("May do without asking", size = 15.sp, color = c.textDim)
            Txt("Edit files", size = 14.sp); Segmented(PERMS, edit, { edit = it })
            Txt("Run commands", size = 14.sp); Segmented(PERMS, bash, { bash = it })
            Txt("Open web pages", size = 14.sp); Segmented(PERMS, web, { web = it })
            Txt("\"Mode\" follows the chat's permission mode.", size = 13.sp, color = c.textDim)
            val slug = AgentSettings.slug(title)
            Pill(if (busy) "Saving…" else "Save", {
                busy = true
                scope.launch {
                    runCatching { AgentSettings.save(AgentSettings.Agent(slug, description, model, prompt, temperature, edit, bash, web), new = name == null) }
                        .onSuccess { Graph.chats.toasts.tryEmit("Agent $slug saved"); onDone() }
                        .onFailure { Graph.chats.toasts.tryEmit(it.message ?: "Couldn't save the agent") }
                    busy = false
                }
            }, enabled = !busy && slug.isNotBlank(), modifier = Modifier.padding(top = 4.dp))
        }
    }
    if (picking) ModelPicker({ picking = false }, allowChatModel = true) { pid, mid -> model = if (pid.isBlank()) "" else "$pid/$mid"; picking = false }
}
