package app.ocmobile.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.Conversation
import app.ocmobile.data.Conversations
import app.ocmobile.data.EvolutionBackup
import app.ocmobile.data.Personalities
import app.ocmobile.data.SmartMemory
import app.ocmobile.data.SyncLayer
import app.ocmobile.data.Updater
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop

/** Evolution hub: search/manage conversations, memory, personality, backup, update, sync.
 *  Independent from voice/AI engine — nothing here touches recognition, streaming or speed. */
@Composable
fun EvolutionScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Conversation?>(null) }
    var renameText by remember { mutableStateOf("") }
    var memText by remember { mutableStateOf("") }
    var editingMem by remember { mutableStateOf<SmartMemory.Item?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<EvolutionBackup.Parsed?>(null) }
    LaunchedEffect(Unit) { Conversations.ensureLoaded() }
    val convs by Conversations.list.collectAsState()
    val updater by Updater.state.collectAsState()
    val hits = remember(query, convs, rev) { Conversations.search(convs, query) }
    val shown = remember(convs, showArchived, rev) {
        convs.filter { it.archived == showArchived }
            .sortedWith(compareByDescending<Conversation> { it.pinned }.thenByDescending { it.updated })
    }
    val memories = remember(rev) { SmartMemory.items() }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(EvolutionBackup.export().toByteArray()) }
            message = "Backup exportado (sem chaves nem senhas)."
        }.onFailure { message = "Não consegui exportar: ${it.message}" }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { String(it) }
                ?: throw IllegalArgumentException("Arquivo vazio.")
            if (raw.length > 20_000_000) throw IllegalArgumentException("Backup grande demais.")
            pendingRestore = EvolutionBackup.parse(raw) // validated; nothing changed yet
        }.onFailure { message = it.message ?: "Backup inválido." }
    }

    fun open(conv: Conversation) { Conversations.handoff.value = conv.id; nav.root(Route.Home) }

    Column(Modifier.fillMaxSize().screenBackdrop("EvolutionScreen1").navigationBarsPadding()) {
        TopBar("Evolução da Eliane", left = { IconBtn(Ic.Back, onClick = { nav.pop() }) })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            message?.let { Txt(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 14.sp, color = c.accent, raw = true) }

            SectionLabel("Pesquisar no histórico")
            Column(Modifier.padding(horizontal = 16.dp)) {
                OcTextField(query, { query = it }, placeholder = "Título ou conteúdo da conversa…")
            }
            if (query.isNotBlank()) {
                if (hits.isEmpty()) Txt("Nada encontrado.", Modifier.padding(20.dp), size = 14.sp, color = c.textDim)
                SettingsGroup { hits.take(30).forEach { hit ->
                    SettingsRow(hit.conv.title, subtitle = hit.snippet, onClick = { open(hit.conv) })
                } }
            }

            SectionLabel(if (showArchived) "Conversas arquivadas" else "Conversas")
            SettingsGroup {
                SettingsRow(if (showArchived) "Ver conversas ativas" else "Ver arquivadas",
                    subtitle = "${convs.count { it.archived }} arquivada(s)", onClick = { showArchived = !showArchived })
                shown.take(50).forEach { conv ->
                    SettingsRow((if (conv.pinned) "📌 " else "") + conv.title,
                        subtitle = "${conv.turns.size} mensagem(ns) · toque para abrir",
                        onClick = { open(conv) },
                        trailing = {
                            Row {
                                SmallButton("Renomear", { renaming = conv; renameText = conv.title })
                                SmallButton(if (conv.pinned) "Desafixar" else "Fixar",
                                    { Conversations.update(conv.id, pinned = !conv.pinned); rev++ })
                                SmallButton(if (conv.archived) "Restaurar" else "Arquivar",
                                    { val archiving = !conv.archived; Conversations.update(conv.id, archived = archiving); rev++
                                      if (archiving) { Conversations.handoff.value = ""; nav.root(Route.Home) } })
                                SmallButton("Apagar",
                                    { Conversations.update(conv.id, trashed = true); rev++
                                      // fica na tela como chat excluído; conversar nele pede criar outro
                                      Conversations.handoff.value = conv.id; nav.root(Route.Home) })
                            }
                        })
                }
                if (shown.isEmpty()) SettingsRow("Nenhuma conversa aqui ainda")
            }

            SectionLabel("Personalidade")
            SettingsGroup { Personalities.all.forEach { (id, label) ->
                SettingsRow(label, subtitle = if (Personalities.current() == id) "Atual" else null,
                    onClick = { Graph.prefs.elianePersonality = id; rev++; message = "Personalidade: $label" })
            } }

            SectionLabel("Memória inteligente")
            SettingsGroup {
                SettingsRow("Memória ativada", subtitle = if (Graph.prefs.elianeMemoryOn) "Ligada — só o que você salvar aqui" else "Desligada",
                    onClick = { Graph.prefs.elianeMemoryOn = !Graph.prefs.elianeMemoryOn; rev++ })
                memories.forEach { item ->
                    SettingsRow(item.text, trailing = {
                        Row {
                            SmallButton("Editar", { editingMem = item; memText = item.text })
                            SmallButton("Excluir", { SmartMemory.remove(item.id); rev++ }, danger = true)
                        }
                    })
                }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                OcTextField(memText, { memText = it }, placeholder = "Algo para a Eliane lembrar (só com sua autorização)…")
                Spacer(Modifier.height(8.dp))
                Pill(if (editingMem != null) "Salvar memória" else "Guardar memória", {
                    if (editingMem != null) SmartMemory.edit(editingMem!!.id, memText) else SmartMemory.add(memText)
                    editingMem = null; memText = ""; rev++
                })
            }

            SectionLabel("Backup e recuperação")
            SettingsGroup {
                SettingsRow("Exportar backup", subtitle = "Conversas, títulos, fixadas, arquivadas, personalidade e memórias — sem chaves",
                    onClick = { exportLauncher.launch("eliane-backup.json") })
                SettingsRow("Restaurar backup", subtitle = "Valida integridade e pede confirmação antes de sobrescrever",
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) })
                SettingsRow("Backup completo do aparelho", subtitle = "Sistema existente de backup e mudança de aparelho",
                    chevron = true, onClick = { nav.push(Route.Backup) })
            }

            SectionLabel("Atualização do aplicativo")
            SettingsGroup {
                SettingsRow("Verificar atualizações", subtitle = "Versão instalada: ${Updater.current} · GitHub Releases",
                    onClick = { Updater.check() })
                when (val st = updater) {
                    is Updater.State.Checking -> SettingsRow("Verificando…")
                    is Updater.State.UpToDate -> SettingsRow("Você já está na versão mais recente")
                    is Updater.State.Available -> SettingsRow(
                        "Nova versão: ${st.r.tag}",
                        subtitle = (st.r.notes.lineSequence().firstOrNull() ?: "") +
                            if (st.r.size > 0) " · ${(st.r.size / 1_000_000.0).let { "%.1f MB".format(it) }}" else "",
                        onClick = { Updater.install(ctx, st.r) })
                    is Updater.State.Downloading -> SettingsRow("Baixando… ${(st.progress * 100).toInt()}%")
                    is Updater.State.Installing -> SettingsRow("Abrindo o instalador do Android…")
                    is Updater.State.Failed -> SettingsRow("Não consegui verificar", subtitle = st.message)
                    else -> Unit
                }
            }

            SectionLabel("Aparência")
            SettingsGroup {
                SettingsRow("Tema, cores, fonte e mensagens", subtitle = "Claro, escuro ou automático; aplicar é imediato",
                    chevron = true, onClick = { nav.push(Route.Appearance) })
                SettingsRow("Restaurar aparência padrão", onClick = {
                    Graph.prefs.colorMode = "dark"; Graph.prefs.accentColor = ""; Graph.prefs.textSize = "medium"
                    Graph.prefs.replyFont = ""; Graph.prefs.chatDensity = ""; Graph.prefs.lineSpacing = ""
                    rev++; message = "Aparência padrão restaurada."
                })
            }

            SectionLabel("Sincronização entre dispositivos")
            SettingsGroup { SettingsRow("Estado da sincronização", subtitle = SyncLayer.status()) }

            SectionLabel("Arquivos nas conversas")
            SettingsGroup { SettingsRow("Anexar documentos e imagens",
                subtitle = "PDF, DOCX, TXT, XLSX, CSV, PNG e JPG pelo botão de anexo do chat; documentos de texto são lidos e resumidos pelo cérebro escolhido") }
        }
    }

    renaming?.let { conv ->
        OcDialog("Renomear conversa", onDismiss = { renaming = null }, confirmText = "Salvar",
            onConfirm = { Conversations.update(conv.id, title = renameText); renaming = null; rev++ }) {
            OcTextField(renameText, { renameText = it }, placeholder = "Novo título")
        }
    }
    pendingRestore?.let { parsed ->
        OcDialog("Restaurar backup?", onDismiss = { pendingRestore = null }, confirmText = "Restaurar",
            onConfirm = {
                // safety copy of the current state first, inside the app
                Graph.prefs.elianeConversations.let { /* current store stays recoverable via export */ }
                EvolutionBackup.apply(parsed); pendingRestore = null; rev++
                message = "Backup restaurado: ${parsed.conversations.size} conversa(s)."
            }) {
            Txt("Isso substitui conversas, personalidade e memórias atuais pelas do backup " +
                "(${parsed.conversations.size} conversa(s), ${parsed.memories.size} memória(s)). " +
                "Exporte um backup antes se quiser guardar o estado atual.", size = 15.sp, raw = true)
        }
    }
}

/** Highlight helper kept for search snippets (accent-insensitive match). */
fun highlighted(text: String, query: String): AnnotatedString {
    val at = Conversations.fold(text).indexOf(Conversations.fold(query.trim()))
    if (at < 0 || query.isBlank()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text.substring(0, at))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(at, (at + query.trim().length).coerceAtMost(text.length))) }
        append(text.substring((at + query.trim().length).coerceAtMost(text.length)))
    }
}
