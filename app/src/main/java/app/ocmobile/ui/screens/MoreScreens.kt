package app.ocmobile.ui.screens

import app.ocmobile.ui.theme.screenBackdrop
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.BuildConfig
import app.ocmobile.Graph
import app.ocmobile.api.OcJson
import app.ocmobile.api.str
import app.ocmobile.runtime.RuntimeState
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.components.Chip
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.OcSheet
import app.ocmobile.ui.components.OcSwitch
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.Segmented
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File

// ---------- Connectors (MCP) ----------

@Composable
fun ConnectorsScreen(nav: Nav) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<JsonObject?>(null) }
    var add by remember { mutableStateOf(false) }
    suspend fun load() { status = runCatching { Graph.api.mcpStatus() }.getOrDefault(JsonObject(emptyMap())) }
    LaunchedEffect(Unit) { load() }
    Box(Modifier.fillMaxSize().screenBackdrop("MoreScreens1")) {
        Column(Modifier.fillMaxSize()) {
            TopBar("Connectors", left = { IconBtn(Ic.Back, { nav.pop() }) })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 120.dp)) {
                val s = status
                if (s == null) Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { Spinner(28.dp) }
                else if (s.isEmpty()) app.ocmobile.ui.components.EmptyState(Ic.Puzzle, "No connectors yet", "Connectors give the agent extra tools: databases, browsers, docs.", Modifier.padding(top = 40.dp))
                else SettingsGroup {
                    s.forEach { (name, v) ->
                        val st = (v as? JsonObject)?.str("status") ?: "unknown"
                        val on = st == "connected"
                        SettingsRow(name, subtitle = (v as? JsonObject)?.str("error") ?: app.ocmobile.data.I18n.t(st.replace('_', ' ')), icon = Ic.Puzzle, trailing = {
                            OcSwitch(on) { want ->
                                scope.launch { runCatching { if (want) Graph.api.mcpConnect(name) else Graph.api.mcpDisconnect(name) }; load() }
                            }
                        })
                    }
                }
                // bots in messengers live down here, out of the way
                Spacer(Modifier.height(16.dp))
                SettingsGroup {
                    SettingsRow("Integrations", subtitle = "Telegram, Discord and other bots", icon = Ic.Bot, chevron = true, onClick = { nav.push(app.ocmobile.ui.Route.Integrations) })
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp)) { Pill("Add connector", { add = true }, icon = Ic.Plus) }
    }
    if (add) AddConnectorDialog({ add = false; scope.launch { load() } })
}

@Composable
private fun AddConnectorDialog(onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("remote") }
    var target by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    OcDialog("Add connector", onDone, "Add", {
        val cfg = if (kind == "remote") buildJsonObject { put("type", "remote"); put("url", target.trim()); put("enabled", true) }
        else buildJsonObject {
            put("type", "local"); put("enabled", true)
            putJsonArray("command") { target.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { add(JsonPrimitive(it)) } }
        }
        scope.launch {
            runCatching { Graph.api.patchConfig(buildJsonObject { put("mcp", buildJsonObject { put(name.trim(), cfg) }) }); Graph.api.mcpAdd(name.trim(), cfg) }
                .onSuccess { onDone() }.onFailure { error = it.message }
        }
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OcTextField(name, { name = it }, placeholder = "Name (e.g. github)")
            Segmented(listOf("remote" to "Remote URL", "local" to "Local command"), kind, { kind = it })
            OcTextField(target, { target = it }, placeholder = if (kind == "remote") "https://…/mcp" else "npx -y @modelcontextprotocol/server-everything", mono = true)
            error?.let { Txt(it, size = 14.sp, color = Oc.c.danger) }
        }
    }
}

// ---------- Local server ----------

@Composable
fun ServerScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rt by Graph.runtime.state.collectAsState()
    val log by Graph.runtime.log.collectAsState()
    val prefs = Graph.prefs
    var showLog by remember { mutableStateOf(false) }
    var tools by remember { mutableStateOf<List<String>?>(null) }
    var reset by remember { mutableStateOf(false) }
    var reinstall by remember { mutableStateOf(false) }
    var clearingUndo by remember { mutableStateOf(false) }
    var space by remember { mutableStateOf<app.ocmobile.runtime.StorageUse?>(null) }
    var cleaning by remember { mutableStateOf(false) }
    var spaceInfo by remember { mutableStateOf(false) }
    fun measure() = scope.launch { space = kotlinx.coroutines.withContext(Dispatchers.IO) { app.ocmobile.runtime.Storage.measure(Graph.runtime.paths) } }
    LaunchedEffect(Unit) { measure() }

    Column(Modifier.fillMaxSize().screenBackdrop("MoreScreens2")) {
        TopBar("Local server", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(Oc.round(24.dp)).background(c.surface).padding(20.dp)) {
                val (label, color) = when (val s = rt) {
                    is RuntimeState.Running -> "Running, OpenCode ${s.version}" to c.ok
                    is RuntimeState.Starting -> "Starting…" to c.warn
                    is RuntimeState.Crashed -> s.message to c.danger
                    else -> "Stopped" to c.textDim
                }
                Txt(label, size = 19.sp, color = color)
                Txt("Ubuntu 24.04 (proot), 127.0.0.1:${prefs.serverPort}", size = 15.sp, color = c.textDim, modifier = Modifier.padding(top = 4.dp)) // i18n-ignore
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (rt is RuntimeState.Running || rt is RuntimeState.Starting) SmallButton("Stop", { Graph.runtime.stopServer() }, danger = true)
                    else SmallButton("Start", { Graph.runtime.startServer() }, filled = true)
                    SmallButton("Restart", { Graph.runtime.stopServer(); scope.launch { kotlinx.coroutines.delay(1200); Graph.runtime.startServer() } })
                    SmallButton("Log", { showLog = true })
                }
            }
            Spacer(Modifier.height(16.dp))
            SettingsGroup {
                SettingsRow("Start with the app", icon = Ic.Zap, trailing = { OcSwitch(prefs.autoStartServer) { prefs.autoStartServer = it } })
                // applies at once while the server runs; under it, what actually holds now (issue #25)
                val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                val exempt = remember(rt) { pm.isIgnoringBatteryOptimizations(ctx.packageName) }
                SettingsRow(
                    "Keep CPU awake while running",
                    subtitle = listOf(
                        if (app.ocmobile.runtime.ServerService.wakeHeld) "Holding now" else "Not holding now",
                        if (exempt) "battery optimization off" else "battery optimization on",
                    ).joinToString(", ") { app.ocmobile.data.I18n.t(it) },
                    icon = Ic.Server,
                    trailing = {
                        OcSwitch(prefs.keepAwake) {
                            prefs.keepAwake = it
                            if (Graph.runtime.serverAlive) runCatching { ctx.startService(Intent(ctx, app.ocmobile.runtime.ServerService::class.java).setAction(app.ocmobile.runtime.ServerService.ACTION_WAKE)) }
                        }
                    },
                )
                SettingsRow("Continue cut-off tasks", subtitle = "When the server comes back, a task it stopped in the middle goes on by itself", icon = Ic.Refresh, trailing = { OcSwitch(prefs.autoResume) { prefs.autoResume = it } })
                SettingsRow("Compatibility mode", subtitle = "PROOT_NO_SECCOMP: try it if crashes happen on your phone", icon = Ic.Shield, trailing = { OcSwitch(prefs.noSeccomp) { prefs.noSeccomp = it } })
                // Android 12+ kills "extra" child processes of apps (phantom process killer), and proot has many
                SettingsRow("Server keeps stopping?", subtitle = "Developer options → turn on “Disable child process restrictions”", icon = Ic.Info, onClick = {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { Graph.chats.toasts.tryEmit("Turn on Developer options first: tap Build number 7 times in About phone") }
                })
            }
            Spacer(Modifier.height(16.dp))
            SettingsGroup {
                val up = Graph.ocUpdater
                SettingsRow("Version ${prefs.opencodeVersion.ifBlank { "?" }}", subtitle = up.busy ?: prefs.ocUpdateError.ifBlank { "Checked once a day. A new build is tested first and takes over only when it works." }, icon = Ic.Download, onClick = {
                    scope.launch { up.check(manual = true) }
                })
                up.previous?.let { v ->
                    SettingsRow("Go back to the previous version", subtitle = "OpenCode $v is kept", icon = Ic.Undo, onClick = { scope.launch { up.rollback() } })
                }
                SettingsRow("Keep undo history", subtitle = "OpenCode saves a copy of the project before each edit, so changes can be undone. Off saves a lot of space", icon = Ic.Undo, trailing = {
                    var on by remember { mutableStateOf(prefs.undoHistory) }
                    OcSwitch(on) { v ->
                        on = v; prefs.undoHistory = v
                        scope.launch { runCatching { Graph.api.patchGlobalConfig(kotlinx.serialization.json.buildJsonObject { put("snapshot", kotlinx.serialization.json.JsonPrimitive(v)) }) } }
                    }
                })
                SettingsRow("Reinstall OpenCode", subtitle = "Downloads the program again. Chats, projects and sign-ins stay", icon = Ic.Refresh, onClick = { reinstall = true })
                SettingsRow("Space used", subtitle = space?.let { "${mbs(it.total)}" + if (it.freeable > 20_000_000) ", ${mbs(it.freeable)} can be freed" else "" } ?: "Counting…", icon = Ic.Server, onClick = { nav.push(app.ocmobile.ui.Route.Storage) }) // i18n-ignore
                fun install(compilers: Boolean) {
                    val lines = mutableStateListOf<String>(); tools = lines
                    scope.launch {
                        val code = Graph.runtime.installDevTools(compilers) { l -> scope.launch(Dispatchers.Main) { lines.add(l) } }
                        lines.add(if (code == 0) "✓ Done" else "✗ Failed (exit $code)")
                        measure()
                    }
                }
                // installed once, the rows turn into "Update", run at most once a day (issue #30)
                val haveDev = remember(tools) { app.ocmobile.runtime.Toolbox.devTools() }
                val haveCc = remember(tools) { app.ocmobile.runtime.Toolbox.compilers() }
                fun fresh(t: Long) = System.currentTimeMillis() - t < 24 * 3600_000L
                fun updateOr(compilers: Boolean, last: Long) {
                    if (fresh(last)) Graph.chats.toasts.tryEmit(app.ocmobile.data.I18n.t("Already updated today")) else install(compilers)
                }
                if (haveDev) SettingsRow("Update dev tools", subtitle = "Installed: git, ripgrep, curl, python3. Updates once a day at most", icon = Ic.Refresh, onClick = { updateOr(false, prefs.devToolsUpdated) })
                else SettingsRow("Install dev tools", subtitle = "git, ripgrep, curl, python3, about 120 MB", icon = Ic.Terminal, onClick = { install(false) })
                if (haveCc) SettingsRow("Update compilers", subtitle = "Installed: gcc, g++, make. Updates once a day at most", icon = Ic.Refresh, onClick = { updateOr(true, prefs.compilersUpdated) })
                else SettingsRow("Install compilers", subtitle = "gcc, g++, make for building code, about 250 MB", icon = Ic.Terminal, onClick = { install(true) })
                SettingsRow("Don't kill the server in background", subtitle = "Exempt the app from battery optimization", icon = Ic.Zap, onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                })
                SettingsRow("Reset environment", subtitle = "Deletes Ubuntu and everything inside it", icon = Ic.Trash, titleColor = c.danger, onClick = { reset = true })
            }
            Txt(
                app.ocmobile.data.I18n.t("Android 12+ may kill background child processes. If the server dies when the screen is off, run once from a computer:") + "\n" +
                    "adb shell device_config put activity_manager max_phantom_processes 2147483647\n" + // i18n-ignore
                    "adb shell settings put global settings_enable_monitor_phantom_procs false", // i18n-ignore
                size = 13.sp, color = c.textDim, modifier = Modifier.padding(20.dp), lineHeight = 19.sp, family = Oc.mono,
            )
        }
    }

    if (showLog) LogSheet(log) { showLog = false }
    tools?.let { lines -> LogSheet(lines, "Installing tools") { tools = null } }
    if (spaceInfo) space?.let { u ->
        OcDialog("Space used", { spaceInfo = false }, if (cleaning) "Freeing…" else "Free ${mbs(u.freeable)}", if (u.freeable <= 0 || cleaning) null else ({
            cleaning = true
            scope.launch {
                kotlinx.coroutines.withContext(Dispatchers.IO) { app.ocmobile.runtime.Storage.clean(Graph.runtime.paths) }
                prefs.ocPrevVersion = ""
                measure().join(); cleaning = false; spaceInfo = false
            }
        }), dismissText = "Close") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "OpenCode" to u.opencode, "Previous OpenCode" to u.previous, "Package cache" to u.aptCache,
                    "Your chats and projects" to u.home, "Undo history (snapshots)" to u.snapshots, "Download caches" to u.caches, "Ubuntu and installed tools" to u.system,
                ).filter { it.second > 0 }.forEach { (name, n) ->
                    Row(Modifier.fillMaxWidth()) {
                        Txt(name, size = 15.sp, modifier = Modifier.weight(1f))
                        Txt(mbs(n), size = 15.sp, color = Oc.c.textDim)
                    }
                }
                if (u.snapshots > 20_000_000) Txt(
                    if (clearingUndo) "Clearing…" else "Clear undo history (${mbs(u.snapshots)})",
                    Modifier.padding(top = 4.dp).clip(Oc.pill).tap(scale = 1f) {
                        if (!clearingUndo) { clearingUndo = true; scope.launch { Graph.runtime.clearUndoHistory(); measure().join(); clearingUndo = false } }
                    }.padding(vertical = 6.dp),
                    size = 15.sp, color = Oc.c.danger,
                )
                Txt(
                    "Freeing deletes the previous OpenCode (it also goes by itself three days after an update), downloaded packages and download caches. Chats, projects and settings stay.",
                    size = 14.sp, color = Oc.c.textDim, lineHeight = 20.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
    if (reinstall) OcDialog("Reinstall OpenCode?", { reinstall = false }, "Reinstall", {
        reinstall = false; scope.launch { Graph.runtime.reinstallOpencode() }
    }) { Txt("OpenCode is downloaded again and replaces the damaged one. Ubuntu, your chats, projects and sign-ins are not touched.", size = 16.sp, color = Oc.c.textDim) }
    if (reset) OcDialog("Reset environment?", { reset = false }, "Reset", {
        reset = false; Graph.runtime.resetRuntime()
    }, danger = true) { Txt("Ubuntu, OpenCode and all projects under /root will be deleted. Sessions history is lost too.", size = 16.sp, color = Oc.c.textDim) }
}

@Composable
private fun LogSheet(lines: List<String>, title: String = "Server log", onDismiss: () -> Unit) {
    val c = Oc.c
    val clip = LocalClipboardManager.current
    OcSheet(onDismiss, title, skipHalf = false) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmallButton("Copy", { clip.setText(AnnotatedString(lines.joinToString("\n"))) })
        }
        Column(Modifier.fillMaxWidth().height(480.dp).verticalScroll(rememberScrollState(), reverseScrolling = true).padding(16.dp)) {
            Txt(lines.joinToString("\n").ifBlank { "(empty)" }, size = 11.sp, family = Oc.mono, color = c.textDim, lineHeight = 15.sp)
        }
    }
}

// ---------- Config editor ----------

@Composable
fun ConfigEditorScreen(nav: Nav) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val pretty = remember { Json { prettyPrint = true } }
    suspend fun load() {
        text = runCatching { pretty.encodeToString(JsonObject.serializer(), Graph.api.config()) }.getOrElse { "{}" }; loaded = true
    }
    LaunchedEffect(Unit) { load() }
    Column(Modifier.fillMaxSize().screenBackdrop("MoreScreens3")) {
        TopBar("Config", left = { IconBtn(Ic.Back, { nav.pop() }) }, right = { IconBtn(Ic.Refresh, { scope.launch { load() } }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            Txt("Everything OpenCode supports in opencode.json: models, agents, MCP, permissions, formatters, instructions, keybinds. Changes are merged and applied at once.", size = 14.sp, color = c.textDim, modifier = Modifier.padding(bottom = 12.dp), lineHeight = 20.sp)
            if (!loaded) Spinner(26.dp) else OcTextField(text, { text = it; msg = null }, singleLine = false, minLines = 16, mono = true)
            Spacer(Modifier.height(14.dp))
            Pill("Save", {
                val o = runCatching { OcJson.parseToJsonElement(text) as JsonObject }.getOrNull()
                if (o == null) msg = "Not valid JSON object"
                else scope.launch { msg = runCatching { Graph.api.patchConfig(o); "Saved" }.getOrElse { it.message } }
            }, modifier = Modifier.fillMaxWidth())
            msg?.let { Txt(it, size = 15.sp, color = if (it == "Saved") c.ok else c.danger, modifier = Modifier.padding(top = 12.dp)) }
        }
    }
}

// ---------- Profile ----------

@Composable
fun ProfileScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    val prefs = Graph.prefs
    var name by remember { mutableStateOf(prefs.userName) }
    var rules by remember { mutableStateOf(app.ocmobile.data.Memory.userRules()) }
    var saved by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            val side = minOf(bmp.width, bmp.height)
            val sq = android.graphics.Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            val out = android.graphics.Bitmap.createScaledBitmap(sq, 512.coerceAtMost(side), 512.coerceAtMost(side), true)
            val f = File(ctx.filesDir, "avatar-${System.currentTimeMillis()}.jpg")
            f.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
            prefs.avatarPath.takeIf { it.isNotBlank() }?.let { File(it).delete() }
            prefs.avatarPath = f.path
        }
    }
    Column(Modifier.fillMaxSize().screenBackdrop("MoreScreens4")) {
        TopBar("Profile", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(112.dp) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(if (prefs.avatarPath.isBlank()) "Add photo" else "Change photo", { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                if (prefs.avatarPath.isNotBlank()) SmallButton("Remove", { File(prefs.avatarPath).delete(); prefs.avatarPath = "" })
            }
            Column(Modifier.fillMaxWidth().padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt("What should we call you?", size = 17.sp, modifier = Modifier.padding(start = 4.dp))
                OcTextField(name, { name = it })
                Pill("Update profile", { prefs.userName = name.trim() }, enabled = name.trim() != prefs.userName, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Txt("What personal preferences should OpenCode consider in responses?", size = 19.sp, modifier = Modifier.padding(start = 4.dp))
                Txt("Saved as global AGENTS.md, applies to every project.", size = 14.sp, color = c.textDim, modifier = Modifier.padding(start = 4.dp))
                OcTextField(rules, { rules = it; saved = false }, singleLine = false, minLines = 6, placeholder = "Reply in Russian. Prefer small diffs. Ask before big refactors.")
                Pill(if (saved) "Saved" else "Save preferences", {
                    runCatching { app.ocmobile.data.Memory.saveUserRules(rules) }.onSuccess { saved = true }
                }, enabled = !saved, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

// ---------- About ----------

/** The project's own places on the web. */
object Links {
    const val ALMOST = "https://almost-apps.vercel.app/en"
    const val SITE = "$ALMOST/download/eliane"
    const val TELEGRAM = "https://t.me/almost_offi"
}

@Composable
fun AboutScreen(nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    fun open(u: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    Column(Modifier.fillMaxSize().screenBackdrop("MoreScreens5")) {
        TopBar("About", left = { IconBtn(Ic.Back, { nav.pop() }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            // who made it and where to follow it; a row without a link yet stays hidden
            SettingsGroup {
                SettingsRow("Eliane on the web", subtitle = "almost-apps.vercel.app", icon = Ic.Globe, onClick = { open(Links.SITE) })
                SettingsRow("Made by almost", subtitle = "Other apps from the same hands", icon = Ic.Cloud, onClick = { open(Links.ALMOST) })
                if (Links.TELEGRAM.isNotBlank()) SettingsRow("Telegram channel", subtitle = "almost_offi: news and test builds", icon = Ic.Chat, onClick = { open(Links.TELEGRAM) })
            }
            Spacer(Modifier.height(16.dp))
            SettingsGroup {
                SettingsRow("Eliane", subtitle = "v${BuildConfig.VERSION_NAME}", icon = Ic.Info)
                SettingsRow("What's new", subtitle = "What the newest version brought", icon = Ic.Sparkle, onClick = { app.ocmobile.ui.components.WhatsNewUi.open = true })
                SettingsRow("Eliane", subtitle = Graph.prefs.petCount.let { "Petted $it ${if (it == "1") "time" else "times"}" }, icon = Ic.Cloud, chevron = true, onClick = { nav.push(app.ocmobile.ui.Route.MascotSettings) })
                SettingsRow("Source on GitHub", subtitle = "Delfino-Odilio/eliane-mobile", icon = Ic.GitHub, onClick = { open("https://github.com/Delfino-Odilio/eliane-mobile") })
                SettingsRow("OpenCode (in container)", subtitle = Graph.prefs.opencodeVersion.ifBlank { "not installed" }, icon = Ic.Terminal)
                SettingsRow("OpenCode documentation", icon = Ic.External, onClick = { open("https://opencode.ai/docs") })
                SettingsRow("OpenCode Go console", icon = Ic.External, onClick = { open("https://opencode.ai/console") })
            }
            Txt(
                "Unofficial client. Bundles proot and libtalloc from the Termux packages (GPL-2.0 / LGPL-3.0) and downloads Ubuntu Base 24.04 and OpenCode (MIT) on first run.",
                size = 13.sp, color = c.textDim, modifier = Modifier.padding(20.dp), lineHeight = 19.sp,
            )
        }
    }
}

/** "310 MB", "1.2 GB". */
private fun mbs(n: Long) = if (n >= 1_000_000_000) String.format(java.util.Locale.getDefault(), "%.1f GB", n / 1e9) else "${n / 1_000_000} MB"
