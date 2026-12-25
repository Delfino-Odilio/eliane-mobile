package app.ocmobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.data.BrainCommands
import app.ocmobile.data.BusCard
import app.ocmobile.data.BusPermissions
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.BusCardView
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop

/**
 * Live bus screen opened from the home-screen widget (and Settings): the same
 * Controle de Ônibus map/table card as the chat answer, refreshed on open and
 * by hand. Missing location/GPS goes through the full-screen bus permission
 * step first, then this screen loads by itself.
 */
@Composable
fun BusLiveScreen(nav: Nav) {
    val c = Oc.c
    var rev by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    var card by remember { mutableStateOf<BusCard.Data?>(null) }

    // Card auto-refreshes itself; a second screen timer doubled SIU traffic and
    // competed with chat/voice, so it is gone. Manual Atualizar bumps rev.
    LaunchedEffect(rev) {
        loading = true
        val problem = BusPermissions.ensureLocation()
        if (problem != null) {
            text = problem
            card = null
        } else {
            val focus = BrainCommands.focusBusLine.also { BrainCommands.focusBusLine = "" }
            val reply = runCatching {
                BrainCommands.handle(if (focus.isBlank()) "qual ônibus tá perto de mim?" else "ônibus $focus tá onde?")
            }.getOrNull()
            val parsed = reply?.let { BusCard.parse(it.text) }
            text = parsed?.text ?: "Não consegui falar com o SIU agora. Toque em Atualizar para tentar de novo."
            card = parsed?.card
        }
        loading = false
    }

    Column(Modifier.fillMaxSize().screenBackdrop("BusLiveScreen1")) {
        TopBar("Ônibus Teresina", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (loading && card == null) {
                Txt("Consultando o SIU ao vivo…", size = 16.sp, color = c.textDim, raw = true)
            } else {
                card?.let { BusCardView(it) }
                if (text.isNotBlank()) Txt(text, size = 15.sp, lineHeight = 21.sp, raw = true)
            }
            SettingsGroup {
                SettingsRow(
                    "Atualizar previsão",
                    subtitle = "Consulta o SIU de novo com sua localização atual",
                    icon = Ic.Refresh, chevron = true,
                    onClick = { rev++ },
                )
                SettingsRow(
                    "Permissões e alertas de ônibus",
                    subtitle = "Localização, notificações, paradas favoritas e chave do Google opcional",
                    icon = Ic.Bell, chevron = true,
                    onClick = { nav.push(app.ocmobile.ui.Route.PhoneTools) },
                )
            }
            Txt(
                "Dica: segure um espaço vazio da tela inicial do celular → Widgets → Eliane para adicionar " +
                    "o widget de voz (microfone) e o widget de ônibus ao vivo.",
                size = 13.sp, color = c.textDim, lineHeight = 19.sp, raw = true,
            )
        }
    }
}
