package app.ocmobile.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.Centers
import app.ocmobile.data.Conversations
import app.ocmobile.data.DocExtract
import app.ocmobile.data.Hybrid
import app.ocmobile.data.Personalities
import app.ocmobile.data.Plugins
import app.ocmobile.data.SyncLayer
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Centers hub: plugins, reminders, tasks, automations, knowledge, diagnostics.
 *  Independent modules — voice/AI engine untouched. */
@Composable
fun CentersScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    var tab by remember { mutableStateOf("plugins") }
    var query by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }
    val docLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "documento"
            val text = DocExtract.extract(ctx, uri, name) ?: throw IllegalArgumentException("Formato sem texto extraível (PDF/imagem seguem pelo anexo do chat).")
            Centers.addKnowledge(name, text); rev++; message = "Documento guardado na base de conhecimento."
        }.onFailure { message = it.message ?: "Não consegui ler o documento." }
    }

    Column(Modifier.fillMaxSize().screenBackdrop("CentersScreen1").navigationBarsPadding()) {
        TopBar("Central da Eliane", left = { IconBtn(Ic.Back, onClick = { nav.pop() }) })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            message?.let { Txt(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 14.sp, color = c.accent, raw = true) }
            Row(Modifier.padding(horizontal = 16.dp)) {
                listOf("plugins" to "Plugins", "lembretes" to "Lembretes", "tarefas" to "Tarefas").forEach { (id, label) ->
                    SmallButton(if (tab == id) "● $label" else label, { tab = id })
                }
            }
            Row(Modifier.padding(horizontal = 16.dp)) {
                listOf("automacoes" to "Automações", "conhecimento" to "Conhecimento", "diagnostico" to "Diagnóstico").forEach { (id, label) ->
                    SmallButton(if (tab == id) "● $label" else label, { tab = id })
                }
            }
            when (tab) {
                "plugins" -> {
                    SectionLabel("Central de Plugins")
                    Column(Modifier.padding(horizontal = 16.dp)) { OcTextField(query, { query = it }, placeholder = "Pesquisar plugin ou categoria…") }
                    SettingsGroup {
                        Plugins.catalog.filter { query.isBlank() || (it.name + it.category).contains(query, true) }.forEach { p ->
                            SettingsRow(p.name, subtitle = "${p.category} · ${p.desc} ${Plugins.status(p)}",
                                onClick = if (p.id == "controle") ({ nav.push(app.ocmobile.ui.Route.PhoneControl) }) else null,
                                trailing = { if (p.real) SmallButton(if (Plugins.enabled(p.id)) "Desativar" else "Ativar",
                                    { Plugins.setEnabled(p.id, !Plugins.enabled(p.id)); rev++ }) })
                        }
                    }
                    Txt("Google, Telegram e WhatsApp só conectam com OAuth/API oficial da sua conta — a Eliane não finge conexão.",
                        Modifier.padding(20.dp), size = 13.sp, color = c.textDim)
                }
                "lembretes" -> {
                    SectionLabel("Lembretes (avisa com o app fechado)")
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        OcTextField(input, { input = it }, placeholder = "Ex.: me lembre amanhã às 8 de estudar")
                        SmallButton("Criar lembrete", {
                            val parsed = Centers.parseReminder(input)
                            if (parsed == null) message = "Não entendi o horário. Tente: me lembre daqui a 2 horas de beber água."
                            else { Centers.addReminder(ctx, parsed.first, parsed.second, Centers.repeatOf(input)); input = ""; rev++; message = "Lembrete criado." }
                        })
                    }
                    SettingsGroup {
                        Centers.reminders().sortedBy { it.at }.forEach { r ->
                            SettingsRow((if (r.done) "✓ " else "") + r.text,
                                subtitle = fmt.format(Date(r.at)) + if (r.repeat.isNotBlank()) " · repete (${r.repeat})" else "",
                                trailing = { Row {
                                    if (!r.done) SmallButton("Adiar", { Centers.updateReminder(ctx, r.copy(at = System.currentTimeMillis() + 600_000)); rev++ })
                                    SmallButton(if (r.done) "Reabrir" else "Concluir", { Centers.updateReminder(ctx, r.copy(done = !r.done)); rev++ })
                                    SmallButton("Excluir", { Centers.removeReminder(r.id); rev++ }, danger = true)
                                } })
                        }
                    }
                }
                "tarefas" -> {
                    SectionLabel("Central de Tarefas")
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        OcTextField(input, { input = it }, placeholder = "Nova tarefa…")
                        SmallButton("Criar tarefa", { if (input.isNotBlank()) { Centers.addTask(input); input = ""; rev++ } })
                    }
                    SettingsGroup {
                        Centers.tasks().sortedWith(compareBy({ it.done }, { it.due })).forEach { t ->
                            SettingsRow((if (t.done) "✓ " else "") + t.text,
                                subtitle = listOf(t.priority, t.category, t.project).filter { it.isNotBlank() }.joinToString(" · "),
                                trailing = { Row {
                                    SmallButton(if (t.done) "Reabrir" else "Concluir",
                                        { Centers.saveTasks(Centers.tasks().map { if (it.id == t.id) it.copy(done = !it.done) else it }); rev++ })
                                    SmallButton("Excluir", { Centers.saveTasks(Centers.tasks().filter { it.id != t.id }); rev++ }, danger = true)
                                } })
                        }
                    }
                }
                "automacoes" -> {
                    SectionLabel("Automações locais seguras")
                    Txt("Formato: nome | gatilho | ação. Gatilhos: manual, diario, tarefa-criada. Ações: lembrete: texto, tarefa: texto, resumo. Nada é enviado para fora sem você.",
                        Modifier.padding(horizontal = 20.dp), size = 13.sp, color = c.textDim)
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        OcTextField(input, { input = it }, placeholder = "Ex.: Resumo do dia | manual | resumo")
                        SmallButton("Criar automação", {
                            val parts = input.split("|").map { it.trim() }
                            if (parts.size == 3) { Centers.addAutomation(parts[0], parts[1], parts[2]); input = ""; rev++ }
                            else message = "Use: nome | gatilho | ação"
                        })
                        SmallButton("Executar manuais agora", {
                            val lines = Centers.runAutomations(ctx, "manual"); rev++
                            message = if (lines.isEmpty()) "Nenhuma automação manual ativa." else lines.joinToString("\n")
                        })
                    }
                    SettingsGroup {
                        Centers.automations().forEach { a ->
                            SettingsRow(a.name, subtitle = "${a.trigger} → ${a.action}" + if (a.log.isNotBlank()) " · ${a.log}" else "",
                                trailing = { Row {
                                    SmallButton(if (a.on) "Desativar" else "Ativar",
                                        { Centers.saveAutomations(Centers.automations().map { if (it.id == a.id) it.copy(on = !it.on) else it }); rev++ })
                                    SmallButton("Excluir", { Centers.saveAutomations(Centers.automations().filter { it.id != a.id }); rev++ }, danger = true)
                                } })
                        }
                    }
                }
                "conhecimento" -> {
                    SectionLabel("Base de conhecimento (documentos autorizados)")
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        SmallButton("Adicionar documento (TXT/CSV/DOCX/XLSX)", {
                            docLauncher.launch(arrayOf("text/plain", "text/csv",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                        })
                        OcTextField(query, { query = it }, placeholder = "Pesquisar nos documentos…")
                    }
                    SettingsGroup {
                        Centers.knowledge().filter { query.isBlank() || it.name.contains(query, true) || it.text.contains(query, true) }.forEach { d ->
                            SettingsRow(d.name, subtitle = "${d.text.length} caracteres · ${fmt.format(Date(d.added))}",
                                trailing = { SmallButton("Remover", { Centers.saveKnowledge(Centers.knowledge().filter { it.id != d.id }); rev++ }, danger = true) })
                        }
                    }
                    SectionLabel("Personalidade personalizada e modo")
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        OcTextField(input, { input = it }, placeholder = "Nome | instruções da personalidade")
                        SmallButton("Salvar personalidade", { Graph.prefs.elianeCustomPersona = input.take(440); rev++; message = "Personalidade personalizada salva." })
                    }
                    SettingsGroup {
                        Personalities.modes.forEach { (id, label) ->
                            SettingsRow(label, subtitle = if (Graph.prefs.elianeMode == id) "Modo atual" else null,
                                onClick = { Graph.prefs.elianeMode = id; rev++ })
                        }
                    }
                }
                else -> {
                    SectionLabel("Diagnóstico (sem dados sensíveis)")
                    Conversations.ensureLoaded()
                    SettingsGroup {
                        SettingsRow("Cérebro escolhido", subtitle = Hybrid.chosenBrain())
                        SettingsRow("Conversas salvas", subtitle = "${Conversations.list.value.size} · ${Conversations.list.value.count { it.trashed }} na lixeira")
                        SettingsRow("Lembretes futuros", subtitle = "${Centers.reminders().count { !it.done && it.at > System.currentTimeMillis() }}")
                        SettingsRow("Tarefas abertas", subtitle = "${Centers.tasks().count { !it.done }}")
                        SettingsRow("Plugins ativos", subtitle = Plugins.catalog.filter { it.real && Plugins.enabled(it.id) }.joinToString(", ") { it.name })
                        SettingsRow("Documentos na base", subtitle = "${Centers.knowledge().size}")
                        SettingsRow("Sincronização", subtitle = SyncLayer.status())
                        SettingsRow("Atualização", subtitle = "Verificação em Configurações → Evolução; nada instala sozinho.")
                    }
                }
            }
        }
    }
}
