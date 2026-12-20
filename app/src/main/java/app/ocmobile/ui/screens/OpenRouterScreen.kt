package app.ocmobile.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.ChoiceRow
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

private val KEY_REGEX = Regex("sk-or-[A-Za-z0-9_\\-]{20,}")

/**
 * OpenRouter configuration ONLY — there is no separate conversation here anymore.
 * Connected, Eliane answers in her current chat (and by voice) with the online brain and
 * her hidden prompt, the local server stopped; on a device/offline task both brains race
 * and only the fastest reply is generated, labelled by which brain made it (see Hybrid).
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
    var direct by remember { mutableStateOf(prefs.aiMode == "openrouter") }
    var hybrid by remember { mutableStateOf(prefs.hybridRace) }

    fun connect(candidate: String) {
        val k = candidate.trim()
        if (k.isBlank() || busy) return
        busy = true; error = null; status = "Conferindo a chave na OpenRouter…"
        scope.launch {
            try {
                val label = OpenRouter.validate(k)
                prefs.openRouterKey = k; key = k
                prefs.aiMode = "openrouter"; prefs.brainMode = "auto"; direct = true
                prefs.signedIn = "openrouter"; prefs.loginSeen = true
                // online brain takes over the current chat: the local server stops
                runCatching { Graph.runtime.stopServer() }
                status = "$label. Conectado: a Eliane responde no chat atual dela (e na voz) pelo cérebro online, com o servidor local parado."
                if (models.isEmpty()) models = OpenRouter.models()
            } catch (e: Exception) {
                error = e.message ?: "Não consegui validar a chave. Confira a internet e tente de novo."
                status = null
            } finally { busy = false }
        }
    }

    // coming back from the browser with the key copied: pick it up by itself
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

    Column(Modifier.fillMaxSize().screenBackdrop("OpenRouterScreen").imePadding()) {
        TopBar("OpenRouter", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Txt("Cérebro online da Eliane, no chat atual dela", size = 20.sp, weight = FontWeight.Medium, raw = true)
            Txt(
                "Conectando a OpenRouter, não abre tela nova de conversa: a Eliane responde no chat atual " +
                    "e na voz pelo servidor online, com o prompt dela, e o servidor local para. " +
                    "Numa atividade no dispositivo ou offline, o cérebro local entra junto: os dois trabalham " +
                    "ao mesmo tempo, só uma resposta é gerada — a mais rápida — e embaixo dela aparece de qual cérebro veio.",
                size = 15.sp, color = c.textDim, lineHeight = 21.sp, raw = true,
            )
            Spacer(Modifier.height(6.dp))
            Txt("1. Abra a página de chaves da OpenRouter e faça login (pode ser com Google).", size = 15.sp, lineHeight = 21.sp, raw = true)
            Txt("2. Toque em “Create Key”, dê um nome (ex.: Eliane) e copie a chave que aparece.", size = 15.sp, lineHeight = 21.sp, raw = true)
            Txt("3. Volte para cá: se copiou a chave, o app pega sozinho. Ou cole no campo abaixo.", size = 15.sp, lineHeight = 21.sp, raw = true)
            Spacer(Modifier.height(4.dp))
            Pill("Abrir openrouter.ai/keys", {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OpenRouter.KEYS_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, modifier = Modifier.fillMaxWidth(), icon = Ic.External)
            OcTextField(key, { key = it }, placeholder = "Cole a chave da OpenRouter (sk-or-…)", password = true, mono = true)
            Pill(if (busy) "Conferindo…" else "Conectar e validar a chave", { connect(key) }, enabled = key.trim().length > 12 && !busy, modifier = Modifier.fillMaxWidth())
            status?.let { Txt(it, size = 14.sp, color = c.ok, lineHeight = 19.sp, raw = true) }
            error?.let { Txt(it, size = 14.sp, color = c.danger, lineHeight = 19.sp, raw = true) }
            Spacer(Modifier.height(8.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt("Cérebro online (OpenRouter)", size = 16.sp, raw = true)
                    Txt("Desligado: só o cérebro local (OpenCode no celular).", size = 13.sp, color = c.textDim, raw = true)
                }
                OcSwitch(direct) { on ->
                    direct = on; prefs.aiMode = if (on) "openrouter" else "local"; prefs.brainMode = if (on) "auto" else "local"
                    if (on && prefs.openRouterKey.isNotBlank()) runCatching { Graph.runtime.stopServer() }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt("Dois cérebros ao mesmo tempo", size = 16.sp, raw = true)
                    Txt(
                        "Online é a principal e repassa atividade no dispositivo/offline para o cérebro local assumir. Com o servidor local já rodando, os dois podem correr juntos e a resposta mais rápida vence.",
                        size = 13.sp, color = c.textDim, lineHeight = 18.sp, raw = true,
                    )
                }
                OcSwitch(hybrid) { on -> hybrid = on; prefs.hybridRace = on }
            }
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
                ChoiceRow("Modelos gratuitos (automático)", prefs.openRouterModel == "openrouter/free",
                    onClick = { prefs.openRouterModel = "openrouter/free"; prefs.openRouterModelName = "Modelos gratuitos (automático)" },
                    subtitle = "openrouter/free · a OpenRouter escolhe um modelo grátis disponível", badge = "grátis")
                if (models.isEmpty()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spinner(20.dp); Spacer(Modifier.padding(horizontal = 6.dp))
                        Txt("Buscando modelos na OpenRouter…", size = 14.sp, color = c.textDim, raw = true)
                    }
                }
                models.take(40).forEach { m ->
                    ChoiceRow(m.name, prefs.openRouterModel == m.id,
                        onClick = { prefs.openRouterModel = m.id; prefs.openRouterModelName = m.name },
                        subtitle = m.id, badge = if (m.free) "grátis" else null)
                }
                Txt("Modelos sem o selo “grátis” consomem créditos da sua conta OpenRouter.", size = 13.sp, color = c.textDim, raw = true)
            }
            Spacer(Modifier.height(10.dp))
            Pill("Abrir o chat da Eliane", { nav.root(Route.Home) }, modifier = Modifier.fillMaxWidth(), icon = Ic.Chat)
            Spacer(Modifier.height(24.dp))
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}
