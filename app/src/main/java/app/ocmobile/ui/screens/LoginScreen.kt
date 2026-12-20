package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.screenBackdrop
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.ocmobile.Graph
import app.ocmobile.data.OpenRouter
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.Heading
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.PixelWordmark
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


/** Saves the OpenCode account key on the server: it works for both Zen and Go. */
suspend fun connectAccount(key: String, method: String) {
    Graph.api.setApiKey("opencode", key)
    runCatching { Graph.api.setApiKey("opencode-go", key) }
    // signing in again brings back what was disconnected by hand
    runCatching { app.ocmobile.data.CustomProviders.enable("opencode") }
    runCatching { app.ocmobile.data.CustomProviders.enable("opencode-go") }
    runCatching { Graph.api.disposeAll() }
    Graph.prefs.signedIn = method
    Graph.prefs.loginSeen = true
    runCatching { Graph.catalog.refresh() }
}

/**
 * Tela inicial de configuração: os dois caminhos lado a lado, sem esconder nenhum —
 * (1) OpenRouter, com botão para criar a chave no site e campo para adicionar a API key aqui mesmo;
 * (2) servidor local OpenCode, rodando no celular.
 */
@Composable
fun LoginScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    fun leave() { Graph.prefs.loginSeen = true; if (!nav.pop()) nav.root(Route.Home) }

    var apiKey by remember { mutableStateOf(Graph.prefs.openRouterKey) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun connectOpenRouter(candidate: String) {
        val k = candidate.trim()
        if (k.isBlank() || busy) return
        busy = true; error = null; status = "Conferindo a chave na OpenRouter…"
        scope.launch {
            try {
                val label = OpenRouter.validate(k)
                Graph.prefs.openRouterKey = k; apiKey = k
                Graph.prefs.signedIn = "openrouter"
                app.ocmobile.data.Hybrid.switchBrain("online")
                status = "$label. Conectado: ela responde no chat atual pelo cérebro online, servidor local parado."
                leave()
            } catch (e: Exception) {
                error = e.message ?: "Não consegui validar a chave. Confira a internet e tente de novo."
                status = null
            } finally { busy = false }
        }
    }

    // voltando do site com a chave copiada: só preenche o campo — conectar é toque
    // da pessoa no botão, nunca sozinho a partir da área de transferência
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME && Graph.prefs.openRouterKey.isBlank() && !busy) {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val text = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                Regex("sk-or-[A-Za-z0-9_\\-]{20,}").find(text)?.value?.takeIf { it != apiKey }?.let {
                    app.ocmobile.data.ClipboardGuard.clearIfContains(ctx, it)
                    apiKey = it; error = null
                    status = "Chave encontrada na área de transferência e preenchida acima. Confira e toque em “Conectar com a API key”."
                }
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    Column(
        Modifier.fillMaxSize().screenBackdrop("LoginScreen1").statusBarsPadding().navigationBarsPadding()
            .imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) { IconBtn(Ic.Close, { leave() }) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PixelWordmark(Modifier.padding(horizontal = 12.dp))
            Spacer(Modifier.height(24.dp))
            Rise(shown, 1) { Heading("Conectar uma conta", size = 28.sp, align = TextAlign.Center) }
            Spacer(Modifier.height(12.dp))
            Rise(shown, 2) {
                Txt("Tudo aqui, na hora de configurar: toque numa opção para acessar cada função. Dá para trocar depois nas configurações.", size = 16.sp, color = c.textDim, align = TextAlign.Center, lineHeight = 23.sp, raw = true)
            }
        }
        Spacer(Modifier.height(24.dp))

        // Caminho 1: OpenRouter, com adicionar a API key aqui mesmo
        Rise(shown, 3) {
            Column(
                Modifier.fillMaxWidth().clip(Oc.round(24.dp)).background(c.surface).border(1.dp, c.border, Oc.round(24.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Txt("OpenRouter — cérebro online (recomendado)", size = 19.sp, weight = FontWeight.Medium, raw = true)
                Txt("Ela responde no chat atual e na voz pelo servidor online, com o prompt dela, e o servidor local para. Crie a chave no site deles e adicione aqui.", size = 14.sp, color = c.textDim, lineHeight = 20.sp, raw = true)
                Pill("Abrir openrouter.ai/keys", {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OpenRouter.KEYS_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }, modifier = Modifier.fillMaxWidth(), filled = false, icon = Ic.External)
                OcTextField(apiKey, { apiKey = it }, placeholder = "Adicionar API key (sk-or-…)", password = true, mono = true)
                Pill(if (busy) "Conferindo…" else "Conectar com a API key", { connectOpenRouter(apiKey) },
                    enabled = apiKey.trim().length > 12 && !busy, modifier = Modifier.fillMaxWidth())
                status?.let { Txt(it, size = 14.sp, color = c.ok, lineHeight = 19.sp, raw = true) }
                error?.let { Txt(it, size = 14.sp, color = c.danger, lineHeight = 19.sp, raw = true) }
            }
        }
        Spacer(Modifier.height(14.dp))

        // Caminho 2: servidor local OpenCode
        Rise(shown, 4) {
            Column(
                Modifier.fillMaxWidth().clip(Oc.round(24.dp)).background(c.surface).border(1.dp, c.border, Oc.round(24.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Txt("Servidor local — cérebro no aparelho (OpenCode)", size = 19.sp, weight = FontWeight.Medium, raw = true)
                Txt("Roda no próprio celular, sem chave de API: é ele que executa atividades no dispositivo e offline. Um cérebro por vez: troque entre local e online no botão de cérebro do chat. No Android 14+ o sistema pode encerrar o servidor sozinho.", size = 14.sp, color = c.textDim, lineHeight = 20.sp, raw = true)
                Pill("Usar servidor local", {
                    app.ocmobile.data.Hybrid.switchBrain("local")
                    leave()
                }, modifier = Modifier.fillMaxWidth(), filled = false, icon = Ic.Key)
            }
        }
        Spacer(Modifier.height(14.dp))

        // todas as funções, com botão de opção para acessar cada uma já na configuração
        Rise(shown, 5) {
            Column(
                Modifier.fillMaxWidth().clip(Oc.round(24.dp)).background(c.surface).border(1.dp, c.border, Oc.round(24.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Txt("Todas as funções", size = 19.sp, weight = FontWeight.Medium, raw = true)
                Txt("Cada botão abre a função para configurar agora.", size = 14.sp, color = c.textDim, lineHeight = 20.sp, raw = true)
                Pill("OpenRouter: chave e modelo", { nav.push(Route.OpenRouter) }, modifier = Modifier.fillMaxWidth(), filled = false, icon = Ic.Key)
                Pill("Servidor local: estado e ligar/desligar", { nav.push(Route.Server) }, modifier = Modifier.fillMaxWidth(), filled = false, icon = Ic.Server)
                Pill("Voz e ElevenLabs", { nav.push(Route.Settings) }, modifier = Modifier.fillMaxWidth(), filled = false, icon = Ic.Mic)
                Pill("Conectar com a sua Muse", { nav.push(Route.Settings) }, modifier = Modifier.fillMaxWidth(), filled = false, icon = Ic.Chat)
                Pill("GitHub", { nav.push(Route.GitHub) }, modifier = Modifier.fillMaxWidth(), filled = false, icon = Ic.GitHub)
                Pill("Outros provedores de IA", { nav.push(Route.Providers) }, modifier = Modifier.fillMaxWidth(), filled = false, icon = Ic.Globe)
                Pill("Configurações completas", { nav.push(Route.Settings) }, modifier = Modifier.fillMaxWidth(), filled = false, icon = Ic.Settings)
            }
        }
        Spacer(Modifier.height(14.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            freeProviders.filter { it.id == "github-copilot" || it.id == "google" }.forEachIndexed { i, p ->
                Rise(shown, 6 + i) {
                    ProviderButton("Continue with ${p.title}", p.note, when (p.id) { "github-copilot" -> Brand.GitHub; "google" -> Brand.Google; else -> Brand.Key }) { nav.push(Route.Connect(p.id)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.Center) {
            Box(Modifier.clip(CircleShape).clickable { nav.push(Route.ConsoleLogin("")) }.padding(horizontal = 14.dp, vertical = 12.dp)) { Txt("OpenCode account", size = 15.sp, color = c.textDim) }
            Box(Modifier.clip(CircleShape).clickable { nav.push(Route.Providers) }.padding(horizontal = 14.dp, vertical = 12.dp)) { Txt("Other providers", size = 15.sp, color = c.textDim) }
        }
    }
}

@Composable
private fun Rise(shown: Boolean, step: Int, content: @Composable () -> Unit) {
    AnimatedVisibility(
        shown,
        enter = fadeIn(tween(220, delayMillis = 50 * step)) + slideInVertically(tween(260, delayMillis = 50 * step)) { it / 5 },
    ) { content() }
}

private enum class Brand { GitHub, Google, Email, Key }

@Composable
private fun ProviderButton(text: String, note: String, brand: Brand, onClick: () -> Unit) {
    val c = Oc.c
    Row(
        Modifier.fillMaxWidth().clip(Oc.pill).border(1.dp, c.border, Oc.pill).background(c.surface)
            .tap(onClick = onClick).height(64.dp).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
            when (brand) {
                Brand.GitHub -> Ico(Ic.GitHub, size = 28.dp)
                Brand.Google -> Box(Modifier.size(28.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Text(
                        "G", fontSize = 19.sp, fontWeight = FontWeight.Bold,
                        style = androidx.compose.ui.text.TextStyle(brush = Brush.linearGradient(listOf(Color(0xFF4285F4), Color(0xFFEA4335), Color(0xFFFBBC05), Color(0xFF34A853)))),
                    )
                }
                Brand.Email -> Ico(Ic.Mail, size = 26.dp)
                Brand.Key -> Ico(Ic.Key, size = 26.dp)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Txt(text, size = 18.sp)
            Txt(note, size = 13.sp, color = c.textDim)
        }
    }
}
