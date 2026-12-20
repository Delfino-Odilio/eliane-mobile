package app.ocmobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.data.Git
import app.ocmobile.ui.components.OcSheet
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.Spinner
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Oc
import kotlinx.coroutines.launch

/** Git for the chat's folder: branch, changed files, commit, pull, push, the last commits. */
@Composable
fun GitSheet(dir: String, onDismiss: () -> Unit) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf<Git.Status?>(null) }
    var log by remember { mutableStateOf(emptyList<String>()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var output by remember { mutableStateOf("") }
    suspend fun load() { st = Git.status(dir); log = Git.log(dir); if (message.isBlank()) message = st?.let { Git.suggest(it) }.orEmpty() }
    LaunchedEffect(dir) { load() }
    fun act(name: String, block: suspend () -> Pair<Int, String>) {
        busy = name
        scope.launch { val (_, out) = block(); output = out.trim().takeLast(1500); load(); busy = null }
    }
    OcSheet(onDismiss, "Git", skipHalf = false) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp).heightIn(max = 660.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val s = st
            Txt(dir, size = 13.sp, color = c.textDim, family = Oc.mono, raw = true)
            when {
                s == null -> Spinner(24.dp)
                !s.repo -> {
                    Txt(s.error ?: "This folder isn't a git repository yet.", size = 15.sp, color = c.textDim)
                    if (s.error == null) Pill("Start a repository here", { act("init") { Git.init(dir) } }, modifier = Modifier.fillMaxWidth())
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(s.branch, size = 17.sp, raw = true)
                        Spacer(Modifier.width(10.dp))
                        Txt(listOfNotNull(if (s.ahead > 0) app.ocmobile.data.I18n.t("${s.ahead} to push") else null, if (s.behind > 0) app.ocmobile.data.I18n.t("${s.behind} to pull") else null).joinToString(", ").ifBlank { app.ocmobile.data.I18n.t("up to date") }, size = 14.sp, color = c.textDim, raw = true)
                    }
                    if (s.files.isEmpty()) Txt("No changes", size = 15.sp, color = c.textDim)
                    s.files.take(40).forEach { (f, kind) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(kind, size = 12.sp, color = when (kind) { "new", "added" -> c.ok; "deleted" -> c.danger; else -> c.textDim }, modifier = Modifier.width(64.dp))
                            Txt(f, size = 14.sp, maxLines = 1, family = Oc.mono, raw = true)
                        }
                    }
                    if (s.files.size > 40) Txt("and ${s.files.size - 40} more", size = 13.sp, color = c.textDim)
                    if (s.files.isNotEmpty()) {
                        OcTextField(message, { message = it }, placeholder = "What changed")
                        Pill(if (busy == "commit") "Committing…" else "Commit all", { act("commit") { Git.commitAll(dir, message.trim()) }; message = "" }, enabled = busy == null && message.isNotBlank(), modifier = Modifier.fillMaxWidth())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton(if (busy == "pull") "Pulling…" else "Pull", { if (busy == null) act("pull") { Git.pull(dir) } })
                        SmallButton(if (busy == "push") "Pushing…" else "Push", { if (busy == null) act("push") { Git.push(dir) } }, filled = s.ahead > 0)
                        SmallButton("Refresh", { scope.launch { load() } })
                    }
                    if (output.isNotBlank()) Txt(output, size = 12.sp, color = c.textDim, family = Oc.mono, raw = true)
                    if (log.isNotEmpty()) {
                        Txt("Last commits", size = 14.sp, color = c.textDim, modifier = Modifier.padding(top = 6.dp))
                        log.forEach { Txt(it, size = 13.sp, maxLines = 1, family = Oc.mono, raw = true) }
                    }
                }
            }
        }
    }
}
