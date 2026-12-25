package app.ocmobile.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.rememberMotionEnabled
import kotlinx.coroutines.launch

/** One thing a version brought: an icon, a short name and a line saying what it does for you. */
class Feature(val icon: ImageVector, val title: String, val text: String)

/** The features of each version for [WhatsNewPage]; older versions only have plain lines in WhatsNew.notes. */
object WhatsNewFeatures {
    val byVersion: Map<String, List<Feature>> by lazy {
        mapOf(
            "0.0.4 beta-5" to listOf(
                Feature(Ic.Pin, "Ônibus Teresina ao vivo", "Pergunte naturalmente, sem comando: “qual ônibus tá perto de mim?”, “ônibus 202 tá onde?” ou “qual vai para o INSS?”. A Eliane puxa as previsões do SIU Mobile/TACOM na hora"),
                Feature(Ic.Chart, "Controle de Ônibus", "A resposta vem com mapa, tabela de linhas com horário previsto, status e localização, e o texto organizado logo abaixo — dados atualizados do SIU, nada fixo"),
                Feature(Ic.Refresh, "Atualiza, favorita e avisa", "Diga “atualiza a previsão”, “favorita essa parada” ou “me avisa quando o 202 estiver perto da parada do Fripisa” para receber notificação"),
                Feature(Ic.Shield, "Permissões só quando precisa", "Localização é pedida na hora da pergunta de ônibus perto (precisa ou aproximada) e notificação só para alerta. Parada pelo nome não pede GPS"),
                Feature(Ic.Waveform, "Também por voz", "Na conversa por voz ela responde curto: os primeiros ônibus, direção e minutos. A tabela completa fica na tela"),
            ),
            "0.0.4 beta-1" to listOf(
                Feature(Ic.Sparkle, "Think deeper", "Under a reply, ⋯ asks the same again at the model's deepest thinking"),
                Feature(Ic.Chart, "Your plan's limits", "ChatGPT, Claude, Copilot and Go show their own numbers for the model in use"),
                Feature(Ic.Menu, "Quieter and simpler", "Fewer colors, cleaner menus, and everything in the language you chose"),
                Feature(Ic.Back, "Back follows your finger", "Swipe back and the screen moves with you, the side menu too"),
                Feature(Ic.Drive, "Storage", "See what takes space and clear it in one tap. Eliane tells you when it grows past 3 GB"),
                Feature(Ic.Folder, "A folder for each chat", "What you send and what the agent makes stay with their chat and go with it"),
                Feature(Ic.Waveform, "Voice mode", "One quiet shape that listens, thinks and talks"),
                Feature(Ic.Terminal, "Files and Terminal", "Look through everything in Ubuntu and run commands yourself, in OpenCode settings"),
                Feature(Ic.Clock, "Questions don't stall a task", "No answer in 10 minutes and the agent picks the best option itself"),
                Feature(Ic.Check, "Fixes", "Saving several files, menus that showed the chat through them, screens that blinked after back, photo crop, big files"),
            ),
        )
    }
}

/** "What's new" opened by hand from About: shows the newest version's page again. */
object WhatsNewUi { var open by androidx.compose.runtime.mutableStateOf(false) }

/**
 * What's new after an update, in the almost way: the version's sign (a ball of dots with a moon on its ring) on
 * top, the version, then plain lines, a name and what it does, and one button at the bottom. No colors, no tiles.
 */
@Composable
fun WhatsNewPage(version: String, features: List<Feature>, onDone: () -> Unit) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    val motion = rememberMotionEnabled()
    val enter = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(Mo.SCREEN, easing = Mo.Out)) }
    fun close() = scope.launch { if (motion) enter.animateTo(0f, tween(Mo.SMALL, easing = Mo.Out)); onDone() }
    BackHandler { close() }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = enter.value }.background(c.bg)
            .clickable(remember { MutableInteractionSource() }, null) {},
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 140.dp)
                .graphicsLayer { translationY = (1f - enter.value) * 24.dp.toPx() },
        ) {
            OrbitMark(Modifier.fillMaxWidth().height(260.dp).riseIn(0), dot = c.text.copy(alpha = 0.62f), line = c.text.copy(alpha = 0.16f))
            Txt(version, Modifier.riseIn(0), size = 14.sp, color = c.textDim, raw = true)
            Spacer(Modifier.height(4.dp))
            Txt("What's new", Modifier.riseIn(0), size = 30.sp, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(26.dp))
            features.forEachIndexed { i, f ->
                Column(Modifier.fillMaxWidth().padding(bottom = 20.dp).riseIn(i + 1, 12.dp)) {
                    Txt(f.title, size = 16.sp, weight = FontWeight.Medium, lineHeight = 21.sp)
                    Spacer(Modifier.height(2.dp))
                    Txt(f.text, size = 15.sp, color = c.textDim, lineHeight = 21.sp)
                }
            }
        }
        // the button stays at the thumb, the list fades out under it on the page's own color
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(0f to c.bg.copy(alpha = 0f), 0.35f to c.bg, 1f to c.bg))
                .navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Pill("Got it", { close() }, Modifier.widthIn(max = 512.dp).fillMaxWidth().riseIn(features.size + 1))
        }
    }
}
