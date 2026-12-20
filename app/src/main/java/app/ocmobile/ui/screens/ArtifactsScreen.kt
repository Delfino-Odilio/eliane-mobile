package app.ocmobile.ui.screens

import androidx.compose.animation.core.tween
import app.ocmobile.ui.theme.Mo

import app.ocmobile.ui.theme.screenBackdrop
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.api.long
import app.ocmobile.api.obj
import app.ocmobile.api.str
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.CodeBlock
import app.ocmobile.ui.components.DiffView
import app.ocmobile.ui.components.EmptyState
import app.ocmobile.ui.components.Ico
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcSheet
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.components.tap
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/** A file the agent created or changed in one of the sessions. */
private data class Artifact(
    val file: String, val sessionTitle: String, val updated: Long, val adds: Long, val dels: Long, val content: String?, val patch: String?,
    /** Where it lives on the server's computer (absolute), its chat and that chat's folder. */
    val path: String = file, val sessionId: String? = null, val dir: String? = null,
)

/** Pages and pictures run like in Claude; everything else opens as code. */
private val RUNNABLE = setOf("html", "htm", "svg")
private fun Artifact.runnable() = file.substringAfterLast('.', "").lowercase() in RUNNABLE

private val WRITES = setOf("edit", "write", "apply_patch", "patch", "multiedit")

/** Files the agent wrote or edited in a session, from its finished tool calls; the newest call per file wins. */
private fun fromTools(s: app.ocmobile.api.Session, msgs: List<app.ocmobile.api.MessageWithParts>): List<Artifact> {
    val out = LinkedHashMap<String, Artifact>()
    for (m in msgs) for (p in m.parts) {
        if (p.type != "tool" || p.raw.str("tool") !in WRITES) continue
        val st = p.raw.obj("state") ?: continue
        if (st.str("status") != "completed") continue
        val input = st.obj("input")
        val path = input?.str("filePath") ?: continue
        val content = if (p.raw.str("tool") == "write") input.str("content") else null
        val at = st.obj("time")?.long("end") ?: s.time.updated
        out.remove(path)
        out[path] = Artifact(path, s.displayTitle, at, 0, 0, content, st.obj("metadata")?.str("diff"), path = path, sessionId = s.id, dir = s.directory)
    }
    return out.values.toList()
}

/** The Artifacts tab: files from recent sessions (each session's diff, or the agent's write and edit calls). */
@Composable
fun ArtifactsScreen(nav: Nav, onMenu: () -> Unit) {
    val c = Oc.c
    val sessions by Graph.chats.sessions.collectAsState()
    var items by remember { mutableStateOf<List<Artifact>?>(null) }
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<Artifact?>(null) }

    // reloads when a session changes too (the newest update time), not only when one is added
    LaunchedEffect(sessions.size, sessions.maxOfOrNull { it.time.updated }, Graph.devices.activeId.collectAsState().value) {
        // while a reply streams the update time changes often: wait for a pause before reloading
        if (items != null) kotlinx.coroutines.delay(1500)
        val recent = sessions.sortedByDescending { it.time.updated }.take(14)
        items = coroutineScope {
            recent.map { s ->
                async {
                    // the session diff needs git: plain chats (/root/chats) have none, so their files come from
                    // the agent's own write and edit calls instead (#18)
                    val diff = if ((s.summary?.long("files") ?: 0L) > 0) runCatching { Graph.api.diff(s.id, s.directory) }.getOrNull().orEmpty().mapNotNull { it as? JsonObject }.map { f ->
                        (f.str("file") ?: "?").let { file ->
                            Artifact(file, s.displayTitle, s.time.updated, f.long("additions") ?: 0, f.long("deletions") ?: 0, f.str("after"), f.str("patch"),
                                path = if (file.startsWith("/")) file else (s.directory?.trimEnd('/') ?: "") + "/" + file, sessionId = s.id, dir = s.directory)
                        }
                    } else emptyList()
                    diff.ifEmpty { runCatching { fromTools(s, Graph.api.messages(s.id, s.directory, 300)) }.getOrDefault(emptyList()) }
                }
            }.awaitAll().flatten().sortedByDescending { it.updated }
        }
    }
    val list = items?.filter { query.isBlank() || it.file.contains(query, true) || it.sessionTitle.contains(query, true) }

    Column(Modifier.fillMaxSize().screenBackdrop("ArtifactsScreen1")) {
        TopBar("Artifacts", left = { app.ocmobile.ui.components.MenuBtn(onMenu) })
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(Oc.round(30.dp)).border(1.5.dp, c.border, Oc.round(30.dp)).padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ico(Ic.Search, tint = c.textDim, size = 26.dp); Spacer(Modifier.width(16.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Txt("Search artifacts", size = 19.sp, color = c.textDim)
                BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = c.text, fontSize = 19.sp), cursorBrush = SolidColor(c.text), modifier = Modifier.fillMaxWidth())
            }
        }
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(32.dp) }
            list.isEmpty() -> EmptyState(Ic.Puzzle, "No artifacts yet", "Files that OpenCode creates in your sessions will show up here.", Modifier.padding(top = 80.dp))
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(list, key = { it.file + it.sessionTitle }) { a -> Box(Modifier.animateItem(fadeInSpec = tween(Mo.SMALL, easing = Mo.Out), placementSpec = tween(Mo.MEDIUM, easing = Mo.Out), fadeOutSpec = tween(Mo.TAP, easing = Mo.Out))) {
                    Row(
                        Modifier.fillMaxWidth().clip(Oc.round(30.dp)).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .22f)).border(1.dp, c.border.copy(alpha = .6f), Oc.round(30.dp))
                            .tap(scale = 0.985f) { open = a }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(width = 126.dp, height = 84.dp).clip(Oc.round(18.dp)).background(c.surface), contentAlignment = Alignment.Center) {
                            Txt(a.file.substringAfterLast('.', "").uppercase().take(5).ifBlank { "FILE" }, size = 20.sp, color = c.textDim)
                        }
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(a.file.substringAfterLast('/'), size = 20.sp, maxLines = 1)
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Ico(Ic.Code, tint = c.textDim, size = 18.dp); Spacer(Modifier.width(8.dp))
                                Txt(a.sessionTitle, size = 16.sp, color = c.textDim, maxLines = 1)
                            }
                            Spacer(Modifier.height(4.dp))
                            Txt(if (a.adds + a.dels > 0) "Edited ${ago(a.updated)}, +${a.adds} −${a.dels}" else "Edited ${ago(a.updated)}", size = 15.sp, color = c.textDim, maxLines = 1)
                        }
                    }
                }}
            }
        }
    }
    open?.let { a -> ArtifactSheet(a, nav) { open = null } }
}

/**
 * An artifact, like in Claude (#20): a page or a picture runs right away, the code is one tap away in ⋮,
 * along with full screen, the browser, Share and Downloads. Other files open as code.
 */
@Composable
private fun ArtifactSheet(a: Artifact, nav: Nav, onDismiss: () -> Unit) {
    val c = Oc.c
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val clip = LocalClipboardManager.current
    val local = !Graph.devices.isRemote
    var text by remember(a) { mutableStateOf(a.content) }
    LaunchedEffect(a) {
        if (text == null) text = runCatching {
            if (local) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Graph.paths.host(a.path).takeIf { it.isFile && it.length() < 2_000_000 }?.readText() }
            else Graph.api.fileContent(a.path, a.dir)?.str("content")
        }.getOrNull()
    }
    // runs from the phone's own preview server when the file is here, so its pictures and scripts load too
    val url = if (local) app.ocmobile.data.PhoneBridge.previewUrl(a.path) else null
    var code by remember(a) { mutableStateOf(!a.runnable()) }
    var menu by remember { mutableStateOf(false) }
    val name = a.file.substringAfterLast('/')
    OcSheet(onDismiss, name, skipHalf = true) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(a.file, Modifier.weight(1f), size = 14.sp, color = c.textDim, maxLines = 1, raw = true)
                IconBtn(Ic.More, { menu = true }, size = 40.dp, iconSize = 20.dp)
            }
            if (!code && a.runnable() && (url != null || text != null)) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { cx ->
                        android.webkit.WebView(cx).apply {
                            @android.annotation.SuppressLint("SetJavaScriptEnabled")
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            setBackgroundColor(android.graphics.Color.WHITE)
                            if (url != null) loadUrl(url) else loadDataWithBaseURL(null, text!!, if (a.file.endsWith(".svg", true)) "image/svg+xml" else "text/html", "utf-8", null)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(520.dp).clip(Oc.round(16.dp)).border(1.dp, c.border, Oc.round(16.dp)),
                    onRelease = { it.destroy() },
                )
            } else Column(Modifier.verticalScroll(rememberScrollState())) {
                val t = text
                if (t != null) CodeBlock(t, a.file.substringAfterLast('.', ""))
                else a.patch?.let { DiffView(it) } ?: Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { Spinner(24.dp) }
            }
        }
    }
    if (menu) app.ocmobile.ui.components.FloatMenu({ menu = false }, listOfNotNull(
        if (a.runnable()) app.ocmobile.ui.components.FloatItem(if (code) "Run" else "View code", if (code) Ic.Play else Ic.Code) { code = !code } else null,
        if (a.runnable() && url != null) app.ocmobile.ui.components.FloatItem("Open full screen", Ic.Expand) { onDismiss(); nav.push(app.ocmobile.ui.Route.Preview(url, a.sessionId)) } else null,
        if (a.runnable() && url != null) app.ocmobile.ui.components.FloatItem("Open in browser", Ic.External) {
            runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        } else null,
        text?.let { t -> app.ocmobile.ui.components.FloatItem("Copy", Ic.Copy) { clip.setText(AnnotatedString(t)); app.ocmobile.ui.components.copiedNote() } },
        text?.let { t -> app.ocmobile.ui.components.FloatItem("Share", Ic.Share) {
            runCatching { ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, t), name).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        } },
        text?.let { t -> app.ocmobile.ui.components.FloatItem("Save to Downloads", Ic.Download) {
            val ok = runCatching { saveToDownloads(ctx, name, t) }.isSuccess
            Graph.chats.toasts.tryEmit(if (ok) "Saved to Downloads" else "Couldn't save the file")
        } },
    ))
}

private fun saveToDownloads(ctx: android.content.Context, name: String, text: String) {
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        val v = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/eliane") // i18n-ignore
        }
        val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("no file")
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
    } else {
        @Suppress("DEPRECATION")
        val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "eliane").apply { mkdirs() }
        java.io.File(dir, name).writeText(text)
    }
}
