package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.screenBackdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.imePadding
import app.ocmobile.ui.components.tap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.ocmobile.Graph
import app.ocmobile.runtime.RuntimeState
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.ChoiceRow
import app.ocmobile.ui.components.Chip
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.ModelSheet
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.AppIcons
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.components.riseIn

@Composable
fun ChoiceDialog(title: String, options: List<Triple<String, String, ImageVector?>>, selected: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val c = Oc.c
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.clip(Oc.round(32.dp)).background(c.bg).border(1.dp, c.border, Oc.round(32.dp)).heightIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
            Txt(title, Modifier.padding(start = 24.dp, top = 16.dp, bottom = 10.dp), size = 22.sp)
            options.forEach { (k, l, ic) -> ChoiceRow(l, k == selected, { onSelect(k); onDismiss() }, icon = ic) }
        }
    }
}

@Composable
fun SettingsScreen(nav: Nav, onMenu: () -> Unit) {
    val c = Oc.c
    val prefs = Graph.prefs
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val rt by Graph.runtime.state.collectAsState()
    val providers by Graph.catalog.providers.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    var modelSheet by remember { mutableStateOf(false) }
    var iconSheet by remember { mutableStateOf(false) }
    val hasGo = providers.any { it.id == "opencode-go" }
    val modelLabel = Graph.catalog.selectedLabel()
    val serverText = when (rt) {
        is RuntimeState.Running -> "Running, OpenCode ${(rt as RuntimeState.Running).version}"
        is RuntimeState.Starting -> "Starting…"
        is RuntimeState.Crashed -> "Crashed"
        else -> "Stopped"
    }

    val almost = Oc.almost
    // eliane: tiles filled like Claude's, no outline; other looks keep their outlined cards
    val card = if (almost) Modifier.clip(Oc.round(22.dp)).background(c.surface) else Modifier.clip(Oc.round(22.dp)).border(1.dp, c.border, Oc.round(22.dp))
    Box(Modifier.fillMaxSize().screenBackdrop("SettingsScreen1")) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", left = { app.ocmobile.ui.components.MenuBtn(onMenu) }, right = { IconBtn(Ic.Info, { nav.push(Route.About) }) }, serif = true)
        Column(Modifier.weight(1f).verticalScroll(app.ocmobile.ui.components.rememberKeptScroll("SettingsScreen")).navigationBarsPadding().padding(bottom = if (almost) 96.dp else 32.dp)) {
            // Account card (in Messenger, a profile like in Telegram)
            if (Oc.look.id == "messenger") Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(96.dp) { nav.push(Route.Profile) }
                Spacer(Modifier.height(12.dp))
                Txt(prefs.userName.ifBlank { "OpenCode" }, size = 22.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Txt(if (hasGo) "OpenCode Go" else "free models", size = 14.sp, color = c.link, modifier = Modifier.padding(top = 2.dp))
            } else Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().riseIn(0).then(card)
                    .clickable { nav.push(if (prefs.signedIn.isBlank()) Route.Login else Route.Providers) }.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // the photo opens Profile, where it can be changed
                app.ocmobile.ui.screens.Avatar(48.dp) { nav.push(Route.Profile) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Txt(prefs.userName.ifBlank { "OpenCode" }, size = 19.sp)
                    Txt(
                        when (prefs.signedIn) { "github" -> "Signed in with GitHub"; "google" -> "Signed in with Google"; "email" -> "Signed in with email"; "key" -> "Using an API key"; else -> "Not signed in" },
                        size = 14.sp, color = c.textDim, modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Box(Modifier.clip(Oc.pill).background(c.text).padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Txt(if (hasGo) "Go" else "Free", size = 14.sp, color = c.bg)
                }
                if (!almost) { Spacer(Modifier.width(10.dp)); Ico(Ic.ChevronRight, tint = c.textDim, size = 22.dp) }
            }
            if (prefs.signedIn.isBlank()) {
                Column(Modifier.padding(16.dp).fillMaxWidth().riseIn(1).then(card).padding(24.dp)) {
                    Txt("Sign in for more", size = 21.sp)
                    Txt("Free models share a limit per internet connection. Sign in with GitHub or Google for a free allowance of your own.", size = 17.sp, color = c.textDim, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
                    Pill("Sign in", { nav.push(Route.Login) })
                }
            } else if (!hasGo) {
                Column(Modifier.padding(16.dp).fillMaxWidth().riseIn(1).then(card).padding(24.dp)) {
                    Txt("Want more models?", size = 21.sp)
                    Txt("Connect OpenCode Go, Zen or any other provider to unlock stronger models.", size = 17.sp, color = c.textDim, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
                    Pill("Connect", { nav.push(Route.Providers) })
                }
            }

            // Like in Claude: three short groups, the rest on nested screens. Fonts, sizes, the side menu,
            // winter and the mascot's habits live under Appearance.
            // Tudo numa tela só, para facilitar: conexão, servidor, voz e GitHub em seções,
            // sem precisar caçar em telas separadas. As telas antigas continuam existindo.
            app.ocmobile.ui.components.SectionLabel("Conectar com a Muse")
            MuseSettingsCard()
            app.ocmobile.ui.components.SectionLabel("Conexão — OpenRouter")
            OpenRouterSettingsCard(nav)
            app.ocmobile.ui.components.SectionLabel("Servidor local")
            LocalServerSettingsCard(nav)
            app.ocmobile.ui.components.SectionLabel("Voz")
            SettingsGroup {
                SettingsRow("Voz de leitura e ElevenLabs", subtitle = "Voz do Android, idioma e a chave da ElevenLabs", icon = Ic.Volume, onClick = { dialog = "ttsVoice" })
                SettingsRow("Assistente de voz padrão", subtitle = "Chamar a Eliane pelo gesto ou botão de assistente e abrir direto na conversa por voz", icon = Ic.Mic, onClick = {
                    // Ask for the assistant role itself first (Android 10+): the system dialog
                    // offers Eliane directly, now that she declares a VoiceInteractionService.
                    // Already the assistant, or no role manager: the voice-input/default-apps
                    // settings, where she can be picked (or swapped back) by hand.
                    val roleAsked = android.os.Build.VERSION.SDK_INT >= 29 && runCatching {
                        val roles = ctx.getSystemService(android.app.role.RoleManager::class.java)
                        if (roles != null && roles.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT) &&
                            !roles.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)
                        ) {
                            ctx.startActivity(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_ASSISTANT))
                            true
                        } else false
                    }.getOrDefault(false)
                    val opened = roleAsked || runCatching {
                        ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS))
                    }.isSuccess || runCatching {
                        ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                    }.isSuccess
                    if (!opened) Graph.chats.toasts.tryEmit("Abra Configurações do Android > Apps > Apps padrão > App assistente digital e escolha a Eliane")
                })
            }
            // ElevenLabs e GitHub também direto aqui: antes a ElevenLabs só vivia dentro do
            // diálogo de voz (inalcançável) e o cartão do GitHub nunca era chamado
            ElevenLabsSection()
            app.ocmobile.ui.components.SectionLabel("GitHub")
            GitHubSettingsCard(nav)
            app.ocmobile.ui.components.SectionLabel("Appearance")
            SettingsGroup(Modifier.riseIn(4)) {
                ColorModeCards()
                SettingsRow("Appearance", subtitle = "Interface, fonts, side menu, winter, Eliane", icon = Ic.Palette, onClick = { nav.push(Route.Appearance) })
                SettingsRow("App icon", subtitle = AppIcons.all.firstOrNull { it.id == AppIcons.current(prefs.appIcon) }?.label, icon = Ic.Image, onClick = { iconSheet = true })
            }
            Spacer(Modifier.height(16.dp))
            SettingsGroup(Modifier.riseIn(5)) {
                SettingsRow("Report a bug", subtitle = "Opens an issue on GitHub with the details filled in", icon = Ic.Warning, onClick = { dialog = "bug" })
            }
            if (prefs.signedIn.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                SettingsGroup(Modifier.riseIn(6)) {
                    SettingsRow("Log out", icon = Ic.External, titleColor = c.danger, onClick = {
                        scope.launch {
                            for (pid in listOf("opencode", "opencode-go", "github-copilot", "google", "groq", "openrouter")) runCatching { Graph.api.removeAuth(pid) }
                            runCatching { Graph.api.disposeAll() }
                            app.ocmobile.data.Vault.forgetAccount()
                            prefs.signedIn = ""; runCatching { Graph.catalog.refresh() }
                        }
                    })
                }
            }
            // as after a fresh install: settings, chats on this phone, memory, keys and the environment all go,
            // and the welcome comes again
            Spacer(Modifier.height(16.dp))
            SettingsGroup(Modifier.riseIn(7)) {
                SettingsRow("Full reset", subtitle = "Erases everything and starts over, as after installing", icon = Ic.Trash, titleColor = c.danger, onClick = { dialog = "wipe" })
            }
        }
    }

    if (almost) SettingsSearchBar(nav, Modifier.align(Alignment.BottomCenter))
    }

    if (dialog == "wipe") OcDialog("Erase everything?", { dialog = null }, confirmText = "Erase", danger = true, onConfirm = {
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        if (am?.clearApplicationUserData() != true) Graph.chats.toasts.tryEmit("Couldn't erase")
    }) {
        Txt("Settings, chats kept on this phone, memory, keys and the OpenCode environment are deleted. The app closes and opens like the first time. This can't be undone.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
    }

    if (dialog == "bug") BugDialog { dialog = null }
    if (dialog == "ttsVoice") VoicePickerDialog(onLanguage = { dialog = "voice" }) { dialog = null }
    when (dialog) {
        "voice" -> ChoiceDialog("Speech language", app.ocmobile.data.Speech.languages.map { Triple(it.first, it.second, null) }, prefs.speechLang, { prefs.speechLang = it }) { dialog = "ttsVoice" }
        "notify" -> OcDialog("Notifications", { dialog = null }) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt("Progress on lock screen", size = 16.sp, color = c.text)
                        Txt("What the agent is doing, with Allow and Deny buttons", size = 14.sp, color = c.textDim)
                    }
                    Spacer(Modifier.width(12.dp))
                    var live by remember { mutableStateOf(prefs.liveNotify) }
                    OcSwitch(live) { live = it; prefs.liveNotify = it }
                }
                Spacer(Modifier.height(14.dp))
                app.ocmobile.ui.components.SmallButton("System settings", {
                    ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                })
            }
        }
    }
    if (modelSheet) ModelSheet { modelSheet = false }
    if (iconSheet) IconPickerSheet { iconSheet = false }
}

/** "Capabilities": model, memory, agents, skills, what Claude keeps in the section of the same name. */
@Composable
fun CapabilitiesScreen(nav: Nav) {
    val c = Oc.c
    val prefs = Graph.prefs
    var modelSheet by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().screenBackdrop("SettingsScreen2")) {
        TopBar("Capabilities", left = { IconBtn(Ic.Back, { nav.pop() }) }, serif = true)
        Column(Modifier.weight(1f).verticalScroll(app.ocmobile.ui.components.rememberKeptScroll("CapabilitiesScreen")).navigationBarsPadding().padding(bottom = 32.dp)) {
            SettingsGroup {
                SettingsRow("Model", subtitle = Graph.catalog.selectedLabel(), icon = Ic.Cpu, onClick = { modelSheet = true })
                SettingsRow("Models & small model", icon = Ic.Sparkle, onClick = { nav.push(Route.Models) })
            }
            Spacer(Modifier.height(16.dp))
            SettingsGroup {
                SettingsRow("Memory", subtitle = if (prefs.memoryEnabled) "${app.ocmobile.data.Memory.shelves().size} shelves" else "Off", icon = Ic.Scroll, onClick = { nav.push(Route.Memory) })
                SettingsRow("Custom instructions", subtitle = app.ocmobile.data.Instructions.active()?.name ?: app.ocmobile.data.I18n.t("Off"), icon = Ic.Edit, onClick = { nav.push(Route.Instructions) })
                SettingsRow("Agents", subtitle = prefs.agent.replaceFirstChar { it.uppercase() }, icon = Ic.Bot, onClick = { nav.push(Route.Agents) })
                SettingsRow("Team", subtitle = when (prefs.teamMode) { "manual" -> "Your team, ${app.ocmobile.data.Team.members.size} helpers"; "auto" -> "Automatic, up to ${app.ocmobile.data.Team.max} helpers"; else -> "Off" }, icon = Ic.Users, onClick = { nav.push(Route.Team) })
                SettingsRow("Mega search", subtitle = if (prefs.megaEnabled) "Beta, in the model menu" else "Beta, off", icon = Ic.Globe, onClick = { nav.push(Route.MegaSettings) })
                SettingsRow("Skills", subtitle = "${app.ocmobile.data.Skills.local().size} skills, type / in a chat", icon = Ic.Scroll, onClick = { nav.push(Route.Skills) })
            }
            // eliane: the empty space under the list gets a small cloud with a hint
            if (Oc.look.id == "cloud") Column(Modifier.fillMaxWidth().padding(top = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                app.ocmobile.ui.components.MiniCloudIcon(56.dp)
                Spacer(Modifier.height(14.dp))
                Txt("Start with Model: the rest can wait.", size = 15.sp, color = c.textDim)
            }
        }
    }
    if (modelSheet) ModelSheet { modelSheet = false }
}

/**
 * Custom instructions, like "personal preferences" in Claude, in named sets: the user's own words that go to the
 * model with every message. One set is active; a switch turns them all off. What a set says is the user's choice
 * and responsibility, and the screen says so; the model and its provider still decide what they answer.
 */
@Composable
fun InstructionsScreen(nav: Nav) {
    val c = Oc.c
    val prefs = Graph.prefs
    val I = app.ocmobile.data.Instructions
    var sets by remember { mutableStateOf(I.sets()) }
    var active by remember { mutableStateOf(prefs.activeInstructions) }
    var on by remember { mutableStateOf(prefs.instructionsOn) }
    var instead by remember { mutableStateOf(prefs.instructionsReplacePersona) }
    var deleting by remember { mutableStateOf<String?>(null) }
    // the open set's text lives here so a file or the clipboard can be added to what is on screen
    var editText by remember { mutableStateOf<Pair<String, String>?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    fun reload() { sets = I.sets(); active = prefs.activeInstructions }
    fun pick(id: String) { prefs.activeInstructions = id; active = id; editText = null }
    fun setText(id: String, t: String) { I.upsert((I.sets().firstOrNull { it.id == id } ?: return).copy(text = t)); editText = id to t; sets = I.sets() }
    // .md, .txt or any text file: a new set named after the file, or (adding) the file's text under the open set's
    var adding by remember { mutableStateOf(false) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes().take(400_000).toByteArray(), Charsets.UTF_8) } }.getOrNull() ?: return@forEach
            val name = app.ocmobile.data.Attachments.describe(ctx, uri).name.substringBeforeLast('.').ifBlank { app.ocmobile.data.I18n.t("Set") }
            if (adding && active.isNotEmpty()) {
                val cur = I.sets().firstOrNull { it.id == active }?.text.orEmpty()
                setText(active, if (cur.isBlank()) text.trim() else cur.trimEnd() + "\n\n" + text.trim())
            } else {
                val n = app.ocmobile.data.Instructions.Set(I.newId(), name, text.trim())
                I.upsert(n); pick(n.id)
            }
        }
        reload()
    }
    Column(Modifier.fillMaxSize().screenBackdrop("InstructionsScreen").imePadding()) {
        TopBar("Custom instructions", left = { IconBtn(Ic.Back, { nav.pop() }) }, serif = true)
        Column(Modifier.weight(1f).verticalScroll(androidx.compose.foundation.rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            SettingsGroup {
                SettingsRow("Use custom instructions", subtitle = "Sent to the model with every message, in every chat", icon = Ic.Edit, trailing = { OcSwitch(on) { on = it; prefs.instructionsOn = it } })
                SettingsRow("Instead of Eliane's character", subtitle = "Only your set goes to the model, without Eliane's own personality", icon = Ic.Cloud, trailing = { OcSwitch(instead) { instead = it; prefs.instructionsReplacePersona = it } })
            }
            Txt(
                "You decide what goes here and you are responsible for it. The model and its provider still decide what they answer.",
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp), size = 13.sp, color = c.textDim, lineHeight = 19.sp,
            )
            SectionLabel("Sets")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                sets.forEach { s ->
                    val sel = s.id == active
                    val shape = Oc.round(18.dp)
                    Column(
                        Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, if (sel) c.text.copy(alpha = 0.5f) else c.border, shape)
                            .then(if (sel) Modifier else Modifier.tap(scale = 0.99f) { pick(s.id) }).padding(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioDot(sel)
                            Spacer(Modifier.width(12.dp))
                            if (sel) {
                                var name by remember(s.id) { mutableStateOf(s.name) }
                                androidx.compose.foundation.text.BasicTextField(
                                    name, { name = it; I.upsert(s.copy(name = it, text = I.sets().firstOrNull { x -> x.id == s.id }?.text ?: s.text)) },
                                    Modifier.weight(1f), singleLine = true,
                                    textStyle = androidx.compose.ui.text.TextStyle(color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, fontFamily = Oc.body),
                                    cursorBrush = androidx.compose.ui.graphics.SolidColor(c.text),
                                )
                                Txt("Delete", Modifier.clip(Oc.pill).tap { deleting = s.id }.padding(horizontal = 8.dp, vertical = 4.dp), size = 14.sp, color = c.textDim)
                            } else Column(Modifier.weight(1f)) {
                                Txt(s.name, size = 16.sp, weight = FontWeight.Medium, maxLines = 1, raw = true)
                                Txt(s.text.ifBlank { "Empty" }, size = 13.sp, color = c.textDim, maxLines = 2, raw = s.text.isNotBlank())
                            }
                        }
                        if (sel) {
                            Spacer(Modifier.height(12.dp))
                            val text = editText?.takeIf { it.first == s.id }?.second ?: s.text
                            app.ocmobile.ui.components.OcTextField(
                                text, { setText(s.id, it) },
                                placeholder = "Paste a prompt or write your own. For example: answer briefly, in Russian, explain code step by step", singleLine = false, minLines = 8,
                            )
                            // how big it is: every message carries it, so a long set costs tokens each time
                            Txt(
                                "${text.length} " + app.ocmobile.data.I18n.t("characters") + ", ~${(text.length + 3) / 4} " + app.ocmobile.data.I18n.t("tokens with every message"),
                                Modifier.padding(top = 6.dp, start = 4.dp), size = 12.sp, color = c.textDim, raw = true,
                            )
                            Row(Modifier.padding(top = 8.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                app.ocmobile.ui.components.SmallButton("Paste", {
                                    val t = clip.getText()?.text.orEmpty()
                                    if (t.isNotBlank()) setText(s.id, if (text.isBlank()) t.trim() else text.trimEnd() + "\n\n" + t.trim())
                                })
                                app.ocmobile.ui.components.SmallButton("Add from file", { adding = true; picker.launch(arrayOf("text/*", "application/octet-stream")) })
                                app.ocmobile.ui.components.SmallButton("Copy set", {
                                    val n = s.copy(id = I.newId(), name = s.name + " 2", text = text)
                                    I.upsert(n); pick(n.id); reload()
                                })
                                app.ocmobile.ui.components.SmallButton("Share as .md", {
                                    runCatching {
                                        val f = java.io.File(ctx.cacheDir, "view/instructions").apply { mkdirs() }.let { java.io.File(it, s.name.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "instructions" } + ".md") }
                                        f.writeText(text)
                                        app.ocmobile.ui.components.OutFiles.share(ctx, f)
                                    }
                                })
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Txt(
                        "+ New set", Modifier.clip(Oc.pill).tap {
                            val n = app.ocmobile.data.Instructions.Set(I.newId(), app.ocmobile.data.I18n.t("Set") + " ${sets.size + 1}", "")
                            I.upsert(n); pick(n.id); reload()
                        }.padding(vertical = 8.dp, horizontal = 4.dp),
                        size = 15.sp, color = c.link, weight = FontWeight.Medium,
                    )
                    // a prompt saved as a file (.md, .txt): each file becomes a set named after it
                    Txt(
                        "Import .md or .txt", Modifier.clip(Oc.pill).tap { adding = false; picker.launch(arrayOf("text/*", "application/octet-stream")) }.padding(vertical = 8.dp, horizontal = 4.dp),
                        size = 15.sp, color = c.link, weight = FontWeight.Medium,
                    )
                }
                if (sets.isNotEmpty() && active.isNotEmpty()) Txt(
                    "Use no set", Modifier.clip(Oc.pill).tap { pick("") }.padding(vertical = 4.dp, horizontal = 4.dp), size = 14.sp, color = c.textDim,
                )
            }
        }
    }
    deleting?.let { id ->
        OcDialog("Delete this set?", { deleting = null }, "Delete", { I.remove(id); deleting = null; reload() }, danger = true) {
            Txt("Its text is gone for good.", size = 16.sp, color = c.textDim)
        }
    }
}

/** A round choice mark: a ring, filled in the middle when chosen. */
@Composable
private fun RadioDot(on: Boolean) {
    val c = Oc.c
    Box(Modifier.size(20.dp).clip(androidx.compose.foundation.shape.CircleShape).border(1.5.dp, if (on) c.text else c.textDim.copy(alpha = 0.6f), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
        if (on) Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.text))
    }
}

/** "OpenCode": the server on the phone, providers, config, like the Claude Code section in Claude. */
@Composable
fun OcSettingsScreen(nav: Nav) {
    val c = Oc.c
    val rt by Graph.runtime.state.collectAsState()
    Column(Modifier.fillMaxSize().screenBackdrop("SettingsScreen3")) {
        TopBar("OpenCode", left = { IconBtn(Ic.Back, { nav.pop() }) }, serif = true)
        Column(Modifier.weight(1f).verticalScroll(app.ocmobile.ui.components.rememberKeptScroll("OcSettingsScreen")).navigationBarsPadding().padding(bottom = 32.dp)) {
            SettingsGroup {
                SettingsRow("Providers", subtitle = "Sign-ins, API keys, your own server (Ollama, vLLM)", icon = Ic.Key, onClick = { nav.push(Route.Providers) })
                SettingsRow("Local server", subtitle = when (rt) {
                    is RuntimeState.Running -> "Running, OpenCode ${(rt as RuntimeState.Running).version}"
                    is RuntimeState.Starting -> "Starting…"; is RuntimeState.Crashed -> "Restarting…"; else -> "Stopped"
                }, icon = Ic.Server, onClick = { nav.push(Route.Server) })
                SettingsRow("Config (opencode.json)", icon = Ic.Code, onClick = { nav.push(Route.ConfigEditor) })
                if (Graph.paths.localSupported && !Graph.devices.isRemote) {
                    SettingsRow("Files", subtitle = "Everything in the local Ubuntu", icon = Ic.Folder, onClick = { nav.push(Route.Files("/root")) })
                    SettingsRow("Terminal", subtitle = "Run commands in Ubuntu yourself", icon = Ic.Terminal, onClick = { nav.push(Route.Terminal) })
                    SettingsRow("Storage", subtitle = "What takes space, and clearing it", icon = Ic.Drive, onClick = { nav.push(Route.Storage) })
                }
                SettingsRow("Backup & move", subtitle = "Everything in one file", icon = Ic.Archive, onClick = { nav.push(Route.Backup) })
            }
        }
    }
}

/** "Appearance": everything that is only taste, out of the way of the main settings, like Claude's own page. */
@Composable
fun AppearanceScreen(nav: Nav) {
    val c = Oc.c
    val prefs = Graph.prefs
    var dialog by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().screenBackdrop("SettingsScreen4")) {
        TopBar("Appearance", left = { IconBtn(Ic.Back, { nav.pop() }) }, serif = true)
        Column(Modifier.weight(1f).verticalScroll(app.ocmobile.ui.components.rememberKeptScroll("AppearanceScreen")).navigationBarsPadding().padding(bottom = 32.dp)) {
            SettingsGroup {
                ColorModeCards()
                SettingsRow("Interface", subtitle = app.ocmobile.ui.theme.Looks.of(prefs.edition).title, icon = Ic.Palette, onClick = { nav.push(Route.Edition) })
                if (prefs.colorMode != "light") SettingsRow("AMOLED black", subtitle = "Pure black in the dark theme", icon = Ic.Moon, trailing = { OcSwitch(prefs.amoled) { prefs.amoled = it } })
                SettingsRow(
                    "Accent color", subtitle = app.ocmobile.ui.theme.ACCENTS.firstOrNull { it.first == prefs.accentColor }?.second ?: "Default",
                    icon = Ic.Palette, onClick = { dialog = "accent" },
                    trailing = { Box(Modifier.size(18.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.accent)) },
                )
            }
            app.ocmobile.ui.components.SectionLabel("Text")
            SettingsGroup {
                SettingsRow("Font", subtitle = if (prefs.fontStyle == "default") "Default (serif replies)" else "System", icon = Ic.FontSize, onClick = { dialog = "font" })
                SettingsRow("Text size", subtitle = TEXT_SIZES.firstOrNull { it.first == prefs.textSize }?.second ?: "Medium", icon = Ic.File, onClick = { dialog = "size" })
                SettingsRow("Display size", subtitle = when (prefs.uiScale) { "90" -> "Compact"; "110" -> "Large"; "120" -> "Extra large"; else -> "Default" }, icon = Ic.Expand, onClick = { dialog = "scale" })
            }
            app.ocmobile.ui.components.SectionLabel("Replies")
            SettingsGroup {
                SettingsRow("Reply font", subtitle = mapOf("sans" to "Sans", "serif" to "Serif", "mono" to "Monospace")[prefs.replyFont] ?: "The look's own", icon = Ic.FontSize, onClick = { dialog = "replyFont" })
                SettingsRow("Line spacing", subtitle = mapOf("tight" to "Tight", "loose" to "Loose")[prefs.lineSpacing] ?: "Normal", icon = Ic.Menu, onClick = { dialog = "lines" })
                SettingsRow("Space between messages", subtitle = mapOf("compact" to "Compact", "roomy" to "Roomy")[prefs.chatDensity] ?: "Normal", icon = Ic.Expand, onClick = { dialog = "density" })
            }
            app.ocmobile.ui.components.SectionLabel("Code")
            SettingsGroup {
                SettingsRow("Code font", subtitle = if (prefs.codeFont == "mono") "Monospace" else "System", icon = Ic.Terminal, onClick = { dialog = "code" })
                SettingsRow("Code text size", subtitle = CODE_SIZES.first { it.first == prefs.codeSize }.second, icon = Ic.FontSize, onClick = { dialog = "codeSize" })
                SettingsRow("Wrap long lines", icon = Ic.Diff, trailing = { OcSwitch(prefs.wrapLines) { prefs.wrapLines = it } })
                SettingsRow("+ and − in changes", icon = Ic.Diff, trailing = { OcSwitch(prefs.diffSigns) { prefs.diffSigns = it } })
            }
            app.ocmobile.ui.components.SectionLabel("More")
            SettingsGroup {
                SettingsRow("Side menu and layout", subtitle = "Sections, tabs, chat groups, the + menu", icon = Ic.Menu, chevron = true, onClick = { nav.push(Route.Layout) })
                SettingsRow("Winter", subtitle = if (prefs.winter) "Snow, frost and the New Year, 1 December to 15 January" else "Off", icon = Ic.Sparkle, chevron = true, onClick = { nav.push(Route.Winter) })
                SettingsRow("Eliane", subtitle = "How the eyes react, outfits", icon = Ic.Cloud, chevron = true, onClick = { nav.push(Route.MascotSettings) })
            }
        }
    }
    when (dialog) {
        "accent" -> ChoiceDialog("Accent color", app.ocmobile.ui.theme.ACCENTS.map { (hex, name) -> Triple(hex, name, null) }, prefs.accentColor, { prefs.accentColor = it }) { dialog = null }
        "font" -> ChoiceDialog("Font", listOf(Triple("default", "Default (serif replies)", null), Triple("system", "System", Ic.Phone)), prefs.fontStyle, { prefs.fontStyle = it }) { dialog = null }
        "size" -> ChoiceDialog("Text size", TEXT_SIZES, prefs.textSize, { prefs.textSize = it }) { dialog = null }
        "scale" -> ChoiceDialog("Display size", listOf(Triple("90", "Compact", null), Triple("100", "Default", null), Triple("110", "Large", null), Triple("120", "Extra large", null)), prefs.uiScale, { prefs.uiScale = it }) { dialog = null }
        "replyFont" -> ChoiceDialog("Reply font", listOf(Triple("", "The look's own", null), Triple("sans", "Sans", null), Triple("serif", "Serif", null), Triple("mono", "Monospace", null)), prefs.replyFont, { prefs.replyFont = it }) { dialog = null }
        "lines" -> ChoiceDialog("Line spacing", listOf(Triple("tight", "Tight", null), Triple("", "Normal", null), Triple("loose", "Loose", null)), prefs.lineSpacing, { prefs.lineSpacing = it }) { dialog = null }
        "density" -> ChoiceDialog("Space between messages", listOf(Triple("compact", "Compact", null), Triple("", "Normal", null), Triple("roomy", "Roomy", null)), prefs.chatDensity, { prefs.chatDensity = it }) { dialog = null }
        "code" -> ChoiceDialog("Code font", listOf(Triple("mono", "Monospace", null), Triple("system", "System", null)), prefs.codeFont, { prefs.codeFont = it }) { dialog = null }
        "codeSize" -> ChoiceDialog("Code text size", CODE_SIZES.map { Triple(it.first, it.second, null) }, prefs.codeSize, { prefs.codeSize = it }) { dialog = null }
    }
}

/** What happened: a couple of lines and, optionally, the tail of the server log; then GitHub opens. */
@Composable
private fun BugDialog(onDismiss: () -> Unit) {
    val c = Oc.c
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var what by remember { mutableStateOf("") }
    var withLog by remember { mutableStateOf(true) }
    OcDialog("Report a bug", onDismiss, confirmText = "Open GitHub", onConfirm = {
        app.ocmobile.data.BugReport.open(ctx, "Bug: " + what.trim().lineSequence().firstOrNull().orEmpty().take(70), what, withLog) // i18n-ignore
        onDismiss()
    }) {
        Column {
            Txt("What did you do, and what went wrong?", size = 15.sp, color = c.textDim)
            Spacer(Modifier.height(10.dp))
            OcTextField(what, { what = it }, Modifier.fillMaxWidth(), placeholder = "The chat froze after…", singleLine = false, minLines = 3)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt("Attach server log", size = 15.sp)
                    Txt("Last lines, passwords and keys removed", size = 13.sp, color = c.textDim)
                }
                OcSwitch(withLog) { withLog = it }
            }
            Spacer(Modifier.height(8.dp))
            Txt("You'll see everything on GitHub before you send it. Needs a GitHub account.", size = 13.sp, color = c.textDim, lineHeight = 18.sp)
        }
    }
}

/** The reading voices installed for the speech language: tap one to hear it, the tick marks the one in use. */
@Composable
private fun VoicePickerDialog(onLanguage: () -> Unit, onDismiss: () -> Unit) {
    val c = Oc.c
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = Graph.prefs
    var tts by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }
    var voices by remember { mutableStateOf<List<android.speech.tts.Voice>>(emptyList()) }
    var picked by remember { mutableStateOf(prefs.ttsVoice) }
    val sample = if (app.ocmobile.data.Speech.tag().startsWith("ru")) "Привет! Так я буду читать ответы вслух." else "Hi! This is how I'll read replies aloud."
    androidx.compose.runtime.DisposableEffect(Unit) {
        var t: android.speech.tts.TextToSpeech? = null
        t = android.speech.tts.TextToSpeech(ctx.applicationContext) { st ->
            if (st == android.speech.tts.TextToSpeech.SUCCESS) { tts = t; voices = app.ocmobile.data.Speech.voicesFor(t!!, app.ocmobile.data.Speech.ttsLocale(sample)) }
        }
        onDispose { t?.stop(); t?.shutdown() }
    }
    fun quality(v: android.speech.tts.Voice) = app.ocmobile.data.I18n.t(when {
        v.quality >= android.speech.tts.Voice.QUALITY_VERY_HIGH -> "Natural"
        v.quality >= android.speech.tts.Voice.QUALITY_HIGH -> "Clear"
        else -> "Basic"
    }) + if (v.isNetworkConnectionRequired) ", " + app.ocmobile.data.I18n.t("online") else ""
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.clip(Oc.round(32.dp)).background(c.bg).border(1.dp, c.border, Oc.round(32.dp)).heightIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
            Txt("Voice", Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp), size = 22.sp)
            SettingsRow("Speech language", subtitle = app.ocmobile.data.Speech.label(), icon = Ic.Mic, onClick = onLanguage)
            Txt("Reading voice", Modifier.padding(start = 24.dp, top = 12.dp, bottom = 4.dp), size = 17.sp)
            Txt("Tap a voice to hear it.", Modifier.padding(start = 24.dp, bottom = 10.dp), size = 14.sp, color = c.textDim)
            ChoiceRow("The most natural one", picked.isBlank(), { picked = ""; prefs.ttsVoice = ""; tts?.let { app.ocmobile.data.Speech.applyVoice(it, sample); it.speak(sample, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "try") } })
            if (tts != null && voices.isEmpty()) Txt("No voices for this language. Install them in Android settings → Text-to-speech.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), size = 14.sp, color = c.textDim)
            // the most natural voice and two more of the same language, not every voice the phone has
            voices.drop(1).take(2).forEachIndexed { i, v ->
                ChoiceRow("Voice ${i + 2}", picked == v.name, subtitle = quality(v), onClick = {
                    picked = v.name; prefs.ttsVoice = v.name
                    tts?.let { it.voice = v; it.setPitch(1f); it.speak(sample, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "try") }
                })
            }
            ElevenLabsSection()
        }
    }
}

/** ElevenLabs female voice: the user's own API key (kept only on this phone), on/off, voice choice.
 *  Without a key, internet or credits she falls back to the Android voice above. */
@Composable
private fun ElevenLabsSection() {
    val c = Oc.c
    val prefs = Graph.prefs
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var on by remember { mutableStateOf(prefs.elevenOn) }
    var key by remember { mutableStateOf(prefs.elevenKey) }
    var voices by remember { mutableStateOf<List<app.ocmobile.data.ElevenLabs.Voice>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    Txt("Voz ElevenLabs (feminina)", Modifier.padding(start = 24.dp, top = 20.dp, bottom = 4.dp), size = 17.sp)
    Txt("A voz feminina padrão já vem escolhida; falta só a sua chave. Cole sua chave da ElevenLabs: ela fala com voz feminina natural em português. Precisa de internet e consome créditos da sua conta; sem chave ou sem internet, usa a voz do Android. A chave fica só neste celular — cada usuário cola a sua, nenhuma chave vem embutida no app.",
        Modifier.padding(horizontal = 24.dp, vertical = 6.dp), size = 14.sp, color = c.textDim, lineHeight = 20.sp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Txt("Usar ElevenLabs", size = 16.sp, color = c.text)
            Txt(app.ocmobile.data.ElevenLabs.voiceName, size = 14.sp, color = c.textDim)
        }
        OcSwitch(on) { on = it; prefs.elevenOn = it }
    }
    Box(Modifier.padding(horizontal = 24.dp, vertical = 6.dp)) {
        OcTextField(key, { key = it; prefs.elevenKey = it.trim(); if (it.trim().length >= 20) app.ocmobile.data.ClipboardGuard.clearIfContains(Graph.app, it.trim()) }, placeholder = "Chave API da ElevenLabs (sk_…)", password = true, mono = true)
    }
    SettingsRow("Testar voz agora", subtitle = "Ela fala uma frase de teste e mostra o erro se houver", icon = Ic.Volume, onClick = {
        val ctx = Graph.app
        note = "Testando…"
        scope.launch {
            val sample = "Oi, eu sou a Eliane. Minha voz está funcionando."
            val spoke = if (app.ocmobile.data.ElevenLabs.enabled)
                runCatching { app.ocmobile.data.ElevenLabs.speak(ctx, listOf(sample)) }.getOrDefault(false) else false
            note = when {
                spoke -> "Voz ElevenLabs funcionando (${app.ocmobile.data.ElevenLabs.voiceName})."
                app.ocmobile.data.ElevenLabs.enabled -> {
                    Speaker.toggle(ctx, sample)
                    "ElevenLabs não falou: ${app.ocmobile.data.ElevenLabs.lastError.ifBlank { "erro desconhecido" }}. Testando a voz do Android…"
                }
                else -> { Speaker.toggle(ctx, sample); "Sem chave ElevenLabs: testando a voz do Android. Cole sua chave acima para a voz feminina natural." }
            }
        }
    })
    SettingsRow("Carregar vozes da minha conta", subtitle = if (loading) "Carregando…" else "Lista as vozes femininas para escolher", icon = Ic.Waveform, onClick = {
        if (!loading) {
            loading = true; note = ""
            scope.launch {
                voices = app.ocmobile.data.ElevenLabs.voices()
                loading = false
                note = if (voices.isEmpty()) "Não consegui carregar: confira a chave e a internet. A voz padrão feminina continua valendo." else ""
            }
        }
    })
    if (note.isNotBlank()) Txt(note, Modifier.padding(horizontal = 24.dp, vertical = 6.dp), size = 14.sp, color = c.textDim, lineHeight = 20.sp)
    voices.filter { it.gender.equals("female", true) }.ifEmpty { voices }.take(12).forEach { v ->
        ChoiceRow(v.name, app.ocmobile.data.ElevenLabs.voiceId == v.id,
            subtitle = listOf(v.gender, v.language).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null },
            onClick = { prefs.elevenVoiceId = v.id; prefs.elevenVoiceName = v.name; prefs.elevenOn = true; on = true })
    }
}



/** Conectar com a Muse de quem instalou o app: cada usuário liga a Eliane dele com a Muse
 *  dele. Token e endereço são gerados neste aparelho e ele passa os dois para a Muse dele;
 *  nenhuma conta ou credencial vem embutida. A Muse dele consulta a fila de pedidos pela rede
 *  privada (Tailscale), executa e devolve o resultado, que a Eliane mostra e fala. */
@Composable
private fun MuseSettingsCard() {
    val c = Oc.c
    val prefs = Graph.prefs
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    var on by remember { mutableStateOf(prefs.museOn) }
    var token by remember { mutableStateOf(app.ocmobile.data.MuseBridge.token()) }
    var pedido by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    // relê a fila quando um pedido/resultado muda (version) e o estado do servidor
    val version = app.ocmobile.data.MuseBridge.version
    val running = app.ocmobile.data.MuseBridge.running
    val lastAccess = app.ocmobile.data.MuseBridge.lastAccess
    val pedidos = remember(version) { app.ocmobile.data.MuseBridge.pedidos() }
    val pendentes = pedidos.count { it.status == "pendente" }
    val addresses = remember(on, running) { app.ocmobile.data.MuseBridge.addresses() }
    val tailscale = addresses.firstOrNull { it.startsWith("100.") }

    fun copy(text: String, what: String) {
        clip.setText(androidx.compose.ui.text.AnnotatedString(text))
        note = "$what copiado. Cole no chat da sua Muse."
    }

    SettingsGroup {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Txt(
                "Conecte esta Eliane com a sua Muse. Aperte para conectar, passe o endereço e o token abaixo para a sua Muse no chat dela, e ela acessa este app pela rede privada (Tailscale): consulta os pedidos que você deixar aqui ou por voz (\u201cpede para a Muse…\u201d), executa e devolve o resultado, que a Eliane mostra e fala.",
                size = 15.sp, color = c.textDim, lineHeight = 21.sp, raw = true,
            )
            Spacer(Modifier.height(10.dp))
            Txt(
                "Segurança: a ponte só escuta no endereço Tailscale deste celular (100.x) e no próprio aparelho (127.0.0.1) — nunca na rede Wi-Fi/local inteira. Sem o Tailscale ligado, ela não fica alcançável de fora; ligue o Tailscale e desligue/ligue a conexão para ela passar a ouvir no 100.x.",
                size = 13.sp, color = c.textDim, lineHeight = 19.sp, raw = true,
            )
            Spacer(Modifier.height(10.dp))
            Txt(
                "Pedidos são recados: enviar mensagem em seu nome, gastar ou apagar algo continua exigindo a sua aprovação no chat da sua Muse. Nenhuma chave sua (OpenRouter, ElevenLabs, GitHub) é exposta por esta conexão.",
                size = 13.sp, color = c.textDim, lineHeight = 19.sp, raw = true,
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt(if (on) "Conectado com a sua Muse" else "Conectar com a sua Muse", size = 16.sp, raw = true)
                    Txt(
                        when {
                            on && running -> "Ouvindo na porta ${app.ocmobile.data.MuseBridge.PORT}" +
                                if (lastAccess > 0) " · último acesso da sua Muse há pouco" else " · aguardando a sua Muse acessar"
                            on -> "Ligando…"
                            else -> "Desligado: ninguém acessa este app"
                        },
                        size = 14.sp, color = if (on && running) c.ok else c.textDim, raw = true,
                    )
                }
                OcSwitch(on) { v ->
                    on = v; prefs.museOn = v
                    app.ocmobile.data.MuseBridge.sync()
                    note = if (v) "Conexão ligada. Passe o endereço e o token para a sua Muse." else "Conexão desligada."
                }
            }
            if (app.ocmobile.data.MuseBridge.error.isNotBlank())
                Txt(app.ocmobile.data.MuseBridge.error, size = 14.sp, color = c.danger, modifier = Modifier.padding(top = 8.dp), raw = true)
            Spacer(Modifier.height(14.dp))
            Txt("Endereço deste celular (Tailscale)", size = 14.sp, color = c.textDim, raw = true)
            Txt(
                tailscale ?: "Tailscale não detectado neste celular. Instale o Tailscale, entre na sua conta e volte aqui. (A ponte nunca usa o endereço do Wi-Fi/rede local.)",
                size = 15.sp, modifier = Modifier.padding(top = 4.dp), raw = true,
            )
            if (tailscale != null) {
                Spacer(Modifier.height(8.dp))
                app.ocmobile.ui.components.SmallButton("Copiar endereço", { copy(tailscale, "Endereço") })
            }
            Spacer(Modifier.height(14.dp))
            Txt("Token (só deste aparelho)", size = 14.sp, color = c.textDim, raw = true)
            Txt(token, size = 14.sp, modifier = Modifier.padding(top = 4.dp), raw = true)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                app.ocmobile.ui.components.SmallButton("Copiar token", { copy(token, "Token") })
                app.ocmobile.ui.components.SmallButton("Gerar novo token", {
                    token = app.ocmobile.data.MuseBridge.regenerateToken()
                    note = "Token novo gerado. O antigo parou de valer: passe este para a sua Muse."
                })
            }
            Spacer(Modifier.height(16.dp))
            OcTextField(pedido, { pedido = it }, placeholder = "Pedido para a sua Muse…", singleLine = false, minLines = 2)
            Spacer(Modifier.height(10.dp))
            Pill("Enviar pedido para a minha Muse", {
                val t = pedido.trim()
                if (t.isNotBlank()) {
                    if (!on) { on = true; prefs.museOn = true; app.ocmobile.data.MuseBridge.sync() }
                    app.ocmobile.data.MuseBridge.addPedido(t, "configurações")
                    pedido = ""
                    note = "Pedido na fila. Quando a sua Muse consultar, ela executa e o resultado aparece aqui e na voz."
                }
            }, enabled = pedido.isNotBlank(), modifier = Modifier.fillMaxWidth())
            if (note.isNotBlank()) Txt(note, size = 14.sp, color = c.ok, modifier = Modifier.padding(top = 10.dp), lineHeight = 19.sp, raw = true)
            if (pedidos.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Txt("Pedidos ($pendentes aguardando)", size = 15.sp, raw = true)
                pedidos.takeLast(5).reversed().forEach { p ->
                    Spacer(Modifier.height(10.dp))
                    Txt("• " + p.texto, size = 14.sp, lineHeight = 19.sp, raw = true)
                    Txt(
                        when {
                            p.resultado.isNotBlank() -> "Sua Muse: " + p.resultado
                            p.status == "pendente" -> "Aguardando a sua Muse consultar…"
                            else -> p.status
                        },
                        size = 13.sp, color = c.textDim, lineHeight = 18.sp, modifier = Modifier.padding(start = 12.dp, top = 2.dp), raw = true,
                    )
                }
            }
        }
    }
}

/** OpenRouter direto, na própria tela de configuração: abrir o site, adicionar/validar a
 *  API key, modo direto e modelo — sem sair daqui. A conversa direta continua na tela dela. */
@Composable
private fun OpenRouterSettingsCard(nav: Nav) {
    val c = Oc.c
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = Graph.prefs
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var key by remember { mutableStateOf(prefs.openRouterKey) }
    var direct by remember { mutableStateOf(prefs.aiMode == "openrouter") }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<app.ocmobile.data.OpenRouter.Model>>(emptyList()) }
    var showModels by remember { mutableStateOf(false) }
    var modelName by remember { mutableStateOf(app.ocmobile.data.OpenRouter.modelName) }

    fun connect() {
        val k = key.trim()
        if (k.isBlank() || busy) return
        busy = true; error = null; status = "Conferindo a chave na OpenRouter…"
        scope.launch {
            try {
                val label = app.ocmobile.data.OpenRouter.validate(k)
                prefs.openRouterKey = k; key = k
                direct = true
                prefs.signedIn = "openrouter"; prefs.loginSeen = true
                app.ocmobile.data.Hybrid.switchBrain("online")
                status = "$label. Conectado: a Eliane responde no chat atual e na voz pelo cérebro online, servidor local parado."
            } catch (e: Exception) {
                error = e.message ?: "Não consegui validar a chave. Confira a internet e tente de novo."
                status = null
            } finally { busy = false }
        }
    }

    SettingsGroup {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Txt(
                if (app.ocmobile.data.OpenRouter.enabled) "Conectado · cérebro online no chat atual da Eliane · $modelName"
                else "Crie a chave no site da OpenRouter e cole aqui. Ela responde no chat atual, sem tela nova e sem servidor local.",
                size = 15.sp, color = c.textDim, lineHeight = 21.sp, raw = true,
            )
            Spacer(Modifier.height(14.dp))
            Pill("Abrir openrouter.ai/keys", {
                ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(app.ocmobile.data.OpenRouter.KEYS_URL)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }, modifier = Modifier.fillMaxWidth(), icon = Ic.External)
            Spacer(Modifier.height(12.dp))
            OcTextField(key, { key = it }, placeholder = "Adicionar API key (sk-or-…)", password = true, mono = true)
            Spacer(Modifier.height(10.dp))
            Pill(if (busy) "Conferindo…" else "Conectar e validar a chave", { connect() }, enabled = key.trim().length > 12 && !busy, modifier = Modifier.fillMaxWidth())
            status?.let { Spacer(Modifier.height(10.dp)); Txt(it, size = 14.sp, color = c.ok, lineHeight = 19.sp, raw = true) }
            error?.let { Spacer(Modifier.height(10.dp)); Txt(it, size = 14.sp, color = c.danger, lineHeight = 19.sp, raw = true) }
        }
        SettingsRow("Cérebro online (OpenRouter)", subtitle = "Desligado: só o cérebro local no celular", icon = Ic.Key, trailing = {
            OcSwitch(direct) { on ->
                direct = on; if (!app.ocmobile.data.Hybrid.switchBrain(if (on) "online" else "local")) direct = false
            }
        })
        SettingsRow("Modelo", subtitle = modelName, icon = Ic.Cpu, chevron = true, onClick = {
            showModels = !showModels
            if (showModels && models.isEmpty()) scope.launch { models = app.ocmobile.data.OpenRouter.models() }
        })
        if (showModels) {
            ChoiceRow("Modelos gratuitos (automático)", prefs.openRouterModel == "openrouter/free",
                onClick = { prefs.openRouterModel = "openrouter/free"; prefs.openRouterModelName = "Modelos gratuitos (automático)"; modelName = prefs.openRouterModelName },
                subtitle = "openrouter/free · a OpenRouter escolhe um modelo grátis disponível", badge = "grátis")
            if (models.isEmpty()) Txt("Buscando modelos na OpenRouter…", Modifier.padding(horizontal = 20.dp, vertical = 10.dp), size = 14.sp, color = c.textDim, raw = true)
            models.take(40).forEach { m ->
                ChoiceRow(m.name, prefs.openRouterModel == m.id,
                    onClick = { prefs.openRouterModel = m.id; prefs.openRouterModelName = m.name; modelName = m.name },
                    subtitle = m.id, badge = if (m.free) "grátis" else null)
            }
            Txt("Modelos sem o selo “grátis” consomem créditos da sua conta OpenRouter.",
                Modifier.padding(horizontal = 20.dp, vertical = 10.dp), size = 13.sp, color = c.textDim, raw = true)
        }
        SettingsRow("Chat da Eliane", subtitle = "É lá que ela responde, online ou local, com a origem embaixo de cada resposta", icon = Ic.Chat, onClick = { nav.root(Route.Home) })
    }
}

/** Servidor local (OpenCode/proot) na configuração: estado, ligar/desligar e o que evita ele cair. */
@Composable
private fun LocalServerSettingsCard(nav: Nav) {
    val c = Oc.c
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = Graph.prefs
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val rt by Graph.runtime.state.collectAsState()
    val (label, color) = when (val s = rt) {
        is RuntimeState.Running -> "Rodando, OpenCode ${s.version}" to c.ok
        is RuntimeState.Starting -> "Iniciando…" to c.warn
        is RuntimeState.Crashed -> "Caiu, reiniciando…" to c.danger
        else -> "Parado" to c.textDim
    }
    SettingsGroup {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Txt(label, size = 17.sp, color = color, raw = true)
            Txt("Ubuntu no celular (proot). No Android 14+ o sistema pode encerrar ele sozinho; o modo direto da OpenRouter evita isso.",
                size = 14.sp, color = c.textDim, lineHeight = 20.sp, modifier = Modifier.padding(top = 4.dp), raw = true)
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (rt is RuntimeState.Running || rt is RuntimeState.Starting)
                    app.ocmobile.ui.components.SmallButton("Parar", { Graph.runtime.stopServer() }, danger = true)
                else app.ocmobile.ui.components.SmallButton("Iniciar", { Graph.runtime.startServer() }, filled = true)
                app.ocmobile.ui.components.SmallButton("Reiniciar", {
                    Graph.runtime.stopServer()
                    scope.launch { kotlinx.coroutines.delay(1200); Graph.runtime.startServer() }
                })
            }
        }
        SettingsRow("Iniciar com o app", icon = Ic.Zap, trailing = {
            var on by remember { mutableStateOf(prefs.autoStartServer) }
            OcSwitch(on) { on = it; prefs.autoStartServer = it }
        })
        SettingsRow("Manter CPU acordada", subtitle = "Segura o servidor vivo com a tela apagada", icon = Ic.Server, trailing = {
            var on by remember { mutableStateOf(prefs.keepAwake) }
            OcSwitch(on) {
                on = it; prefs.keepAwake = it
                if (Graph.runtime.serverAlive) runCatching {
                    ctx.startService(android.content.Intent(ctx, app.ocmobile.runtime.ServerService::class.java)
                        .setAction(app.ocmobile.runtime.ServerService.ACTION_WAKE))
                }
            }
        })
        SettingsRow("Não matar em segundo plano", subtitle = "Tirar a Eliane da otimização de bateria", icon = Ic.Zap, onClick = {
            runCatching {
                ctx.startActivity(android.content.Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:" + ctx.packageName),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        })
        SettingsRow("Detalhes do servidor", subtitle = "Log, versão, ferramentas, espaço e reinstalar", icon = Ic.Terminal, onClick = { nav.push(Route.Server) })
        SettingsRow("OpenCode", subtitle = "Provedores, config, arquivos e terminal", icon = Ic.Code, onClick = { nav.push(Route.OcSettings) })
    }
}

/** GitHub na configuração: estado da conexão e o caminho para conectar/reconectar. */
@Composable
private fun GitHubSettingsCard(nav: Nav) {
    val c = Oc.c
    val prefs = Graph.prefs
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var signed by remember { mutableStateOf(app.ocmobile.data.GitHub.signedIn) }
    SettingsGroup {
        SettingsRow(
            if (signed) "@" + prefs.githubLogin else "GitHub não conectado",
            subtitle = if (signed) "Conectado: ela trabalha nos seus repositórios como você"
                       else "Conecte para ela clonar, editar e enviar código nos seus repositórios",
            icon = Ic.GitHub, chevron = true, onClick = { nav.push(Route.GitHub) },
        )
        SettingsRow(if (signed) "Reconectar GitHub" else "Conectar GitHub",
            subtitle = "Abre a tela de conexão com código de aprovação", icon = Ic.Refresh,
            onClick = { nav.push(Route.GitHub) })
        if (signed) SettingsRow("Sair do GitHub", icon = Ic.External, titleColor = c.danger, onClick = {
            scope.launch { app.ocmobile.data.GitHub.signOut(); signed = false }
        })
    }
}

/** Color mode as three small pictures of the app: light, dark and half of each for "system". */
@Composable
private fun ColorModeCards() {
    val c = Oc.c
    val prefs = Graph.prefs
    // the row's own background: in a group the gaps between rows are the line color, and this row is not a band apart
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
    ) {
        listOf("light" to "Light", "dark" to "Dark", "system" to "System").forEach { (k, l) ->
            val on = prefs.colorMode == k
            Column(Modifier.weight(1f), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                val shape = Oc.round(14.dp)
                androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxWidth().height(64.dp).clip(shape)
                        .border(if (on) 2.dp else 1.dp, if (on) c.text else c.border, shape)
                        .clickable { prefs.colorMode = k },
                ) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        val light = androidx.compose.ui.graphics.Color(0xFFF6F5F2); val dark = androidx.compose.ui.graphics.Color(0xFF1B1B1D)
                        when (k) {
                            "light" -> drawRect(light)
                            "dark" -> drawRect(dark)
                            else -> {
                                drawRect(light)
                                val p = androidx.compose.ui.graphics.Path().apply { moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                                drawPath(p, dark)
                            }
                        }
                        // two lines of "text" and the input with its button
                        val ink = if (k == "light") androidx.compose.ui.graphics.Color(0x55000000) else androidx.compose.ui.graphics.Color(0x66FFFFFF)
                        val u = size.width / 10
                        drawRoundRect(ink, androidx.compose.ui.geometry.Offset(u, size.height * 0.2f), androidx.compose.ui.geometry.Size(u * 5, 3.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(2f))
                        drawRoundRect(ink, androidx.compose.ui.geometry.Offset(u, size.height * 0.33f), androidx.compose.ui.geometry.Size(u * 3.5f, 3.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(2f))
                        drawRoundRect(ink, androidx.compose.ui.geometry.Offset(u, size.height * 0.62f), androidx.compose.ui.geometry.Size(u * 8, size.height * 0.22f), androidx.compose.ui.geometry.CornerRadius(8f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                        drawCircle(c.accent, size.height * 0.06f, androidx.compose.ui.geometry.Offset(u * 8.2f, size.height * 0.73f))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Txt(l, size = 14.sp, color = if (on) c.text else c.textDim)
            }
        }
    }
}

/** The app's text size, the chat included: three steps were too few to read from arm's length or fit more in. */
private val TEXT_SIZES = listOf(
    Triple("smaller", "Smaller", null), Triple("small", "Small", null), Triple("medium", "Medium", null),
    Triple("large", "Large", null), Triple("larger", "Larger", null), Triple("largest", "Largest", null),
)
