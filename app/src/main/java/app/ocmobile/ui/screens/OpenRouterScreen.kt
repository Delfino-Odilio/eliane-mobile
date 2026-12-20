package app.ocmobile.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.ocmobile.Graph
import app.ocmobile.data.OpenRouter
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.ChoiceRow
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private val KEY_REGEX = Regex("sk-or-[A-Za-z0-9_\\-]{20,}")

/**
 * OpenRouter direct mode: create the key on openrouter.ai, paste it here, pick a model and chat —
 * straight to the OpenRouter API, with no local OpenCode server. The local mode stays in Settings.
 */
@Composable
fun OpenRouterScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    val prefs = Graph.prefs
    val scope = rememberCoroutineScope()

    var key by remember { mutableStateOf(prefs.openRouterKey) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<OpenRouter.Model>>(emptyList()) }
    var showModels by remember { mutableStateOf(false) }
    var voice by remember { mutableStateOf(false) }

    val history = remember { mutableStateListOf<Pair<String, String>>().also { it.addAll(loadHistory()) } }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var streaming by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    fun saveHistory() {
        val arr = JSONArray()
        history.takeLast(60).forEach { (role, content) -> arr.put(JSONObject().put("role", role).put("content", content)) }
        prefs.openRouterHistory = arr.toString()
    }

    fun connect(candidate: String) {
        val k = candidate.trim()
        if (k.isBlank() || busy) return
        busy = true; error = null; status = "Conferindo a chave na OpenRouter…"
        scope.launch {
            try {
                val label = OpenRouter.validate(k)
                prefs.openRouterKey = k; key = k
                prefs.aiMode = "openrouter"
                prefs.signedIn = "openrouter"; prefs.loginSeen = true
                status = "$label. Modo direto ligado: chat e voz falam com a OpenRouter, sem servidor local."
                if (models.isEmpty()) models = OpenRouter.models()
            } catch (e: Exception) {
                error = e.message ?: "Não consegui validar a chave. Confira a internet e tente de novo."
                status = null
            } finally { busy = false }
        }
    }

    fun send(text: String) {
        val t = text.trim()
        if (t.isBlank() || sending) return
        // "pede para a Muse …": vai para a fila da Muse do usuário, não para a OpenRouter
        app.ocmobile.data.MuseBridge.command(t)?.let { draft = ""; status = it; return }
        if (prefs.openRouterKey.isBlank()) { error = "Conecte sua chave da OpenRouter primeiro, no passo a passo acima."; return }
        draft = ""; error = null
        history.add("user" to t); saveHistory()
        sending = true; streaming = ""
        scope.launch {
            try {
                val reply = OpenRouter.chat(history.toList()) { streaming = it }
                history.add("assistant" to reply); saveHistory()
            } catch (e: Exception) {
                error = e.message ?: "A OpenRouter não respondeu. Tente de novo."
            } finally { sending = false; streaming = "" }
        }
    }

    // coming back from the browser with the key copied: pick it up by itself, like ConnectScreen does
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME && prefs.openRouterKey.isBlank()) {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                KEY_REGEX.find(text)?.let { key = it.value; connect(it.value) }
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(Unit) {
        OpenRouter.pendingText?.let { pending -> OpenRouter.pendingText = null; send(pending) }
    }
    LaunchedEffect(history.size, streaming) {
        val last = history.size + if (streaming.isNotEmpty() || sending) 1 else 0
        if (last > 0) runCatching { listState.animateScrollToItem(last - 1) }
    }

    Column(Modifier.fillMaxSize().screenBackdrop("OpenRouterScreen").imePadding()) {
        TopBar("OpenRouter", left = { IconBtn(Ic.Back, { nav.pop() }) }, right = {
            IconBtn(Ic.Mic, { voice = true })
        })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Txt("IA direto da OpenRouter, sem servidor local", size = 20.sp, weight = FontWeight.Medium, raw = true)
            Spacer(Modifier.height(8.dp))
            Txt(
                "Em vez de criar um OpenCode local no celular (que o Android 14+ pode encerrar sozinho), " +
                    "a Eliane fala direto com a OpenRouter pela internet. Você cria a chave no site deles e cola aqui.",
                size = 15.sp, color = c.textDim, lineHeight = 21.sp, raw = true,
            )
            Spacer(Modifier.height(16.dp))
            Txt("1. Abra a página de chaves da OpenRouter e faça login (pode ser com Google).", size = 15.sp, lineHeight = 21.sp, raw = true)
            Spacer(Modifier.height(6.dp))
            Txt("2. Toque em “Create Key”, dê um nome (ex.: Eliane) e copie a chave que aparece.", size = 15.sp, lineHeight = 21.sp, raw = true)
            Spacer(Modifier.height(6.dp))
            Txt("3. Volte para cá: se copiou a chave, o app pega sozinho. Ou cole no campo abaixo.", size = 15.sp, lineHeight = 21.sp, raw = true)
            Spacer(Modifier.height(14.dp))
            Pill("Abrir openrouter.ai/keys", {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OpenRouter.KEYS_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, modifier = Modifier.fillMaxWidth(), icon = Ic.External)
            Spacer(Modifier.height(14.dp))
            OcTextField(key, { key = it }, placeholder = "Cole a chave da OpenRouter (sk-or-…)", password = true, mono = true)
            Spacer(Modifier.height(10.dp))
            Pill(if (busy) "Conferindo…" else "Conectar e validar a chave", { connect(key) }, enabled = key.trim().length > 12 && !busy, modifier = Modifier.fillMaxWidth())
            status?.let { Spacer(Modifier.height(10.dp)); Txt(it, size = 14.sp, color = c.ok, lineHeight = 19.sp, raw = true) }
            error?.let { Spacer(Modifier.height(10.dp)); Txt(it, size = 14.sp, color = c.danger, lineHeight = 19.sp, raw = true) }
            Spacer(Modifier.height(18.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt("Modo direto (OpenRouter)", size = 16.sp, raw = true)
                    Txt("Desligado: volta ao OpenCode local no celular.", size = 13.sp, color = c.textDim, raw = true)
                }
                OcSwitch(prefs.aiMode == "openrouter") { on -> prefs.aiMode = if (on) "openrouter" else "local" }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt("Modelo", size = 16.sp, raw = true)
                    Txt(OpenRouter.modelName, size = 13.sp, color = c.textDim, raw = true)
                }
                Box(Modifier.clip(CircleShape).border(1.dp, c.border, CircleShape).tap {
                    showModels = !showModels
                    if (showModels && models.isEmpty()) scope.launch { models = OpenRouter.models() }
                }.padding(horizontal = 16.dp, vertical = 10.dp)) { Txt(if (showModels) "Fechar" else "Trocar", size = 14.sp, raw = true) }
            }
            if (showModels) {
                Spacer(Modifier.height(8.dp))
                ChoiceRow("Modelos gratuitos (automático)", prefs.openRouterModel == "openrouter/free",
                    onClick = { prefs.openRouterModel = "openrouter/free"; prefs.openRouterModelName = "Modelos gratuitos (automático)" },
                    subtitle = "openrouter/free · a OpenRouter escolhe um modelo grátis disponível", badge = "grátis")
                if (models.isEmpty()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spinner(20.dp); Spacer(Modifier.width(12.dp))
                        Txt("Buscando modelos na OpenRouter…", size = 14.sp, color = c.textDim, raw = true)
                    }
                }
                models.take(40).forEach { m ->
                    ChoiceRow(m.name, prefs.openRouterModel == m.id,
                        onClick = { prefs.openRouterModel = m.id; prefs.openRouterModelName = m.name },
                        subtitle = m.id, badge = if (m.free) "grátis" else null)
                }
                Txt("Modelos sem o selo “grátis” consomem créditos da sua conta OpenRouter.", size = 13.sp, color = c.textDim, raw = true, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Txt("Conversa direta", Modifier.weight(1f), size = 17.sp, weight = FontWeight.Medium, raw = true)
                if (history.isNotEmpty()) Box(Modifier.clip(CircleShape).tap { history.clear(); saveHistory() }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Txt("Limpar", size = 14.sp, color = c.textDim, raw = true)
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        LazyColumn(state = listState, modifier = Modifier.weight(1.4f).fillMaxWidth().padding(horizontal = 20.dp)) {
            items(history) { (role, content) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = if (role == "user") Arrangement.End else Arrangement.Start) {
                    Box(
                        Modifier.clip(Oc.round(18.dp))
                            .background(if (role == "user") c.userBubble else c.surface)
                            .border(1.dp, c.border, Oc.round(18.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) { Txt(content, size = 15.sp, lineHeight = 21.sp, raw = true) }
                }
            }
            if (sending) item {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Start) {
                    Box(
                        Modifier.clip(Oc.round(18.dp)).background(c.surface).border(1.dp, c.border, Oc.round(18.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        if (streaming.isBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                            Spinner(16.dp); Spacer(Modifier.width(10.dp)); Txt("Pensando…", size = 15.sp, color = c.textDim, raw = true)
                        } else Txt(streaming, size = 15.sp, lineHeight = 21.sp, raw = true)
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                OcTextField(draft, { draft = it }, placeholder = "Pergunte qualquer coisa…", singleLine = false, minLines = 1)
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(if (draft.isBlank() || sending) c.surfaceHigh else c.text)
                    .tap(enabled = draft.isNotBlank() && !sending) { send(draft) },
                contentAlignment = Alignment.Center,
            ) { Ico(Ic.ArrowUp, tint = if (draft.isBlank() || sending) c.textDim else c.bg, size = 22.dp) }
        }
    }
    if (voice) VoiceMode(null) { voice = false }
}

private fun loadHistory(): List<Pair<String, String>> = runCatching {
    val arr = JSONArray(Graph.prefs.openRouterHistory.ifBlank { "[]" })
    (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val role = o.optString("role"); val content = o.optString("content")
        if (role.isBlank() || content.isBlank()) null else role to content
    }
}.getOrDefault(emptyList())
