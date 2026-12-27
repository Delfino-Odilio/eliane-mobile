package app.ocmobile.ui.components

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.ocmobile.Graph
import app.ocmobile.ui.theme.Oc

/**
 * Final beta welcome, shown once per revision after the first (Android 14+) popup when that one applies.
 * Eliane winks with one eye, "Próximo" opens the scrollable list of everything she can do,
 * and the white "Entendi!" button closes it for good. Tapping outside also closes it once,
 * so it never traps the user.
 */
@Composable
fun BetaFinalHost() {
    var visible by remember { mutableStateOf(Graph.prefs.betaFinalSeenVersion < BETA_FINAL_VERSION.toLong()) }
    if (!visible) return
    val c = Oc.c
    var step by remember { mutableIntStateOf(0) }
    fun finish() {
        // Hide first: prefs are not Compose state, so writing them alone never
        // recomposed this host and "Entendi!" looked dead / the popup stayed.
        visible = false
        Graph.prefs.betaFinalSeen = true
        Graph.prefs.betaFinalSeenVersion = BETA_FINAL_VERSION.toLong()
    }
    Dialog(onDismissRequest = ::finish, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(
            Modifier.fillMaxSize().background(c.scrim)
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { finish() }
                .systemBarsPadding().imePadding().padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 460.dp).fillMaxWidth().clip(Oc.round(28.dp)).background(c.surface)
                    .border(1.dp, c.border, Oc.round(28.dp))
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PixelCloud(Modifier.size(width = 132.dp, height = 90.dp), interactive = false, cue = "beta-wink")
                Spacer(Modifier.height(10.dp))
                if (step == 0) {
                    Txt("Projeto Beta Finalizado", size = 22.sp, weight = FontWeight.SemiBold, align = TextAlign.Center, raw = true)
                    Spacer(Modifier.height(12.dp))
                    Txt(
                        "Projeto Beta Finalizado. O projeto e um arquivo open-source modificado. " +
                            "Todos os direitos sao reservadoa ao seu respectivo developer oficial - Cl0udl1. " +
                            "Eliane e um protótipo base com melhorias adicionais do projeto real, bem vindo e desfrute de todas as funcionalidades",
                        size = 15.sp, color = c.textDim, lineHeight = 21.sp, align = TextAlign.Center, raw = true,
                    )
                    Spacer(Modifier.height(12.dp))
                    Txt(
                        "Novidade: Controle do celular — com a sua permissão, a Eliane lê a tela e mexe nos outros apps (abre, toca, rola, digita), com confirmação em ação sensível e botão Parar. E o Ônibus Teresina pelo SIU continua ao vivo, com alerta mesmo com o app fechado.",
                        size = 14.sp, color = c.text, lineHeight = 20.sp, align = TextAlign.Center, raw = true,
                    )
                    Spacer(Modifier.height(20.dp))
                    Box(
                        Modifier.fillMaxWidth().height(52.dp).clip(Oc.pill).background(Color.White)
                            .clickable { step = 1 },
                        contentAlignment = Alignment.Center,
                    ) { Txt("Próximo", size = 16.sp, color = Color.Black, weight = FontWeight.SemiBold, raw = true) }
                } else {
                    Txt("O que a Eliane pode fazer", size = 21.sp, weight = FontWeight.SemiBold, align = TextAlign.Center, raw = true)
                    Spacer(Modifier.height(6.dp))
                    Txt("Role para ver tudo:", size = 13.sp, color = c.textDim, align = TextAlign.Center, raw = true)
                    Spacer(Modifier.height(12.dp))
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BETA_FEATURES.forEach { (title, sub) ->
                            Column(
                                Modifier.fillMaxWidth().clip(Oc.round(16.dp)).background(c.surfaceHigh)
                                    .border(1.dp, c.border, Oc.round(16.dp)).padding(horizontal = 14.dp, vertical = 11.dp),
                            ) {
                                Txt(title, size = 15.sp, weight = FontWeight.Medium, raw = true)
                                Txt(sub, size = 13.sp, color = c.textDim, lineHeight = 18.sp, raw = true)
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Box(
                        Modifier.fillMaxWidth().height(52.dp).clip(Oc.pill).background(Color.White)
                            .clickable { finish() },
                        contentAlignment = Alignment.Center,
                    ) { Txt("Entendi!", size = 16.sp, color = Color.Black, weight = FontWeight.SemiBold, raw = true) }
                }
            }
        }
    }
}

private const val BETA_FINAL_VERSION = 4 // 4 = Controle do celular (accessibility, off by default); shown once even if revision 3 was seen

private val BETA_FEATURES: List<Pair<String, String>> = listOf(
    "Controle do celular — novidade" to "Desligado por padrão: ligue o plugin e ative a acessibilidade da Eliane para ela ler a tela e mexer nos outros apps — “abre o WhatsApp”, “toca em Pesquisar”, “rola pra baixo”, “digita oi”, “o que tá na tela?”, “tira um print” ou tarefa completa “abre o WhatsApp e procura a Maria”. Enviar, apagar, comprar, pagar, banco, senha e permissões só com a sua confirmação no aviso sobre a tela; botão flutuante Parar interrompe na hora; campo de senha mascarado e log sem conteúdo. Junto com a IA local, /codar <tarefa> usa equipe de agentes, workspace, terminal, git e testes no aparelho; APK pesado compila no workflow do GitHub.",
    "Ônibus Teresina (SIU) — novidade" to "Pergunte naturalmente “qual ônibus tá perto de mim?”, “ônibus 202 tá onde?” ou “qual vai para o INSS?”: dados ao vivo do SIU, card Controle de Ônibus com mapa e tabela, direção, minutos, parada, favoritos e alerta que avisa mesmo com o app fechado (notificação discreta, pouca bateria, para sozinho sem alertas). Localização e notificações são pedidas só quando necessárias.",
    "Chat de texto e de voz" to "Conversar digitando ou falando, com respostas em streaming e continuidade da conversa.",
    "Dois cérebros, um por vez" to "IA local no aparelho (offline, mexe no dispositivo) ou provedor online como a OpenRouter; troca no botão de cérebro ou por /provedor, com o contexto levado junto.",
    "Voz da Eliane" to "Reconhecimento em português, ElevenLabs feminina com a sua chave e voz do Android como reserva; assistente padrão abrindo direto na chamada de voz, chamando por Eliane ou Liane sem microfone em segundo plano.",
    "Comandos" to "/ajuda, /provedor, /trocar, /conectar, /models, /plugins, /lembrete, /tarefa e /arquivos, no chat e na voz.",
    "Conversas organizadas" to "Novo chat vazio ao abrir, histórico sem duplicação, pesquisa por título e conteúdo, renomear, fixar, arquivar, pastas, lixeira e exportação.",
    "Memória inteligente" to "Guarda só o que você autorizar salvar; listar, editar, excluir e desativar, com recuperação seletiva do que é relevante.",
    "Personalidades e modos" to "Normal, Objetiva, Profissional, Professora, Criativa, Técnica, personalidade personalizada e modos como estudante, programador e professor.",
    "Arquivos e documentos" to "Anexar e ler TXT, CSV, DOCX, XLSX, PDF e imagens; pasta autorizada por você para a IA local listar, ler, criar e editar, com confirmação para mover ou excluir.",
    "Base de conhecimento" to "Adicionar documentos autorizados, pesquisar neles e perguntar com trechos e fonte citados.",
    "Plugins" to "Central de plugins para ativar e desativar integrações; GitHub, arquivos, lembretes, tarefas e conhecimento reais. Google, Telegram e WhatsApp dependem de conta/API oficial.",
    "Lembretes e notificações" to "“Me lembre amanhã às 8 de estudar”: notificação mesmo com o app fechado, recorrência, adiar e concluir pela notificação.",
    "Tarefas e automações" to "Listas de tarefas com prioridade e prazo, e automações locais seguras com registro da última execução.",
    "Provedores e modelos" to "OpenRouter, GitHub Copilot, Google Gemini, conta OpenCode e outros provedores, com troca de modelo e modelos gratuitos.",
    "Código, projetos e terminal" to "OpenCode local completo: código, arquivos, terminal, projetos, skills, agentes e dispositivos remotos pareados.",
    "Backup e atualização" to "Backup exportável sem chaves, restauração validada e aviso de nova versão do GitHub com download e instalador do Android.",
    "Aparência e diagnóstico" to "Temas, cores, fonte e densidade; central de diagnóstico de cérebros, voz, plugins, lembretes e backup, sem dado sensível.",
    "Segurança" to "Chaves cifradas só neste celular, bloqueio de senha em HTTP público, cópia de login cifrada e nada pessoal embutido no app.",
)
