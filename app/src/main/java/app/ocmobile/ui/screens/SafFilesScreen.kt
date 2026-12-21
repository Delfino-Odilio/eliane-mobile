package app.ocmobile.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ocmobile.Graph
import app.ocmobile.data.SafFiles
import app.ocmobile.ui.Nav
import app.ocmobile.ui.components.IconBtn
import app.ocmobile.ui.components.OcDialog
import app.ocmobile.ui.components.OcTextField
import app.ocmobile.ui.components.Pill
import app.ocmobile.ui.components.SectionLabel
import app.ocmobile.ui.components.SettingsGroup
import app.ocmobile.ui.components.SettingsRow
import app.ocmobile.ui.components.SmallButton
import app.ocmobile.ui.components.TopBar
import app.ocmobile.ui.components.Txt
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import app.ocmobile.ui.theme.screenBackdrop
import kotlinx.coroutines.launch

/**
 * Arquivos autorizados (SAF): o usuário escolhe UMA pasta no seletor do Android e só
 * ela fica visível — para esta tela e para as ferramentas da IA local. Excluir,
 * sobrescrever, mover e renomear sempre pedem confirmação explícita aqui.
 */
@Composable
fun SafFilesScreen(nav: Nav) {
    val c = Oc.c
    val scope = rememberCoroutineScope()
    var rev by remember { mutableIntStateOf(0) }
    var path by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<SafFiles.Entry>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf<String?>(null) } // create | mkdir | actions | rename | copy | move | delete | save | revoke
    var target by remember { mutableStateOf<SafFiles.Entry?>(null) }
    var field by remember { mutableStateOf("") }
    var field2 by remember { mutableStateOf("") }
    val pending by SafFiles.pending.collectAsState()
    val authorized = remember(rev) { SafFiles.authorized() }
    val rootName = remember(rev) { if (authorized) SafFiles.rootName() else null }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            SafFiles.authorize(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            path = ""; editing = null; rev++
            message = "Pasta autorizada. Só ela fica visível para a Eliane."
        }
    }

    fun run(block: suspend () -> String) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            runCatching { block() }
                .onSuccess { message = it; rev++ }
                .onFailure { error = it.message ?: "Algo deu errado." }
            busy = false
        }
    }

    LaunchedEffect(path, rev, authorized) {
        SafFiles.loadPending()
        if (!authorized) { entries = emptyList(); return@LaunchedEffect }
        busy = true
        runCatching { SafFiles.list(path) }
            .onSuccess { entries = it }
            .onFailure { error = it.message; entries = emptyList() }
        busy = false
    }

    Column(Modifier.fillMaxSize().screenBackdrop("SafFilesScreen1")) {
        TopBar("Arquivos autorizados", left = { IconBtn(Ic.Back, { if (path.isNotBlank()) path = path.substringBeforeLast('/', "") else nav.pop() }) })
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(bottom = 32.dp),
        ) {
            Txt(
                "Você escolhe uma pasta no seletor do Android e só ela fica visível — para esta tela e para a IA local. " +
                    "Sem acesso ao resto do celular, sem segredos do app. Excluir, sobrescrever, mover e renomear pedem sua confirmação.",
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 15.sp, color = c.textDim, lineHeight = 21.sp, raw = true,
            )
            message?.let { Txt(it, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), size = 14.sp, color = c.ok, raw = true) }
            error?.let { Txt(it, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), size = 14.sp, color = c.danger, raw = true) }

            SectionLabel("Pasta autorizada")
            SettingsGroup {
                SettingsRow(
                    rootName ?: "Nenhuma pasta autorizada",
                    subtitle = if (authorized) "Toque para trocar de pasta" else "Toque para escolher no seletor do Android",
                    icon = Ic.Folder, chevron = true,
                    onClick = { picker.launch(null) },
                )
                if (authorized) SettingsRow(
                    "Revogar autorização", subtitle = "A Eliane perde o acesso na hora",
                    icon = Ic.Trash, titleColor = c.danger, onClick = { dialog = "revoke" },
                )
            }

            if (pending.isNotEmpty()) {
                SectionLabel("Aguardando sua confirmação")
                SettingsGroup {
                    pending.forEach { p ->
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                            Txt(p.describe(), size = 16.sp, raw = true)
                            Txt("Pedido pela IA local. Nada foi feito ainda.", size = 13.sp, color = c.textDim, raw = true)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                SmallButton("Confirmar", { run { SafFiles.confirmPending(p.id) } }, filled = true, danger = p.action == "delete")
                                SmallButton("Recusar", { SafFiles.dismissPending(p.id); rev++ })
                            }
                        }
                    }
                }
            }

            if (authorized && editing != null) {
                SectionLabel("Editando")
                SettingsGroup {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                        Txt(editing!!, size = 16.sp, raw = true)
                        Spacer(Modifier.height(10.dp))
                        OcTextField(editText, { editText = it }, placeholder = "Conteúdo do arquivo", singleLine = false, minLines = 8, mono = true)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SmallButton("Salvar", { dialog = "save" }, filled = true)
                            SmallButton("Fechar sem salvar", { editing = null })
                        }
                    }
                }
            } else if (authorized) {
                SectionLabel(if (path.isBlank()) (rootName ?: "Pasta") else path)
                SettingsGroup {
                    if (path.isNotBlank()) SettingsRow(".. voltar", icon = Ic.Back, onClick = { path = path.substringBeforeLast('/', "") })
                    if (entries.isEmpty()) SettingsRow(if (busy) "Carregando…" else "Pasta vazia", icon = Ic.Folder)
                    entries.forEach { e ->
                        SettingsRow(
                            e.name,
                            subtitle = if (e.isDir) "Pasta" else "${e.mime.ifBlank { "arquivo" }} · ${sizeLabel(e.size)}",
                            icon = if (e.isDir) Ic.Folder else Ic.File,
                            chevron = e.isDir,
                            onClick = {
                                if (e.isDir) path = e.relPath
                                else if (SafFiles.isTextName(e.name, e.mime)) {
                                    busy = true; error = null
                                    scope.launch {
                                        runCatching { SafFiles.readText(e.relPath) }
                                            .onSuccess { editing = e.relPath; editText = it }
                                            .onFailure { error = it.message }
                                        busy = false
                                    }
                                } else error = "Só abro arquivos de texto conhecidos aqui. \"${e.name}\" não é um deles."
                            },
                            trailing = { SmallButton("Ações", { target = e; dialog = "actions" }) },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill("Novo arquivo", { field = ""; field2 = ""; dialog = "create" }, modifier = Modifier.weight(1f), icon = Ic.FilePlus)
                    Pill("Nova pasta", { field = ""; dialog = "mkdir" }, modifier = Modifier.weight(1f), filled = false, icon = Ic.Folder)
                }
                Txt(
                    "Pela IA local: peça para listar/ler/criar na pasta autorizada, ou use /arquivos no chat. " +
                        "Editar, mover, renomear e excluir viram pedido aqui para você confirmar.",
                    Modifier.padding(20.dp), size = 13.sp, color = c.textDim, lineHeight = 19.sp, raw = true,
                )
            }

            val audit = remember(rev) { SafFiles.auditLog().take(10) }
            if (audit.isNotEmpty()) {
                SectionLabel("Registro recente")
                SettingsGroup {
                    audit.forEach { line ->
                        Txt(line, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), size = 13.sp, color = c.textDim, raw = true)
                    }
                }
            }
        }
    }

    when (dialog) {
        "revoke" -> OcDialog(
            "Revogar autorização?", { dialog = null }, confirmText = "Revogar", danger = true,
            onConfirm = { SafFiles.revoke(); path = ""; editing = null; rev++; message = "Autorização revogada." },
        ) { Txt("A Eliane perde o acesso à pasta na hora. Os arquivos continuam no seu celular.", size = 15.sp, color = c.textDim, raw = true) }

        "save" -> OcDialog(
            "Salvar sobrescrevendo?", { dialog = null }, confirmText = "Salvar",
            onConfirm = { val p = editing; if (p != null) run { SafFiles.editText(p, editText).also { editing = null } } },
        ) { Txt("O conteúdo atual de \"${editing ?: ""}\" será substituído pelo texto editado.", size = 15.sp, color = c.textDim, raw = true) }

        "create" -> OcDialog(
            "Novo arquivo de texto", { dialog = null }, confirmText = "Criar",
            onConfirm = {
                val rel = listOf(path, field.trim()).filter { it.isNotBlank() }.joinToString("/")
                run { SafFiles.createText(rel, field2) }
            },
        ) {
            Column {
                OcTextField(field, { field = it }, placeholder = "Nome (ex.: notas.txt)", mono = true)
                Spacer(Modifier.height(10.dp))
                OcTextField(field2, { field2 = it }, placeholder = "Conteúdo", singleLine = false, minLines = 4)
            }
        }

        "mkdir" -> OcDialog(
            "Nova pasta", { dialog = null }, confirmText = "Criar",
            onConfirm = {
                val rel = listOf(path, field.trim()).filter { it.isNotBlank() }.joinToString("/")
                run { SafFiles.createDir(rel) }
            },
        ) { OcTextField(field, { field = it }, placeholder = "Nome da pasta") }

        "actions" -> target?.let { e ->
            OcDialog(e.name, { dialog = null }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!e.isDir) SmallButton("Copiar para…", { field = e.relPath + "-copia"; dialog = "copy" }, modifier = Modifier.fillMaxWidth())
                    SmallButton("Mover para…", { field = e.relPath; dialog = "move" }, modifier = Modifier.fillMaxWidth())
                    SmallButton("Renomear", { field = e.name; dialog = "rename" }, modifier = Modifier.fillMaxWidth())
                    SmallButton("Excluir", { dialog = "delete" }, modifier = Modifier.fillMaxWidth(), danger = true)
                }
            }
        }

        "copy" -> target?.let { e ->
            OcDialog(
                "Copiar arquivo", { dialog = null }, confirmText = "Copiar",
                onConfirm = { run { SafFiles.copy(e.relPath, field.trim()) } },
            ) {
                Column {
                    Txt("Destino dentro da pasta autorizada. Não sobrescreve se já existir.", size = 14.sp, color = c.textDim, raw = true)
                    Spacer(Modifier.height(10.dp))
                    OcTextField(field, { field = it }, placeholder = "caminho/destino.txt", mono = true)
                }
            }
        }

        "move" -> target?.let { e ->
            OcDialog(
                "Mover?", { dialog = null }, confirmText = "Mover",
                onConfirm = { run { SafFiles.move(e.relPath, field.trim()) } },
            ) {
                Column {
                    Txt("Destino completo dentro da pasta autorizada. Não sobrescreve se já existir.", size = 14.sp, color = c.textDim, raw = true)
                    Spacer(Modifier.height(10.dp))
                    OcTextField(field, { field = it }, placeholder = "pasta/nome.txt", mono = true)
                }
            }
        }

        "rename" -> target?.let { e ->
            OcDialog(
                "Renomear?", { dialog = null }, confirmText = "Renomear",
                onConfirm = { run { SafFiles.rename(e.relPath, field.trim()) } },
            ) { OcTextField(field, { field = it }, placeholder = "Novo nome") }
        }

        "delete" -> target?.let { e ->
            OcDialog(
                "Excluir?", { dialog = null }, confirmText = "Excluir", danger = true,
                onConfirm = { run { SafFiles.delete(e.relPath) } },
            ) {
                Txt(
                    if (e.isDir) "\"${e.relPath}\" e tudo dentro dela serão excluídos. Não tem desfazer."
                    else "\"${e.relPath}\" será excluído. Não tem desfazer.",
                    size = 15.sp, color = c.textDim, raw = true,
                )
            }
        }
    }
}

private fun sizeLabel(size: Long): String = when {
    size < 0 -> "tamanho desconhecido"
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "${size / 1024} KB"
    else -> "%.1f MB".format(size / 1024.0 / 1024.0)
}
