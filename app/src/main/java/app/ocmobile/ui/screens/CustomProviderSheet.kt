package app.ocmobile.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.CustomProviders
import app.ocmobile.data.CustomProviders.Kind
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.OcSheet
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.Segmented
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.launch

/** Pollinations models that are cheap and call tools, ticked first when the list comes back. */
private val POLLINATIONS_PICKS = listOf("openai/gpt-5.4-nano", "deepseek/deepseek-v4.1-flash-1017", "tencent/hy4-flash", "minimax/minimax-m3.1-flash")

/**
 * Your own server (issue #8) or Pollinations with a key: the address and key, "Find models" asks the
 * server what it has, you tick the ones to show in the model menu. [pollinations] fixes the address.
 */
@Composable
fun CustomProviderSheet(pollinations: Boolean, onDone: () -> Unit) {
    val c = Oc.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(Kind.OpenAI) }
    var name by remember { mutableStateOf(if (pollinations) "Pollinations" else "") } // i18n-ignore
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    val found = remember { mutableStateListOf<CustomProviders.Model>() }
    val picked = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var looked by remember { mutableStateOf(false) }
    val base = if (pollinations) CustomProviders.POLLINATIONS_BASE else CustomProviders.normalize(kind, url)

    OcSheet(onDone, if (pollinations) "Pollinations key" else "Your own server", skipHalf = false) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp).heightIn(max = 640.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (pollinations) {
                Txt("Without a key Pollinations now takes only short prompts, shorter than OpenCode's own. With a key from enter.pollinations.ai it works again; requests are paid from your Pollinations balance.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                SmallButton("Get a key", { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://enter.pollinations.ai/keys")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) })
            } else {
                Segmented(Kind.entries.map { it.name to it.title.substringBefore('-') }, kind.name, { kind = Kind.valueOf(it); looked = false; found.clear() })
                Txt(kind.hint, size = 14.sp, color = c.textDim)
                OcTextField(name, { name = it }, placeholder = "Name, e.g. Home server")
                OcTextField(url, { url = it; looked = false }, placeholder = if (kind == Kind.Ollama) "192.168.1.20:11434" else "https://my-server.example/v1", mono = true)
                if (url.isNotBlank()) app.ocmobile.data.HttpGuard.warning(base)?.let {
                    Txt(it, size = 14.sp, color = c.danger, lineHeight = 20.sp, raw = true)
                }
            }
            OcTextField(key, { key = it; looked = false }, placeholder = if (pollinations) "sk_…" else "API key (leave empty if none)", password = true, mono = true)
            Pill(if (busy) "Asking the server…" else "Find models", {
                busy = true; error = null
                scope.launch {
                    runCatching { CustomProviders.fetchModels(kind, base, key.trim()) }
                        .onSuccess { list ->
                            found.clear(); found.addAll(list); picked.clear()
                            // nothing ticked by itself: a server lists every model it has, also ones the key can't use,
                            // and hundreds of them at once made the provider fail to save. A short list is ticked whole.
                            val wanted = if (pollinations) list.filter { it.id in POLLINATIONS_PICKS }.ifEmpty { list.take(4) } else if (list.size <= 8) list else emptyList()
                            picked.addAll(wanted.map { it.id })
                            if (list.isEmpty()) error = "The server didn't list its models. Type a model name below."
                        }
                        .onFailure { error = it.message ?: "Couldn't reach ${base}" }
                    looked = true; busy = false
                }
            }, enabled = !busy && (pollinations && key.isNotBlank() || !pollinations && url.isNotBlank()), modifier = Modifier.fillMaxWidth(), filled = false)
            if (found.isNotEmpty()) {
                Txt("Show in the model menu: tick the ones your key can use (${picked.size} of ${found.size})", size = 15.sp, color = c.textDim)
                if (found.size > 8) OcTextField(filter, { filter = it }, placeholder = "Search models", mono = true)
                found.filter { filter.isBlank() || it.id.contains(filter.trim(), true) || it.name.contains(filter.trim(), true) }.forEach { m ->
                    val on = m.id in picked
                    Row(Modifier.fillMaxWidth().clip(Oc.round(12.dp)).clickable { if (on) picked.remove(m.id) else picked.add(m.id) }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Ico(if (on) Ic.Check else Ic.Plus, size = 18.dp, tint = if (on) c.accent else c.textDim)
                        Spacer(Modifier.width(10.dp))
                        Txt(m.name, size = 15.sp, maxLines = 1)
                    }
                }
            }
            // your own model ids, always: the server's list may lack the one you need (or not list any)
            if (looked || pollinations) {
                Txt("Your own model IDs, separated by commas", size = 14.sp, color = c.textDim)
                OcTextField(manual, { manual = it }, placeholder = "e.g. llama3.1:8b, gpt-4.1-mini", mono = true, singleLine = false)
            }
            error?.let { Txt(it, size = 14.sp, color = c.danger) }
            val typed = manual.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() && found.none { f -> f.id == it } }
            val models = found.filter { it.id in picked } + typed.distinct().map { CustomProviders.Model(it, it) }
            Pill("Save", {
                busy = true
                scope.launch {
                    val id = if (pollinations) CustomProviders.POLLINATIONS_KEY_ID else CustomProviders.slug(name.ifBlank { base.substringAfter("://").substringBefore('/') })
                    runCatching { CustomProviders.save(id, name.ifBlank { id }, kind, base, key.trim(), models, priced = pollinations) }
                        .onSuccess { Graph.chats.toasts.tryEmit("${name.ifBlank { id }} added: ${models.size} models in the model menu"); onDone() }
                        .onFailure { error = app.ocmobile.data.I18n.t("Couldn't save the provider") + ": " + (it.message ?: it.javaClass.simpleName) }
                    busy = false
                }
            }, enabled = !busy && models.isNotEmpty(), modifier = Modifier.fillMaxWidth())
        }
    }
}
