package app.ocmobile.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.PhoneControl
import app.ocmobile.data.Plugins
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Controle do celular": Eliane operates other apps via accessibility.
 * Off by default; two opt-ins (plugin toggle + Android accessibility),
 * sensitive actions always confirmed on the overlay, floating Parar.
 */
@Composable
fun PhoneControlScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val active by PhoneControl.active.collectAsState()
    val pending by PhoneControl.pendingConfirm.collectAsState()
    // Accessibility state changes outside the app: re-read it while here.
    LaunchedEffect(Unit) { while (true) { delay(1_500); rev++ } }
    val on = Plugins.enabled(PhoneControl.PLUGIN_ID)
    val connected = PhoneControl.serviceConnected()

    Column(Modifier.fillMaxSize().screenBackdrop("PhoneControlScreen1")) {
        TopBar("Controle do celular", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            Txt(
                "Com a sua permissão, a Eliane lê a tela dos outros apps e mexe neles por você: " +
                    "abre app, toca em botão pelo texto, rola, volta, digita no campo focado e tira print. " +
                    "É como o Phone Harness, mas dentro da Eliane — sem computador e sem ADB.",
                Modifier.padding(horizontal = 20.dp).padding(bottom = 14.dp), size = 15.sp, color = c.textDim, lineHeight = 21.sp,
            )
            message?.let { Txt(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 14.sp, color = c.accent, raw = true) }
            SettingsGroup {
                SettingsRow(
                    "Controle do celular", icon = Ic.Phone,
                    subtitle = when {
                        !on -> "Desligado (padrão): ela não lê nem toca em outros apps"
                        !connected -> "Ligado, falta ativar a acessibilidade da Eliane abaixo"
                        active -> "Controlando agora — botão ■ Parar na tela"
                        else -> "Pronto: peça naturalmente no chat ou na voz"
                    },
                    trailing = { OcSwitch(on) { Plugins.setEnabled(PhoneControl.PLUGIN_ID, it); rev++ } },
                )
                SettingsRow(
                    "Acessibilidade da Eliane", icon = Ic.Bell,
                    subtitle = if (connected) "Ativa neste aparelho"
                    else "Toque para abrir Configurações do Android → Acessibilidade e ativar a Eliane",
                    chevron = !connected,
                    onClick = {
                        if (!connected) runCatching {
                            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.onFailure { message = "Abra Configurações do Android → Acessibilidade → Eliane e ative." }
                    },
                )
            }
            SectionLabel("Como pedir (chat ou voz)")
            SettingsGroup {
                SettingsRow("Um passo de cada vez", subtitle = "“abre o WhatsApp” · “toca em Pesquisar” · “rola pra baixo” · “digita oi” · “volta” · “o que tá na tela?” · “tira um print”")
                SettingsRow("Tarefa completa", subtitle = "“abre o WhatsApp e procura a Maria” — ela lê a tela, age, confere e repete (máx. 12 passos no online; no local, pelas ferramentas phone_*)")
                SettingsRow("Parar na hora", subtitle = "Botão flutuante ■ Parar durante o controle, ou diga “para de controlar”")
            }
            SectionLabel("Segurança")
            SettingsGroup {
                SettingsRow("Confirmação obrigatória", subtitle = "Enviar, apagar, comprar, pagar, banco, senha, permissões e instalar só com o seu toque em Confirmar no aviso sobre a tela; sem resposta em 60 s, cancela")
                SettingsRow("Senha protegida", subtitle = "Campo de senha aparece mascarado na leitura da tela e o texto digitado nunca entra no log")
                SettingsRow("Cérebro online", subtitle = "Na tarefa completa online, os textos visíveis da tela vão ao provedor para decidir cada passo — ela pede confirmação antes de começar")
                SettingsRow("Limites do Android", subtitle = "Não desbloqueia o celular, não passa biometria/senha de bloqueio e telas protegidas podem bloquear print e leitura")
            }
            if (on && connected) {
                SectionLabel("Testar agora")
                Row(Modifier.padding(horizontal = 16.dp)) {
                    SmallButton("Ler a tela", {
                        scope.launch {
                            message = runCatching { PhoneControl.screen() }
                                .getOrElse { it.message ?: "Não consegui ler a tela." }
                        }
                    })
                    SmallButton("Parar controle", { PhoneControl.stop(); message = "Controle parado." }, danger = true)
                }
                pending?.let {
                    Txt("Aguardando sua confirmação sobre a tela: $it",
                        Modifier.padding(horizontal = 20.dp, vertical = 10.dp), size = 14.sp, color = c.accent, raw = true)
                }
            }
            SectionLabel("Agentes que codam no celular")
            SettingsGroup {
                SettingsRow("Equipe de agentes", subtitle = "Modo ${Graph.prefs.teamMode}: ajudantes que dividem a tarefa de código com a IA local",
                    chevron = true, onClick = { nav.push(app.ocmobile.ui.Route.Team) })
                SettingsRow("Projetos e workspace", subtitle = "Código no Ubuntu local, com terminal, git e testes quando existirem",
                    chevron = true, onClick = { nav.push(app.ocmobile.ui.Route.Projects) })
                SettingsRow("Terminal", subtitle = "Comandos do Ubuntu no aparelho, para você conferir o que o agente fez",
                    chevron = true, onClick = { nav.push(app.ocmobile.ui.Route.Terminal) })
                SettingsRow("GitHub", subtitle = "Commit/push e workflow: APK pesado compila no GitHub (Run workflow), não é prometido no celular",
                    chevron = true, onClick = { nav.push(app.ocmobile.ui.Route.GitHub) })
                SettingsRow("Como pedir", subtitle = "Na IA local: /codar <tarefa> · /equipe · e o mesmo agente controla apps pelas ferramentas phone_* com confirmação sensível e botão Parar")
            }
            val log = remember(rev, active) { PhoneControl.logLines() }
            if (log.isNotEmpty()) {
                SectionLabel("Registro recente (sem conteúdo da tela)")
                SettingsGroup {
                    log.take(12).forEach { line -> SettingsRow(line) }
                }
            }
            Txt(
                "Desligar o plugin ou a acessibilidade para tudo na hora. O registro guarda só horário, tipo de ação e resultado — " +
                    "nunca texto da tela, texto digitado ou senha. Nenhum dado seu sai do aparelho por este plugin; " +
                    "na tarefa online, só os textos visíveis da tela vão ao provedor que você conectou.",
                Modifier.padding(20.dp), size = 13.sp, color = c.textDim, lineHeight = 19.sp,
            )
        }
    }
}
