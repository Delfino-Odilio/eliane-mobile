package app.ocmobile.ui.screens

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.Tabs
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop

val GROUPS = listOf("day" to "By day", "status" to "By state", "folder" to "By folder", "none" to "No groups")

/** Settings → Layout: the pieces borrowed from the new Claude app, each one on, off or changed here. */
@Composable
fun LayoutScreen(nav: Nav) {
    val c = Oc.c
    val prefs = Graph.prefs
    var dialog by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().screenBackdrop("Layout")) {
        TopBar("Layout", left = { IconBtn(Ic.Back, { nav.pop() }) }, serif = true)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            Label("Tabs at the bottom")
            SettingsGroup {
                SettingsRow("Show tabs", subtitle = "The side menu still opens every section", icon = Ic.Menu, trailing = { OcSwitch(prefs.tabBar) { prefs.tabBar = it } })
                if (prefs.tabBar) SettingsRow("Keep them in chats", subtitle = "Off: a chat takes the whole screen", icon = app.ocmobile.ui.theme.Ic.Expand, trailing = { OcSwitch(prefs.tabsInChat) { prefs.tabsInChat = it } })
            }
            if (prefs.tabBar) {
                Spacer(Modifier.height(12.dp))
                val shown = Tabs.shown()
                SettingsGroup {
                    shown.forEachIndexed { i, t ->
                        SettingsRow(t.label, icon = t.icon, trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (i > 0) IconBtn(Ic.ArrowUp, { Tabs.move(t.key, -1) }, size = 40.dp, iconSize = 18.dp, tint = c.textDim)
                                if (i < shown.lastIndex) IconBtn(Ic.ChevronDown, { Tabs.move(t.key, 1) }, size = 40.dp, iconSize = 18.dp, tint = c.textDim)
                                OcSwitch(true) { Tabs.toggle(t.key) }
                            }
                        })
                    }
                    Tabs.all.filter { a -> shown.none { it.key == a.key } }.forEach { t ->
                        SettingsRow(t.label, icon = t.icon, titleColor = c.textDim, trailing = { OcSwitch(false) { Tabs.toggle(t.key) } })
                    }
                }
            }
            Label("Chat list")
            SettingsGroup {
                SettingsRow("Group chats", subtitle = GROUPS.first { it.first == prefs.group() }.second, icon = Ic.ListCheck, onClick = { dialog = "group" })
                SettingsRow("Side menu", subtitle = "Sections and what the list shows", icon = Ic.Menu, chevron = true, onClick = { nav.push(Route.SideMenu) })
            }
            Label("Message field")
            SettingsGroup {
                SettingsRow("The + button", subtitle = if (prefs.plusStyle == "popover") "A small menu, the rest under More" else "The full sheet", icon = Ic.Plus, onClick = { dialog = "plus" })
                SettingsRow("Folder and branch above it", subtitle = "In code chats; a tap opens Git", icon = Ic.Branch, trailing = { OcSwitch(prefs.composerChips) { prefs.composerChips = it } })
                SettingsRow("Hold the mic to dictate", subtitle = "Let go and the words go into the field", icon = Ic.Mic, trailing = { OcSwitch(prefs.micHold) { prefs.micHold = it } })
            }
            Label("Replies and search")
            SettingsGroup {
                SettingsRow("Changed files under a reply", subtitle = "A Files button that lists and opens them", icon = Ic.File, trailing = { OcSwitch(prefs.replyFiles) { prefs.replyFiles = it } })
                SettingsRow("Search finds projects", icon = Ic.Folder, trailing = { OcSwitch(prefs.searchProjects) { prefs.searchProjects = it } })
            }
            Label("Code")
            SettingsGroup {
                SettingsRow("Wrap long lines", icon = Ic.Diff, trailing = { OcSwitch(prefs.wrapLines) { prefs.wrapLines = it } })
                SettingsRow("+ and − in changes", icon = Ic.Diff, trailing = { OcSwitch(prefs.diffSigns) { prefs.diffSigns = it } })
                SettingsRow("Code text size", subtitle = CODE_SIZES.first { it.first == prefs.codeSize }.second, icon = Ic.FontSize, onClick = { dialog = "codeSize" })
            }
            Spacer(Modifier.height(16.dp))
            Txt("Everything here only changes how the app is laid out; nothing is sent anywhere.", Modifier.padding(horizontal = 24.dp), size = 13.sp, color = c.textDim)
        }
    }
    when (dialog) {
        "group" -> ChoiceDialog("Group chats", GROUPS.map { Triple(it.first, it.second, null) }, prefs.group(), { prefs.listGroup = it }) { dialog = null }
        "plus" -> ChoiceDialog("The + button", listOf(Triple("popover", "Small menu", null), Triple("sheet", "Full sheet", null)), prefs.plusStyle, { prefs.plusStyle = it }) { dialog = null }
        "codeSize" -> ChoiceDialog("Code text size", CODE_SIZES.map { Triple(it.first, it.second, null) }, prefs.codeSize, { prefs.codeSize = it }) { dialog = null }
    }
}

val CODE_SIZES = listOf("11" to "Small", "12" to "Normal", "14" to "Large")

@Composable
private fun Label(text: String) = Txt(text, Modifier.padding(start = 24.dp, top = 20.dp, bottom = 8.dp), size = 14.sp, color = Oc.c.textDim)
