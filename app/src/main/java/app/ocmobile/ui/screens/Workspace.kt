package app.ocmobile.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.Attachments
import app.ocmobile.runtime.SpaceMap
import app.ocmobile.runtime.Storage
import app.ocmobile.ui.Nav
import app.ocmobile.ui.Route
import app.ocmobile.ui.components.FileView
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.Skeleton
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.ViewSrc
import app.ocmobile.ui.components.riseIn
import app.ocmobile.ui.theme.screenBackdrop
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Mo
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Where the space went, like the storage page of a phone: one number, a bar split by what takes it, then each
 * part with a Clear button when it can go without losing what you'd miss, and your biggest folders. People
 * had Eliane at 10 to 20 GB without knowing why; the old dialog only showed three lumps.
 */
@Composable
fun StorageScreen(nav: Nav) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    var map by remember { mutableStateOf<SpaceMap?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<app.ocmobile.runtime.SpacePart?>(null) }
    fun count() = scope.launch { map = withContext(Dispatchers.IO) { Storage.map(Graph.runtime.paths) } }
    LaunchedEffect(Unit) { count() }
    fun clear(key: String) = scope.launch {
        busy = key
        runCatching {
            if (key == "undo") Graph.runtime.clearUndoHistory()
            else withContext(Dispatchers.IO) { Storage.clear(Graph.runtime.paths, key) }
            if (key == "build") Graph.prefs.ocPrevVersion = ""
        }
        val before = map?.total ?: 0
        map = withContext(Dispatchers.IO) { Storage.map(Graph.runtime.paths) }
        busy = null
        val gain = before - (map?.total ?: before)
        if (gain > 0) Graph.chats.toasts.tryEmit(app.ocmobile.data.I18n.t("Freed") + " " + size(gain))
    }

    Column(Modifier.fillMaxSize().screenBackdrop("Storage")) {
        TopBar("Storage", left = { IconBtn(Ic.Back, { nav.pop() }) })
        val m = map
        if (m == null) {
            Counting()
            return@Column
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            Column(Modifier.padding(horizontal = 24.dp).riseIn(0)) {
                Txt(size(m.total), size = 40.sp, weight = FontWeight.SemiBold, raw = true)
                Txt(if (m.freeable > 50_000_000) app.ocmobile.data.I18n.t("can be freed") + ": " + size(m.freeable) else "Nothing big to clear", size = 15.sp, color = c.textDim, raw = m.freeable > 50_000_000)
                Spacer(Modifier.height(18.dp))
                SpaceBar(m)
            }
            Spacer(Modifier.height(20.dp))
            SettingsGroup(Modifier.riseIn(1)) {
                m.parts.forEachIndexed { i, p ->
                    Row(
                        Modifier.fillMaxWidth().background(c.surface).padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(c.text.copy(alpha = shade(i))))
                        Spacer(Modifier.width(14.dp))
                        // the name gets the whole width (it was cut to "Прикреплённые ф…" next to its size);
                        // the size stands on the right, over the Clear button
                        Column(Modifier.weight(1f)) {
                            Txt(p.title, size = 17.sp, maxLines = 2, lineHeight = 22.sp)
                            Txt(p.note, size = 13.sp, color = c.textDim, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Txt(size(p.bytes), size = 15.sp, color = c.textDim, raw = true, maxLines = 1)
                            if (p.clearable && p.bytes > 1_000_000) {
                                Spacer(Modifier.height(8.dp))
                                SmallButton(if (busy == p.key) "Clearing…" else "Clear", { if (busy == null) ask = p })
                            }
                        }
                    }
                }
            }
            if (m.folders.isNotEmpty()) {
                SectionLabel("Biggest folders")
                SettingsGroup(Modifier.riseIn(2)) {
                    m.folders.forEach { (path, n) ->
                        SettingsRow(path.removePrefix("/root/"), subtitle = size(n), icon = Ic.Folder, onClick = { nav.push(Route.Files(path)) })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            SettingsGroup(Modifier.riseIn(3)) {
                SettingsRow("Browse files", subtitle = "Everything in the local Ubuntu", icon = Ic.Folder, onClick = { nav.push(Route.Files("/root")) })
                SettingsRow("Keep undo history", subtitle = "Off saves the most space on big projects", icon = Ic.Undo, trailing = {
                    var on by remember { mutableStateOf(Graph.prefs.undoHistory) }
                    app.ocmobile.ui.components.OcSwitch(on) { v ->
                        on = v; Graph.prefs.undoHistory = v
                        scope.launch { runCatching { Graph.api.patchGlobalConfig(kotlinx.serialization.json.buildJsonObject { put("snapshot", kotlinx.serialization.json.JsonPrimitive(v)) }) } }
                    }
                })
            }
            Txt(
                "Temp files older than three days and saved tool output older than a week go by themselves when the server starts.",
                Modifier.padding(horizontal = 24.dp, vertical = 14.dp), size = 13.sp, color = c.textDim, lineHeight = 19.sp,
            )
        }
    }
    ask?.let { p ->
        OcDialog(app.ocmobile.data.I18n.t("Clear") + " " + app.ocmobile.data.I18n.t(p.title) + "?", { ask = null }, "Clear " + size(p.bytes), {
            ask = null; clear(p.key)
        }, danger = p.key == "undo" || p.key == "uploads") {
            Txt(p.note, size = 15.sp, color = c.textDim, lineHeight = 21.sp)
        }
    }
}

/**
 * While the phone is measured: the number of files looked at so far, rolling up digit by digit like an old
 * counter, so the wait shows that something is happening and how much there is.
 */
@Composable
private fun Counting() {
    val c = Oc.c
    val start = remember { app.ocmobile.runtime.Storage.seen }
    var n by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { n = app.ocmobile.runtime.Storage.seen - start; kotlinx.coroutines.delay(90) } }
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row {
            "%,d".format(n).replace(',', ' ').forEachIndexed { i, ch ->
                // each digit rolls on its own: the last ones spin, the first ones move now and then
                androidx.compose.animation.AnimatedContent(ch, label = "digit$i", transitionSpec = {
                    (androidx.compose.animation.slideInVertically(tween(Mo.SMALL, easing = Mo.Out)) { it / 2 } + androidx.compose.animation.fadeIn(tween(Mo.TAP))) togetherWith
                        (androidx.compose.animation.slideOutVertically(tween(Mo.SMALL, easing = Mo.Out)) { -it / 2 } + androidx.compose.animation.fadeOut(tween(Mo.TAP)))
                }) { d -> Txt(d.toString(), size = 40.sp, weight = FontWeight.SemiBold, family = Oc.mono, raw = true) }
            }
        }
        Txt("files looked through", size = 15.sp, color = c.textDim)
        Spacer(Modifier.height(18.dp))
        // the bar runs as a short ink stroke going back and forth until the real one takes its place
        val run = androidx.compose.animation.core.rememberInfiniteTransition(label = "count")
        val x by run.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(1100, easing = Mo.Out), androidx.compose.animation.core.RepeatMode.Reverse), label = "x")
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(c.surface)) {
            val w = maxWidth * 0.28f
            Box(Modifier.offset(x = (maxWidth - w) * x).width(w).fillMaxHeight().clip(CircleShape).background(c.text.copy(alpha = 0.5f)))
        }
    }
}

/** 3,4 GB rather than 3460 MB: these are big numbers. */
private fun size(b: Long) = if (b >= 1_000_000_000) "%.1f GB".format(b / 1e9) else Attachments.human(b)

/** Monochrome steps for the parts: the biggest is the darkest ink, the rest fade, no colors. */
private fun shade(i: Int) = (1f - i * 0.14f).coerceAtLeast(0.18f)

@Composable
private fun SpaceBar(m: SpaceMap) {
    val c = Oc.c
    val grow by animateFloatAsState(1f, tween(Mo.MEDIUM, easing = Mo.Out), label = "bar")
    Row(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(c.surface), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        m.parts.forEachIndexed { i, p ->
            val w = (p.bytes.toFloat() / m.total.coerceAtLeast(1)).coerceAtLeast(0.004f) * grow
            Box(Modifier.weight(w).height(12.dp).background(c.text.copy(alpha = shade(i))))
        }
    }
}

/** The card after an update or once a week when Eliane takes more than 3 GB: the top parts and a way in. */
@Composable
fun StorageOffer(nav: Nav) {
    val c = Oc.c
    LaunchedEffect(Unit) { runCatching { app.ocmobile.runtime.StorageCheck.maybe() } }
    val found by app.ocmobile.runtime.StorageCheck.offer.collectAsState()
    // after the What's new page, never on top of it
    if (Graph.prefs.seenVersion != app.ocmobile.data.Updater.current) return
    val first = found ?: return
    val scope = rememberCoroutineScope()
    var map by remember(first) { mutableStateOf(first) }
    var busy by remember { mutableStateOf<String?>(null) }
    val done = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    fun close() { app.ocmobile.runtime.StorageCheck.offer.value = null }
    // a tap per part, right here: no second screen and no second question (files sent into chats stay, old
    // chats would lose them)
    fun clear(key: String) = scope.launch {
        busy = key
        runCatching {
            if (key == "undo") Graph.runtime.clearUndoHistory()
            else withContext(Dispatchers.IO) { Storage.clear(Graph.runtime.paths, key) }
            if (key == "build") Graph.prefs.ocPrevVersion = ""
        }
        map = withContext(Dispatchers.IO) { Storage.map(Graph.runtime.paths) }
        done += key; busy = null
    }
    val parts = (first.parts.filter { it.clearable && it.key != "uploads" && it.bytes > 20_000_000 }).map { it.key }
    OcDialog(app.ocmobile.data.I18n.t("Eliane takes") + " " + size(map.total), { close() }, "Done", { close() }, dismissText = "Not now") {
        Column {
            if (parts.isEmpty()) Txt("Nothing here can go without losing what you'd miss.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
            parts.forEach { key ->
                val p = map.parts.firstOrNull { it.key == key } ?: first.parts.first { it.key == key }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(p.title, size = 16.sp, maxLines = 2, lineHeight = 21.sp)
                        Txt(if (key in done) app.ocmobile.data.I18n.t("Cleared") else size(p.bytes), size = 14.sp, color = c.textDim, raw = true)
                    }
                    Spacer(Modifier.width(12.dp))
                    when {
                        key in done -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Ico(Ic.Check, tint = c.text, size = 20.dp) }
                        busy == key -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = c.text, strokeWidth = 2.dp)
                        }
                        else -> SmallButton("Clear", { if (busy == null) clear(key) })
                    }
                }
            }
            Txt(
                "Chats and projects stay.", Modifier.padding(top = 8.dp), size = 14.sp, color = c.textDim,
            )
            Txt("Open storage", Modifier.padding(top = 10.dp).clickable { close(); nav.push(Route.Storage) }, size = 15.sp, weight = androidx.compose.ui.text.font.FontWeight.Medium)
        }
    }
}

/**
 * The local Ubuntu's files, asked for by people who wanted to see what the agent made: folders first, a tap opens
 * a file in the app's viewer, the ⋯ of a row shares or deletes it. Back goes up a folder.
 */
@Composable
fun FilesScreen(start: String, nav: Nav) {
    val c = Oc.c
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dir by remember { mutableStateOf(start) }
    var items by remember { mutableStateOf<List<File>?>(null) }
    var menuFor by remember { mutableStateOf<File?>(null) }
    var deleting by remember { mutableStateOf<File?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(dir, reload) {
        items = withContext(Dispatchers.IO) {
            Graph.paths.host(dir).listFiles()?.sortedWith(compareBy<File>({ !it.isRealDir() }, { it.name.startsWith(".") }, { it.name.lowercase() })) ?: emptyList()
        }
    }
    fun guest(f: File) = (dir.trimEnd('/') + "/" + f.name)
    BackHandler(dir != "/" && dir != start) { dir = dir.trimEnd('/').substringBeforeLast('/').ifBlank { "/" } }

    Column(Modifier.fillMaxSize().screenBackdrop("Files")) {
        TopBar(dir.trimEnd('/').substringAfterLast('/').ifBlank { "/" }, left = { IconBtn(Ic.Back, { if (dir != "/" && dir != start) dir = dir.trimEnd('/').substringBeforeLast('/').ifBlank { "/" } else nav.pop() }) })
        Txt(dir, Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp), size = 13.sp, color = c.textDim, family = Oc.mono, maxLines = 1, raw = true)
        val list = items
        if (list == null) { Skeleton(Modifier.padding(24.dp), lines = 6, height = 18.dp); return@Column }
        if (list.isEmpty()) Txt("This folder is empty", Modifier.padding(24.dp), size = 15.sp, color = c.textDim)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
            itemsIndexed(list, key = { _, f -> dir + f.name }) { i, f ->
                val folder = f.isRealDir()
                Row(
                    Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(Oc.round(14.dp)).riseIn(i)
                        .tap(scale = 1f, onLongClick = { menuFor = f }) {
                            if (folder) dir = guest(f) else if (f.isFile) FileView.open(ViewSrc.Local(f))
                        }
                        .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Ico(if (folder) Ic.Folder else Ic.File, tint = if (f.name.startsWith(".")) c.textDim else c.text, size = 22.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Txt(f.name, size = 16.sp, maxLines = 1, raw = true, color = if (f.name.startsWith(".")) c.textDim else c.text)
                        Txt(if (folder) "${f.list()?.size ?: 0} " + app.ocmobile.data.I18n.t("items") else if (java.nio.file.Files.isSymbolicLink(f.toPath())) "link" else size(f.length()), size = 13.sp, color = c.textDim, raw = true)
                    }
                    IconBtn(Ic.More, { menuFor = f }, tint = c.textDim, iconSize = 20.dp)
                }
            }
        }
    }
    menuFor?.let { f ->
        OcDialog(f.name, { menuFor = null }, "Close", null, dismissText = "Close") {
            Column {
                if (f.isFile && !java.nio.file.Files.isSymbolicLink(f.toPath())) SettingsRow("Share", icon = Ic.Share, onClick = {
                    menuFor = null
                    // FileProvider no longer exposes rootfs/: copy only this chosen
                    // regular file to cache/share and grant access to that copy.
                    scope.launch {
                        runCatching {
                            val copy = withContext(Dispatchers.IO) {
                                val shareRoot = java.io.File(ctx.cacheDir, "share").apply { mkdirs() }
                                shareRoot.listFiles()?.forEach { old ->
                                    if (System.currentTimeMillis() - old.lastModified() > 24 * 60 * 60_000L) {
                                        if (old.isDirectory) old.deleteRecursively() else old.delete()
                                    }
                                }
                                val dir = java.io.File(shareRoot, System.currentTimeMillis().toString()).apply { mkdirs() }
                                val safeName = f.name.replace('/', '_').ifBlank { "file" }
                                java.io.File(dir, safeName).also { dest ->
                                    f.inputStream().buffered().use { input ->
                                        dest.outputStream().buffered().use { output -> input.copyTo(output) }
                                    }
                                }
                            }
                            val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", copy)
                            ctx.startActivity(android.content.Intent.createChooser(
                                android.content.Intent(android.content.Intent.ACTION_SEND).setType("*/*").putExtra(android.content.Intent.EXTRA_STREAM, u).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), null,
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.onFailure { Graph.chats.toasts.tryEmit("Couldn't share it") }
                    }
                })
                SettingsRow("Copy path", icon = Ic.Copy, onClick = {
                    menuFor = null
                    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("path", guest(f)))
                })
                SettingsRow("Delete", icon = Ic.Trash, titleColor = c.danger, onClick = { menuFor = null; deleting = f })
            }
        }
    }
    deleting?.let { f ->
        OcDialog(app.ocmobile.data.I18n.t("Delete") + " " + f.name + "?", { deleting = null }, "Delete", {
            deleting = null
            scope.launch { withContext(Dispatchers.IO) { Storage.deleteTree(f) }; reload++ }
        }, danger = true) {
            Txt("It goes for good, it isn't moved to a bin.", size = 15.sp, color = c.textDim, lineHeight = 21.sp)
        }
    }
}

/** A folder to walk into: links inside the rootfs point at Ubuntu paths, which on the phone lead elsewhere. */
private fun File.isRealDir() = isDirectory && !java.nio.file.Files.isSymbolicLink(toPath())

/**
 * A plain terminal into the local Ubuntu, asked for by people: type a command, see its output, cd sticks.
 * Each command runs on its own (bash -lc); interactive programs (vim, top) don't work here.
 */
@Composable
fun TerminalScreen(nav: Nav) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    val lines = remember { mutableStateListOf<String>() }
    var cwd by remember { mutableStateOf("/root") }
    var input by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val history = remember { mutableStateListOf<String>() }
    val list = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.lastIndex) }
    val marker = "\u0001cwd:"
    fun run() {
        val cmd = input.trim()
        if (cmd.isEmpty() || job != null) return
        if (cmd == "clear") { lines.clear(); input = ""; return }
        history.add(cmd); input = ""
        lines.add("$cwd $ $cmd")
        job = scope.launch {
            val code = runCatching {
                Graph.runtime.runGuest(listOf("/bin/bash", "-lc", "$cmd\nrc=\$?; echo; echo \"$marker\$PWD\"; exit \$rc"), cwd = cwd, timeoutSec = 3600, log = false) { l ->
                    scope.launch(Dispatchers.Main) {
                        if (l.startsWith(marker)) cwd = l.removePrefix(marker).ifBlank { cwd }
                        else if (lines.size < 4000) lines.add(l) else { lines.removeAt(0); lines.add(l) }
                    }
                }
            }.getOrElse { -1 }
            withContext(Dispatchers.Main) {
                if (lines.lastOrNull() == "") lines.removeAt(lines.lastIndex)
                if (code != 0) lines.add(app.ocmobile.data.I18n.t("exit code") + " $code")
                job = null
            }
        }
    }
    Column(Modifier.fillMaxSize().screenBackdrop("Terminal").imePadding()) {
        TopBar("Terminal", left = { IconBtn(Ic.Back, { nav.pop() }) }, right = {
            if (job != null) IconBtn(Ic.Stop, { job?.cancel(); job = null; lines.add("^C") })
        })
        if (Graph.devices.isRemote || !Graph.paths.localSupported) {
            Txt("The terminal works with the local server on this phone.", Modifier.padding(24.dp), size = 15.sp, color = c.textDim)
            return@Column
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), state = list) {
            if (lines.isEmpty()) item {
                Txt("Ubuntu on this phone. Type a command below: ls, git status, python3 script.py", Modifier.padding(vertical = 8.dp), size = 14.sp, color = c.textDim, lineHeight = 20.sp)
            }
            items(lines.size) { i ->
                val l = lines[i]
                val cmd = l.contains(" $ ") && l.startsWith("/")
                Txt(l, size = 13.sp, family = Oc.mono, raw = true, color = if (cmd) c.text else c.textDim, weight = if (cmd) FontWeight.Medium else null, lineHeight = 18.sp,
                    modifier = Modifier.padding(top = if (cmd && i > 0) 10.dp else 0.dp))
            }
        }
        Row(
            Modifier.navigationBarsPadding().padding(12.dp).fillMaxWidth().clip(Oc.round(22.dp)).background(c.surface).padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt("$", size = 15.sp, family = Oc.mono, color = c.textDim, raw = true)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                input, { input = it }, Modifier.weight(1f).padding(vertical = 14.dp), singleLine = true,
                textStyle = TextStyle(color = c.text, fontSize = 15.sp, fontFamily = Oc.mono), cursorBrush = SolidColor(c.text),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onGo = { run() }),
            )
            if (history.isNotEmpty() && input.isEmpty()) IconBtn(Ic.Undo, { input = history.last() }, tint = c.textDim, iconSize = 18.dp, contentDescription = app.ocmobile.data.I18n.t("Last command"))
            IconBtn(Ic.ArrowUp, { run() }, tint = if (input.isBlank() || job != null) c.textDim else c.text, iconSize = 20.dp)
        }
    }
}
