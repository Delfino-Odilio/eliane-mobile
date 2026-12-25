package app.ocmobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.Updater
import app.ocmobile.ui.theme.Oc

/**
 * Host for the new-version popup, the post-update "What's new" page (manual, from
 * About) and the OpenCode server notice. On launch it checks the app's GitHub
 * releases; when a newer APK is out, a popup offers it — download inside the app
 * with progress, then the Android installer, confirmed by the user there.
 */
@Composable
fun UpdateHost() {
    // on launch, and while the app stays open: autoCheck itself gates to once an hour
    LaunchedEffect(Unit) {
        while (true) {
            Updater.autoCheck()
            kotlinx.coroutines.delay(5 * 60 * 1000L)
        }
    }
    NewVersionPopup()
    WhatsNewHost()
    OcNotice()
}

/** Release notes trimmed for the popup: plain lines, no markdown, capped. */
private fun notesSummary(notes: String): String {
    val lines = notes.lines()
        .map { it.trim().removePrefix("#").trim().removePrefix("-").trim().replace("**", "").replace("`", "") }
        .filter { it.isNotBlank() && !it.startsWith("http") }
    val text = lines.take(8).joinToString("\n") { "• $it" }
    return text.take(700).ifBlank { "Novos recursos e mais brincadeiras nesta versão." }
}

@Composable
private fun NewVersionPopup() {
    val c = Oc.c
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val state by Updater.state.collectAsState()
    var hiddenKey by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    when (val st = state) {
        is Updater.State.Available -> {
            val r = st.r
            if (hiddenKey == r.key || !Updater.shouldShow(r)) return
            OcDialog(
                "Nova versão disponível",
                onDismiss = { Updater.snooze(r); hiddenKey = r.key },
                confirmText = "Baixar agora",
                onConfirm = { Updater.install(ctx, r) },
                dismissText = "Depois",
            ) {
                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    Txt(
                        "Saiu uma nova versão da Eliane (${r.name}), com novos recursos e mais brincadeiras. " +
                            "Você está na ${Updater.current}. Baixa pelo próprio app e o instalador do Android abre aqui mesmo para você confirmar.",
                        size = 15.sp, color = c.textDim, lineHeight = 21.sp, raw = true,
                    )
                    Txt(notesSummary(r.notes), size = 14.sp, color = c.textDim, lineHeight = 20.sp, raw = true)
                }
            }
        }
        is Updater.State.Downloading, is Updater.State.Installing -> {
            // plain overlay, not a dialog: tapping outside must not hide the progress
            val pct = if (st is Updater.State.Downloading) (st.progress * 100).toInt().coerceIn(0, 100) else 100
            Box(
                Modifier.fillMaxWidth().statusBarsPadding().padding(top = 52.dp, start = 24.dp, end = 24.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    Modifier.fillMaxWidth().clip(Oc.round(24.dp)).background(c.surface)
                        .border(1.dp, c.border, Oc.round(24.dp)).padding(20.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                ) {
                    Txt(if (st is Updater.State.Downloading) "Baixando a nova versão… $pct%" else "Abrindo o instalador…", size = 17.sp, raw = true)
                    Txt(
                        if (st is Updater.State.Downloading) "Baixando pelo próprio app. Quando terminar, o instalador do Android abre aqui para você confirmar."
                        else "Toque em Instalar na tela do Android para concluir a atualização.",
                        size = 14.sp, color = c.textDim, lineHeight = 20.sp, raw = true,
                    )
                    Box(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(c.surfaceHigh)) {
                        Box(
                            Modifier.fillMaxWidth((pct / 100f).coerceIn(0.02f, 1f))
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(c.link)
                                .padding(vertical = 5.dp),
                        )
                    }
                }
            }
        }
        is Updater.State.Failed -> {
            val r = st.r ?: return
            if (hiddenKey == r.key) return
            OcDialog(
                "Não deu para atualizar agora",
                onDismiss = { Updater.snooze(r); hiddenKey = r.key },
                confirmText = "Baixar agora",
                onConfirm = { Updater.install(ctx, r) },
                dismissText = "Depois",
            ) {
                Txt(st.message, size = 15.sp, color = c.textDim, lineHeight = 21.sp, raw = true)
            }
        }
        else -> Unit
    }
}

/**
 * After an update: "Updated to v…" with what's new in it, once per version. The lines come from
 * [WhatsNew]; a version without lines shows nothing.
 */
@Composable
private fun WhatsNewHost() {
    val p = Graph.prefs
    val now = Updater.current
    if (WhatsNewUi.open) {
        val (v, f) = WhatsNewFeatures.byVersion.entries.first().let { it.key to it.value }
        return WhatsNewPage(v, f) { WhatsNewUi.open = false }
    }
    // manual only (About -> What's new): never pops up by itself after an update
    if (p.seenVersion != now) LaunchedEffect(now) { p.seenVersion = now }
    return
}

/** What each version brought, said simply. The newest goes on top; add a line per feature when it lands. */
object WhatsNew {
    val notes: Map<String, List<String>> = mapOf(
        "0.0.4 beta-5" to listOf(
            "Ônibus Teresina ao vivo pelo SIU Mobile/TACOM, sem comando: pergunte “qual ônibus tá perto de mim?”",
            "Novo cartão Controle de Ônibus com mapa, tabela de linhas, status e localização atualizados",
            "Linha, destino, parada pelo nome e alerta de chegada por pergunta natural, no chat e na voz",
            "Permissão de localização pedida só na hora da pergunta; notificação só para alerta",
            "Favorita parada, atualiza a previsão, abre no mapa e compartilha, tudo falando naturalmente",
            "Widgets na tela inicial: Eliane por voz no microfone e ônibus ao vivo com mapa/tabela",
            "Chat apagado fica na tela para ler; conversar nele pede criar outro com o botão Criar e Conversar",
            "Alerta de ônibus avisa mesmo com o app fechado, com notificação discreta e pouca bateria",
        ),
        "0.0.3 beta-6" to listOf(
            "Change a provider's address or key in place: tap it in Providers",
            "Old chats with big files open again instead of closing the app",
            "Disconnecting a provider is instant",
            "The model menu fills in by itself once the server is up",
            "A slow phone's server is no longer restarted over and over",
        ),
        "0.0.3 beta-5" to listOf(
            "A simpler model picker: just the names. Hold one to pin it to the top",
            "On tablets and in landscape the chat list stays beside the chat",
            "Your own instructions in sets you can switch, import and share",
            "Signing in with the new OpenCode keys works again",
            "Indonesian",
        ),
        "0.0.3 beta-2" to listOf(
            "Pages and pictures in Artifacts run right away, the code and more are in ⋮",
            "Providers show their own icons: Claude, OpenAI, Gemini, Ollama and others",
            "Much more of the app in Portuguese and Russian, notifications too",
            "Updates are found sooner: the app checks when you come back to it",
            "A task cut off by a stopped server can continue by itself (Server settings)",
        ),
        "0.0.3 beta-1" to listOf(
            "A new look in the almost style: paper colors, bigger menus and settings, calm animations",
            "Charts and pictures right in a reply: ask for a graph or a drawing",
            "Long replies split into cards at each heading, toggle it in the chat's menu",
            "The agent's question pops up like in Claude, with a mic for your own answer",
            "A smoother input: sizes like in Claude, the keyboard always comes up",
            "Brazilian Portuguese",
            "Files the agent wrote show up in Artifacts even without git",
        ),
        "0.0.2 beta-5" to listOf(
            "Signing in to OpenCode no longer drops you back to the start on Xiaomi and other phones",
            "A long model name no longer shrinks the send button",
        ),
        "0.0.2 beta-4" to listOf(
            "Go limits come from opencode.ai: the same percents as the console",
            "Sending is smooth: no jumps with text or pictures, the reply types out evenly",
            "Your message goes to the top with room below for the reply, like in Claude",
            "Space used in Local server: see where it went and free it up",
            "The agent knows your time zone",
            "New look: Alternative Claude",
        ),
        "0.0.2 beta-3" to listOf(
            "Major bug fix: error 413 with Pollinations, crashes, the input hiding a draft",
            "Tabs at the bottom, chats grouped by day, state or folder, a small + menu",
            "A Files button under a reply; folder and branch above the input in code chats",
            "Hold the mic to dictate; code wrap, + and − in changes, text size",
            "Your own server, agent editing, profiles, integrations, plots, edit or undo a message",
            "All of it is in Settings → Layout, each one can be turned off",
        ),
        "0.0.2 beta-2" to listOf(
            "New look: a deep blue night sky with glowing pink eyes, and a new launch screen",
            "Menus and windows open right where you tap, as floating cards",
            "The input has a thin frame and one button, grows smoothly and keeps a draft in every chat",
            "Code in replies: line numbers, highlighting, copy, save and preview",
            "Search finds words inside messages, whatever the letter case",
            "A deleted chat can be brought back, and errors say what to do",
            "Fixed: the \"OK\" error and the used-up free limit with GitHub Copilot, broken replies from GPT-OSS",
            "The chat stays where you left it when you scroll up a little",
        ),
        "0.0.2 beta-1" to listOf(
            "Chats and memory move between the phone and the computer by themselves when you're home",
            "Remember this? cards: the agent offers what it heard about you, you decide",
            "Sub-agents work as a team: add them in the model picker and in +, they know the whole conversation",
            "Memory as a graph, plus import and export (a memory zip from Claude works too)",
            "Photos, videos and audio from the agent show as small tiles; code and headings look like in Claude",
            "OpenCode updates itself, and you can go back to the previous version in Server settings",
            "A dot on the menu breathes while the agent works and turns blue when the task is done",
            "Russian and English, voice talk with Eliane, a task timeline and limit warnings",
            "Settings and every section are in every look now",
        ),
        "0.0.1 beta-5" to listOf(
            "The app speaks Russian and English: pick it in Settings → Language",
            "Sub-agents right in the model picker and in +: name them, give each a role and a model",
            "Memory as a graph, plus import and export (a memory zip from Claude works too)",
            "New games with Eliane: Catch the rain, Cups and Echo",
            "A button to jump down in a chat, and a bar when an update is out",
        ),
    )
}


/** "OpenCode updated to …" for a few seconds after the server switched to a new build. */
@Composable
private fun OcNotice() {
    val p = Graph.prefs
    if (p.ocNotice.isBlank()) return
    val c = Oc.c
    LaunchedEffect(p.ocNotice) { kotlinx.coroutines.delay(8000); p.ocNotice = "" }
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 52.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.clip(CircleShape).background(c.surfaceHigh).border(1.dp, c.border, CircleShape).tap(scale = 0.96f) { p.ocNotice = "" }.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(c.ok))
            Spacer(Modifier.width(10.dp))
            Txt("OpenCode updated to ${p.ocNotice}", size = 14.sp)
        }
    }
}
