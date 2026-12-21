package app.ocmobile.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import app.ocmobile.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Gerenciador de arquivos autorizado (SAF): a Eliane só enxerga a pasta que o usuário
 * escolheu no seletor do Android, com permissão persistente revogável. Nada de acesso
 * irrestrito ao armazenamento, nada do rootfs/segredos do app.
 *
 * Segurança por desenho:
 * - caminhos são sempre RELATIVOS à pasta autorizada e resolvidos nome a nome a partir
 *   da raiz, consultando os filhos que o provedor expõe — URI/caminho absoluto vindo
 *   do agente nunca é aceito, então não há como sair da árvore (nem por symlink:
 *   só se navega pelo que o provedor lista dentro da árvore);
 * - leitura/edição de texto com teto de tamanho e tipos de texto conhecidos;
 * - criar/copiar nunca sobrescreve; editar (sobrescrever), mover, renomear e excluir
 *   pedidos pelo agente viram ação pendente e só executam após confirmação na tela;
 * - auditoria guarda ação + caminho relativo + resultado, nunca conteúdo.
 */
object SafFiles {
    const val MAX_TEXT_BYTES = 512 * 1024
    const val MAX_COPY_BYTES = 10 * 1024 * 1024
    const val MAX_LIST = 500
    const val MAX_DELETE_ENTRIES = 200

    data class Entry(
        val name: String,
        val relPath: String,
        val isDir: Boolean,
        val size: Long,
        val mime: String,
        val modified: Long,
    )

    /** Ação destrutiva pedida pelo agente, aguardando confirmação do usuário na tela. */
    data class Pending(
        val id: String,
        val action: String, // edit | move | rename | delete
        val path: String,
        val dest: String = "",
        val content: String = "",
        val at: Long = System.currentTimeMillis(),
    ) {
        fun describe(): String = when (action) {
            "edit" -> "Editar (sobrescrever) \"$path\""
            "move" -> "Mover \"$path\" para \"$dest\""
            "rename" -> "Renomear \"$path\" para \"$dest\""
            "delete" -> "Excluir \"$path\""
            else -> "$action \"$path\""
        }
    }

    private val _pending = MutableStateFlow<List<Pending>>(emptyList())
    val pending: StateFlow<List<Pending>> = _pending

    private val ctx: Context get() = Graph.app

    // ---------- pasta autorizada ----------

    fun treeUri(): Uri? = Graph.prefs.safTreeUri.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }

    fun authorized(): Boolean {
        val uri = treeUri() ?: return false
        return ctx.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
    }

    fun rootName(): String? = treeUri()?.let { uri ->
        runCatching { queryOne(uri, DocumentsContract.getTreeDocumentId(uri))?.name }.getOrNull()
    }

    /** Guarda a pasta escolhida e torna a permissão persistente (sobrevive a reiniciar). */
    fun authorize(uri: Uri, flags: Int) {
        val take = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, take) }
        // trocar de pasta: solta a permissão antiga para não acumular acessos esquecidos
        treeUri()?.takeIf { it != uri }?.let { old ->
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(
                    old, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        Graph.prefs.safTreeUri = uri.toString()
        clearPending()
        audit("autorizar", rootName() ?: "pasta", "ok")
    }

    /** Revoga: solta a permissão persistente e esquece a pasta. */
    fun revoke() {
        treeUri()?.let { uri ->
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        Graph.prefs.safTreeUri = ""
        clearPending()
        audit("revogar", "", "ok")
    }

    // ---------- validação pura (testável) ----------

    /** Segmentos de um caminho relativo seguro, ou null se tentar sair da árvore. */
    fun segments(rel: String): List<String>? {
        val clean = rel.trim().replace('\\', '/')
        if (clean.isEmpty() || clean == "." || clean == "/") return emptyList()
        if (clean.startsWith("/") || clean.contains("://") || clean.any { it.code < 32 }) return null
        val parts = clean.split('/').filter { it.isNotEmpty() }
        if (parts.any { it == "." || it == ".." || !validName(it) }) return null
        if (parts.size > 20) return null
        return parts
    }

    fun validName(name: String): Boolean =
        name.isNotBlank() && name.length <= 120 && name != "." && name != ".." &&
            name.none { it in "/\\:*?\"<>|" || it.code < 32 } && !name.endsWith(" ") && !name.endsWith(".")

    private val textExt = setOf(
        "txt", "md", "markdown", "json", "jsonc", "xml", "csv", "tsv", "log", "ini", "cfg", "conf",
        "yaml", "yml", "toml", "kt", "kts", "java", "py", "js", "ts", "html", "htm", "css", "sh",
        "gradle", "properties", "env.example", "gitignore", "text",
    )

    fun isTextName(name: String, mime: String = ""): Boolean {
        if (mime.startsWith("text/") || mime in setOf("application/json", "application/xml")) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in textExt || name.lowercase() in setOf("readme", "license", "makefile", ".gitignore")
    }

    fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "md", "markdown" -> "text/markdown"
        "json", "jsonc" -> "application/json"
        "xml" -> "text/xml"
        "csv" -> "text/csv"
        "html", "htm" -> "text/html"
        else -> "text/plain"
    }

    /** Destino de mover não pode ser a própria pasta nem dentro dela. */
    fun moveIntoSelf(src: String, destParent: String): Boolean {
        val s = segments(src) ?: return true
        val d = segments(destParent) ?: return true
        return d.size >= s.size && d.take(s.size) == s
    }

    // ---------- resolução dentro da árvore ----------

    private data class Node(val docId: String, val name: String, val mime: String, val size: Long, val modified: Long) {
        val isDir get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
    }

    private fun root(): Pair<Uri, String> {
        val uri = treeUri() ?: error("Nenhuma pasta autorizada. Escolha uma em Configurações → Arquivos autorizados.")
        if (!authorized()) error("A permissão da pasta foi revogada. Escolha a pasta de novo em Configurações → Arquivos autorizados.")
        return uri to DocumentsContract.getTreeDocumentId(uri)
    }

    private fun children(tree: Uri, parentId: String): List<Node> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val out = mutableListOf<Node>()
        ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
            while (c.moveToNext() && out.size < MAX_LIST) {
                out += Node(
                    docId = c.getString(0) ?: continue,
                    name = c.getString(1) ?: continue,
                    mime = c.getString(2) ?: "",
                    size = if (c.isNull(3)) -1 else c.getLong(3),
                    modified = if (c.isNull(4)) 0 else c.getLong(4),
                )
            }
        }
        return out.sortedWith(compareByDescending<Node> { it.isDir }.thenBy { it.name.lowercase() })
    }

    private fun queryOne(tree: Uri, docId: String): Node? {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        return ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
            if (!c.moveToFirst()) null else Node(
                docId, c.getString(0) ?: "", c.getString(1) ?: "",
                if (c.isNull(2)) -1 else c.getLong(2), if (c.isNull(3)) 0 else c.getLong(3),
            )
        }
    }

    /** Resolve caminho relativo nome a nome a partir da raiz; null = não existe. */
    private fun resolve(rel: String): Pair<Uri, Node>? {
        val parts = segments(rel) ?: error("Caminho inválido: use um caminho relativo dentro da pasta autorizada.")
        val (tree, rootId) = root()
        var node = queryOne(tree, rootId) ?: error("Não consegui abrir a pasta autorizada.")
        for (part in parts) {
            if (!node.isDir) return null
            node = children(tree, node.docId).firstOrNull { it.name == part } ?: return null
        }
        return tree to node
    }

    private fun resolveParent(rel: String): Triple<Uri, Node, String> {
        val parts = segments(rel) ?: error("Caminho inválido: use um caminho relativo dentro da pasta autorizada.")
        require(parts.isNotEmpty()) { "Informe o nome do arquivo." }
        val parentRel = parts.dropLast(1).joinToString("/")
        val (tree, parent) = resolve(parentRel) ?: error("A pasta de destino não existe: ${parentRel.ifBlank { "(raiz)" }}")
        require(parent.isDir) { "O destino não é uma pasta." }
        return Triple(tree, parent, parts.last())
    }

    private fun docUri(tree: Uri, node: Node): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, node.docId)

    // ---------- operações (chamar fora da main thread) ----------

    suspend fun list(rel: String = ""): List<Entry> = withContext(Dispatchers.IO) {
        val parts = segments(rel) ?: error("Caminho inválido.")
        val (tree, node) = resolve(rel) ?: error("Não achei: ${rel.ifBlank { "(raiz)" }}")
        require(node.isDir) { "\"$rel\" é um arquivo, não uma pasta." }
        children(tree, node.docId).map {
            Entry(it.name, (parts + it.name).joinToString("/"), it.isDir, it.size, it.mime, it.modified)
        }
    }

    suspend fun readText(rel: String): String = withContext(Dispatchers.IO) {
        val (tree, node) = resolve(rel) ?: error("Não achei: $rel")
        require(!node.isDir) { "\"$rel\" é uma pasta." }
        require(isTextName(node.name, node.mime)) { "Só leio arquivos de texto conhecidos (txt, md, json, código…). \"$rel\" não é um deles." }
        require(node.size in 0..MAX_TEXT_BYTES) { "Arquivo grande demais para ler aqui (limite ${MAX_TEXT_BYTES / 1024} KB)." }
        val bytes = ctx.contentResolver.openInputStream(docUri(tree, node))?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf); if (n < 0) break
                out.write(buf, 0, n)
                require(out.size() <= MAX_TEXT_BYTES) { "Arquivo grande demais para ler aqui (limite ${MAX_TEXT_BYTES / 1024} KB)." }
            }
            out.toByteArray()
        } ?: error("Não consegui abrir \"$rel\".")
        audit("ler", rel, "ok")
        String(bytes, Charsets.UTF_8)
    }

    /** Cria arquivo de texto novo. Nunca sobrescreve: se existir, erro. */
    suspend fun createText(rel: String, content: String): String = withContext(Dispatchers.IO) {
        require(content.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_BYTES) { "Conteúdo grande demais (limite ${MAX_TEXT_BYTES / 1024} KB)." }
        val (tree, parent, name) = resolveParent(rel)
        require(isTextName(name)) { "Só crio arquivos de texto conhecidos (txt, md, json, código…)." }
        require(children(tree, parent.docId).none { it.name == name }) { "Já existe \"$rel\" — não sobrescrevo sem confirmação. Use editar." }
        val uri = DocumentsContract.createDocument(ctx.contentResolver, docUri(tree, parent), mimeFor(name), name)
            ?: error("O Android recusou criar \"$rel\".")
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            ?: error("Não consegui gravar \"$rel\".")
        audit("criar", rel, "ok")
        "Criado: $rel"
    }

    suspend fun createDir(rel: String): String = withContext(Dispatchers.IO) {
        val (tree, parent, name) = resolveParent(rel)
        require(children(tree, parent.docId).none { it.name == name }) { "Já existe \"$rel\"." }
        DocumentsContract.createDocument(
            ctx.contentResolver, docUri(tree, parent), DocumentsContract.Document.MIME_TYPE_DIR, name,
        ) ?: error("O Android recusou criar a pasta \"$rel\".")
        audit("criar-pasta", rel, "ok")
        "Pasta criada: $rel"
    }

    /** Sobrescreve texto existente. Quem chama pelo agente passa antes pela confirmação. */
    suspend fun editText(rel: String, content: String): String = withContext(Dispatchers.IO) {
        require(content.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_BYTES) { "Conteúdo grande demais (limite ${MAX_TEXT_BYTES / 1024} KB)." }
        val (tree, node) = resolve(rel) ?: error("Não achei: $rel")
        require(!node.isDir && isTextName(node.name, node.mime)) { "Só edito arquivos de texto conhecidos." }
        ctx.contentResolver.openOutputStream(docUri(tree, node), "wt")?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            ?: error("Não consegui gravar \"$rel\".")
        audit("editar", rel, "ok")
        "Editado: $rel"
    }

    /** Copia arquivo dentro da árvore. Nunca sobrescreve o destino. */
    suspend fun copy(src: String, dest: String): String = withContext(Dispatchers.IO) {
        val (tree, node) = resolve(src) ?: error("Não achei: $src")
        require(!node.isDir) { "Copiar pasta inteira não é suportado; copie arquivo por arquivo." }
        require(node.size in 0..MAX_COPY_BYTES) { "Arquivo grande demais para copiar aqui (limite ${MAX_COPY_BYTES / 1024 / 1024} MB)." }
        val (_, parent, name) = resolveParent(dest)
        require(children(tree, parent.docId).none { it.name == name }) { "Já existe \"$dest\" — não sobrescrevo." }
        val uri = DocumentsContract.createDocument(
            ctx.contentResolver, docUri(tree, parent), node.mime.ifBlank { "application/octet-stream" }, name,
        ) ?: error("O Android recusou criar \"$dest\".")
        try {
            val input = ctx.contentResolver.openInputStream(docUri(tree, node)) ?: error("Não consegui abrir \"$src\".")
            val output = ctx.contentResolver.openOutputStream(uri, "wt") ?: error("Não consegui gravar \"$dest\".")
            input.use { i ->
                output.use { o ->
                    val buf = ByteArray(64 * 1024); var total = 0L
                    while (true) {
                        val n = i.read(buf); if (n < 0) break
                        total += n
                        require(total <= MAX_COPY_BYTES) { "Arquivo grande demais para copiar aqui." }
                        o.write(buf, 0, n)
                    }
                }
            }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, uri) }
            throw e
        }
        audit("copiar", "$src -> $dest", "ok")
        "Copiado: $src → $dest"
    }

    suspend fun rename(rel: String, newName: String): String = withContext(Dispatchers.IO) {
        require(validName(newName)) { "Nome inválido." }
        val parts = segments(rel) ?: error("Caminho inválido.")
        require(parts.isNotEmpty()) { "Não renomeio a pasta autorizada em si." }
        val (tree, parent, _) = resolveParent(rel)
        require(children(tree, parent.docId).none { it.name == newName }) { "Já existe \"$newName\" nessa pasta." }
        val (_, node) = resolve(rel) ?: error("Não achei: $rel")
        DocumentsContract.renameDocument(ctx.contentResolver, docUri(tree, node), newName)
            ?: error("O Android recusou renomear \"$rel\".")
        audit("renomear", "$rel -> $newName", "ok")
        "Renomeado: $rel → $newName"
    }

    /** Move para outra pasta da árvore (dest = caminho completo novo). Nunca sobrescreve. */
    suspend fun move(src: String, dest: String): String = withContext(Dispatchers.IO) {
        val srcParts = segments(src) ?: error("Caminho inválido.")
        val destParts = segments(dest) ?: error("Caminho de destino inválido.")
        require(srcParts.isNotEmpty() && destParts.isNotEmpty()) { "Informe origem e destino dentro da pasta." }
        require(!moveIntoSelf(src, destParts.dropLast(1).joinToString("/"))) { "Não dá para mover uma pasta para dentro dela mesma." }
        val (tree, node) = resolve(src) ?: error("Não achei: $src")
        val (_, srcParent, _) = resolveParent(src)
        val (_, destParent, destName) = resolveParent(dest)
        require(children(tree, destParent.docId).none { it.name == destName }) { "Já existe \"$dest\" — não sobrescrevo." }
        val moved = DocumentsContract.moveDocument(
            ctx.contentResolver, docUri(tree, node), docUri(tree, srcParent), docUri(tree, destParent),
        ) ?: error("O Android recusou mover \"$src\".")
        if (destName != node.name) {
            runCatching { DocumentsContract.renameDocument(ctx.contentResolver, moved, destName) }
                .getOrNull() ?: error("Movi para a pasta de destino, mas não consegui renomear para \"$destName\". Confira na tela de arquivos.")
        }
        audit("mover", "$src -> $dest", "ok")
        "Movido: $src → $dest"
    }

    /** Exclui arquivo ou pasta (recursivo, com teto). Quem chama confirma antes na tela. */
    suspend fun delete(rel: String): String = withContext(Dispatchers.IO) {
        val parts = segments(rel) ?: error("Caminho inválido.")
        require(parts.isNotEmpty()) { "Não excluo a pasta autorizada em si. Para tirar o acesso, revogue a autorização." }
        val (tree, node) = resolve(rel) ?: error("Não achei: $rel")
        var count = 0
        fun wipe(n: Node) {
            if (n.isDir) children(tree, n.docId).forEach { wipe(it) }
            count++
            require(count <= MAX_DELETE_ENTRIES) { "Pasta com itens demais para excluir de uma vez (limite $MAX_DELETE_ENTRIES)." }
            check(DocumentsContract.deleteDocument(ctx.contentResolver, docUri(tree, n))) { "O Android recusou excluir \"${n.name}\"." }
        }
        wipe(node)
        audit("excluir", rel, "ok")
        "Excluído: $rel"
    }

    // ---------- ações pendentes do agente ----------

    fun queuePending(action: String, path: String, dest: String = "", content: String = ""): Pending {
        require(segments(path)?.isNotEmpty() == true) { "Caminho inválido." }
        if (action == "edit") require(content.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_BYTES) { "Conteúdo grande demais." }
        val p = Pending(
            id = System.currentTimeMillis().toString(36) + "-" + (0..9999).random(),
            action = action, path = path, dest = dest, content = content,
        )
        val list = (loadPending() + p).takeLast(20)
        savePending(list)
        audit("pendente-$action", path, "aguardando confirmação")
        return p
    }

    fun loadPending(): List<Pending> {
        val raw = Graph.prefs.safPending
        if (raw.isBlank()) return emptyList()
        val list = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { o ->
                    Pending(
                        o.optString("id"), o.optString("action"), o.optString("path"),
                        o.optString("dest"), o.optString("content"), o.optLong("at"),
                    ).takeIf { it.id.isNotBlank() && it.action in setOf("edit", "move", "rename", "delete") }
                }
            }
        }.getOrDefault(emptyList())
        if (_pending.value != list) _pending.value = list
        return list
    }

    private fun savePending(list: List<Pending>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().put("id", p.id).put("action", p.action).put("path", p.path)
                .put("dest", p.dest).put("content", p.content).put("at", p.at))
        }
        Graph.prefs.safPending = arr.toString()
        _pending.value = list
    }

    fun clearPending() = savePending(emptyList())

    fun dismissPending(id: String) {
        loadPending().firstOrNull { it.id == id }?.let { audit("recusar-${it.action}", it.path, "recusado pelo usuário") }
        savePending(loadPending().filter { it.id != id })
    }

    /** Executa a ação pendente após o usuário confirmar na tela. */
    suspend fun confirmPending(id: String): String {
        val p = loadPending().firstOrNull { it.id == id } ?: error("Essa ação não está mais pendente.")
        val result = when (p.action) {
            "edit" -> editText(p.path, p.content)
            "move" -> move(p.path, p.dest)
            "rename" -> rename(p.path, p.dest)
            "delete" -> delete(p.path)
            else -> error("Ação desconhecida.")
        }
        savePending(loadPending().filter { it.id != id })
        audit("confirmar-${p.action}", p.path, "ok")
        return result
    }

    // ---------- auditoria (sem conteúdo) ----------

    fun audit(action: String, path: String, result: String) {
        runCatching {
            val arr = JSONArray(Graph.prefs.safAudit.ifBlank { "[]" })
            arr.put(JSONObject().put("at", System.currentTimeMillis()).put("action", action)
                .put("path", path.take(200)).put("result", result.take(80)))
            while (arr.length() > 100) arr.remove(0)
            Graph.prefs.safAudit = arr.toString()
        }
    }

    fun auditLog(): List<String> = runCatching {
        val arr = JSONArray(Graph.prefs.safAudit.ifBlank { "[]" })
        val fmt = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR"))
        (arr.length() - 1 downTo 0).map { i ->
            val o = arr.getJSONObject(i)
            "${fmt.format(java.util.Date(o.optLong("at")))} · ${o.optString("action")} · ${o.optString("path")} · ${o.optString("result")}"
        }
    }.getOrDefault(emptyList())
}
