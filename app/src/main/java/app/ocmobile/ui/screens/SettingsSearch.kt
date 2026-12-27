package app.ocmobile.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.data.I18n
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.riseIn
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc

/** A place in Settings: its name, where it lives, words people may look for it by, and the screen it opens. */
private class Spot(val title: String, val where: String, val words: String, val icon: ImageVector, val route: Route)

private val spots = listOf(
    Spot("Profile", "Account", "name photo avatar about me имя фото аватар обо мне профиль", Ic.User, Route.Profile), // i18n-ignore
    Spot("Usage", "Account", "limits billing tokens cost spend лимиты оплата токены расход", Ic.Chart, Route.Usage), // i18n-ignore
    Spot("GitHub", "Account", "repos repository git token репозиторий гит токен", Ic.GitHub, Route.GitHub), // i18n-ignore
    Spot("Providers", "Account", "api key keys sign in login base url openai anthropic openrouter ollama server ключ ключи вход адрес провайдер сервер", Ic.Key, Route.Providers), // i18n-ignore
    Spot("Capabilities", "App", "memory model default effort thinking память модель по умолчанию размышление", Ic.Sliders, Route.Capabilities), // i18n-ignore
    Spot("Instructions", "Capabilities", "custom instructions system prompt character persona инструкции промпт характер", Ic.Edit, Route.Instructions), // i18n-ignore
    Spot("Skills", "Capabilities", "skill 3d website animation slash скиллы навыки 3д сайт анимация", Ic.Sparkle, Route.Skills), // i18n-ignore
    Spot("Models", "Capabilities", "model list hide pin модели список скрыть закрепить", Ic.Cpu, Route.Models), // i18n-ignore
    Spot("Agents", "Capabilities", "agent build plan helpers sub-agents агенты помощники план", Ic.Users, Route.Agents), // i18n-ignore
    Spot("Permissions", "App", "ask auto edit allow approve разрешения спрашивать авто", Ic.Shield, Route.PermissionsCfg), // i18n-ignore
    Spot("Phone tools", "App", "phone sms camera contacts act телефон смс камера контакты", Ic.Phone, Route.PhoneTools), // i18n-ignore
        Spot("Controle do celular", "App", "acessibilidade controlar tocar rolar digitar abrir app print tela whatsapp", Ic.Phone, Route.PhoneControl), // i18n-ignore
    Spot("Connectors", "App", "mcp servers tools integrations коннекторы инструменты", Ic.Puzzle, Route.Connectors), // i18n-ignore
    Spot("OpenCode", "App", "server local ubuntu update version log restart storage space terminal сервер убунту обновление версия лог перезапуск место память терминал", Ic.Terminal, Route.OcSettings), // i18n-ignore
    Spot("Memory", "App", "remember facts память запомнить факты", Ic.Sparkle, Route.Memory), // i18n-ignore
    Spot("Storage", "App", "space size gigabytes clean clear cache free memory disk место размер гигабайт очистить кэш освободить диск хранилище", Ic.Drive, Route.Storage), // i18n-ignore
    Spot("Files", "OpenCode", "files explorer folders ubuntu browse файлы проводник папки", Ic.Folder, Route.Files("/root")), // i18n-ignore
    Spot("Terminal", "OpenCode", "terminal shell command bash console терминал консоль команда", Ic.Terminal, Route.Terminal), // i18n-ignore
    Spot("Backup", "App", "export import restore save резервная копия экспорт импорт восстановить", Ic.Download, Route.Backup), // i18n-ignore
    Spot("Appearance", "Appearance", "theme dark light font size text winter snow look тема тёмная светлая шрифт размер зима снег вид оформление", Ic.Palette, Route.Appearance), // i18n-ignore
    Spot("Side menu", "Appearance", "drawer sidebar recents pinned боковое меню панель недавние закреплённые", Ic.Menu, Route.SideMenu), // i18n-ignore
    Spot("Eliane", "Appearance", "mascot eliane eyes pet olhos mascote облачко маскот", Ic.Cloud, Route.MascotSettings), // i18n-ignore
    Spot("Layout", "Appearance", "tabs bottom bar вкладки нижняя панель", Ic.Sections, Route.Layout), // i18n-ignore
    Spot("About", "Settings", "version licenses help версия лицензии помощь о приложении", Ic.Info, Route.About), // i18n-ignore
)

/**
 * Search in Settings, as in ChatGPT: a field at the bottom of the screen, under the thumb. Typing narrows the
 * places down by their name in either language and by the words people look for them by.
 */
@Composable
fun SettingsSearchBar(nav: Nav, modifier: Modifier = Modifier) {
    val c = Oc.c
    var open by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxWidth().background(Brush.verticalGradient(0f to c.bg.copy(alpha = 0f), 0.45f to c.bg, 1f to c.bg))
            .navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 14.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(54.dp).clip(CircleShape).background(c.surface).border(1.dp, c.border, CircleShape)
                .tap(scale = 0.98f) { open = true }.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { Ico(Ic.Search, tint = c.textDim, size = 21.dp); Spacer(Modifier.width(12.dp)); Txt("Search settings", size = 17.sp, color = c.textDim) }
    }
    if (open) SettingsSearch(nav) { open = false }
}

@Composable
private fun SettingsSearch(nav: Nav, close: () -> Unit) {
    val c = Oc.c
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    var shown by remember { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // the field exists only once the fade has started: asking for focus at once found nothing to focus
    LaunchedEffect(Unit) {
        shown = true
        repeat(10) { kotlinx.coroutines.delay(50); if (runCatching { focus.requestFocus() }.isSuccess) { keyboard?.show(); return@LaunchedEffect } }
    }
    androidx.activity.compose.BackHandler { close() }
    val words = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val found = spots.filter { s ->
        val hay = (s.title + " " + I18n.t(s.title) + " " + I18n.t(s.where) + " " + s.words).lowercase()
        words.all { it in hay }
    }
    AnimatedVisibility(shown, enter = fadeIn(tween(Mo.SMALL, easing = Mo.Out)), exit = fadeOut(tween(Mo.TAP))) {
        Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().imePadding()) {
            LazyColumn(Modifier.weight(1f), reverseLayout = true, verticalArrangement = Arrangement.Bottom, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
                if (found.isEmpty()) item { Txt("Nothing here by that name", Modifier.padding(24.dp), size = 16.sp, color = c.textDim) }
                itemsIndexed(found.reversed(), key = { _, s -> s.title }) { i, s ->
                    Row(
                        Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(Oc.round(14.dp)).riseIn(i, 6.dp)
                            .tap(scale = 0.98f) { close(); nav.push(s.route) }.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ico(s.icon, tint = c.text, size = 22.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(s.title, size = 17.sp, maxLines = 1)
                            Txt(s.where, size = 14.sp, color = c.textDim, maxLines = 1)
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                shown, enter = slideInVertically(tween(Mo.MEDIUM, easing = Mo.Out)) { it / 2 } + fadeIn(tween(Mo.SMALL)), exit = slideOutVertically { it / 2 },
            ) {
                Row(Modifier.navigationBarsPadding().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).height(54.dp).clip(CircleShape).background(c.surface).border(1.dp, c.border, CircleShape).padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ico(Ic.Search, tint = c.textDim, size = 21.dp); Spacer(Modifier.width(12.dp))
                        Box(Modifier.weight(1f)) {
                            if (q.isEmpty()) Txt("Search settings", size = 17.sp, color = c.textDim)
                            BasicTextField(q, { q = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                                textStyle = TextStyle(color = c.text, fontSize = 17.sp, fontFamily = Oc.body), cursorBrush = SolidColor(c.text))
                        }
                    }
                    Box(Modifier.padding(start = 4.dp).clip(CircleShape).tap { close() }.padding(12.dp)) { Ico(Ic.Close, tint = c.text, size = 22.dp, contentDescription = app.ocmobile.data.I18n.t("Close")) }
                }
            }
        }
    }
}
