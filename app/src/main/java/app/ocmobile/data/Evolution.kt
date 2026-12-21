package app.ocmobile.data

import app.ocmobile.Graph
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** Personalities: behavior config only — same model, same voice, same speed. */
object Personalities {
    val all = listOf(
        "normal" to "Normal", "objetiva" to "Objetiva", "profissional" to "Profissional",
        "professora" to "Professora", "criativa" to "Criativa", "tecnica" to "Técnica",
    )
    fun current(): String = Graph.prefs.elianePersonality.takeIf { id -> all.any { it.first == id } } ?: "normal"
    fun instruction(): String = when (current()) {
        "objetiva" -> " Estilo: respostas curtas e diretas, sem rodeios."
        "profissional" -> " Estilo: linguagem formal, organizada e profissional."
        "professora" -> " Estilo: explique passo a passo, como uma professora paciente, conferindo o entendimento."
        "criativa" -> " Estilo: traga ideias e sugestões criativas junto da resposta."
        "tecnica" -> " Estilo: explicações técnicas detalhadas e especializadas, com precisão."
        else -> ""
    } + customInstruction() + modeInstruction()
    fun customInstruction(): String {
        val raw = Graph.prefs.elianeCustomPersona; if (!raw.contains("|")) return ""
        val (name, ins) = raw.split("|", limit = 2)
        return if (ins.isBlank()) "" else " Personalidade personalizada " + name.take(40) + ": " + ins.take(400)
    }
    val modes = listOf("" to "Nenhum", "estudante" to "Estudante", "programador" to "Programador",
        "pesquisador" to "Pesquisador", "assistente" to "Assistente pessoal", "organizador" to "Organizador",
        "professor" to "Professor", "escritor" to "Escritor", "analista" to "Analista de documentos")
    fun modeInstruction(): String = when (Graph.prefs.elianeMode) {
        "estudante" -> " Modo estudante: ensine e revise com exercícios."
        "programador" -> " Modo programador: código correto, explicado e testável."
        "pesquisador" -> " Modo pesquisador: fontes, comparação e cautela."
        "assistente" -> " Modo assistente pessoal: organize prazos e próximos passos."
        "organizador" -> " Modo organizador: listas, prioridades e categorias."
        "professor" -> " Modo professor: didática passo a passo."
        "escritor" -> " Modo escritor: escrita cuidada e criativa."
        "analista" -> " Modo analista: resuma documentos com referências aos trechos."
        else -> ""
    }
}

/**
 * Smart memory, independent from conversation history. Only what the user explicitly
 * saves here (or asks to remember) is stored — never inferred silently, never another
 * user's data. Retrieval is selective: only memories relevant to the current message
 * (keyword overlap, capped) enter the prompt, so replies never wait on a big dump.
 */
object SmartMemory {
    data class Item(val id: String, val text: String, val created: Long)

    fun items(): List<Item> = runCatching {
        val arr = JSONArray(Graph.prefs.elianeMemories.ifBlank { "[]" })
        buildList { for (i in 0 until arr.length()) arr.optJSONObject(i)?.let {
            val t = it.optString("text"); if (t.isNotBlank()) add(Item(it.optString("id"), t, it.optLong("created"))) } }
    }.getOrDefault(emptyList())

    private fun save(all: List<Item>) {
        val arr = JSONArray(); all.forEach { arr.put(JSONObject().put("id", it.id).put("text", it.text).put("created", it.created)) }
        Graph.prefs.elianeMemories = arr.toString()
    }
    fun add(text: String): Item? {
        val clean = text.trim().take(500); if (clean.isBlank()) return null
        if (items().any { it.text.equals(clean, true) }) return null
        val item = Item("mem-" + UUID.randomUUID(), clean, System.currentTimeMillis())
        save(items() + item); return item
    }
    fun edit(id: String, text: String) { val c = text.trim().take(500); if (c.isNotBlank()) save(items().map { if (it.id == id) it.copy(text = c) else it }) }
    fun remove(id: String) = save(items().filter { it.id != id })
    fun replaceAll(all: List<Item>) = save(all.distinctBy { it.id })

    /** Relevant memories for [message]: shared meaningful words, best first, hard cap. */
    fun relevant(message: String, all: List<Item> = items(), cap: Int = 5): List<Item> {
        if (!Graph.prefs.elianeMemoryOn) return emptyList()
        val words = Conversations.fold(message).split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }.toSet()
        if (words.isEmpty()) return emptyList()
        return all.map { it to words.count { w -> Conversations.fold(it.text).contains(w) } }
            .filter { it.second > 0 }.sortedByDescending { it.second }.take(cap).map { it.first }
    }

    /** Short prompt block for one message; "" when nothing relevant (zero cost then). */
    fun contextFor(message: String): String {
        val rel = relevant(message); if (rel.isEmpty()) return ""
        return " Memórias autorizadas pelo usuário relevantes aqui: " + rel.joinToString("; ") { it.text } + "."
    }
}

/**
 * Sync layer, honestly: no backend is configured, so nothing pretends to sync.
 * The local contract (ids, updated stamps, dedupe/merge rules) is ready for a future
 * encrypted service; GitHub is never used as a conversation database.
 */
object SyncLayer {
    fun status(): String = "Sem backend configurado — suas conversas ficam só neste aparelho. " +
        "Quando um serviço de sincronização for conectado, esta camada envia e recebe sem duplicar sessões."
    /** Merge rule for a future sync: same id keeps the newer record; pinned wins; archive needs both. */
    fun merge(local: List<Conversation>, remote: List<Conversation>): List<Conversation> =
        Conversations.dedupe(local + remote)
}

/**
 * Versioned JSON backup of conversations + personality + authorized memories +
 * appearance prefs. No API keys, tokens, passwords or credentials — ever.
 * Integrity: SHA-256 over the payload; restore validates before touching anything,
 * refuses executables, and the caller confirms + keeps a safety copy first.
 */
object EvolutionBackup {
    const val FORMAT = "eliane-backup"
    const val VERSION = 1

    fun export(): String {
        Conversations.ensureLoaded()
        val payload = JSONObject()
            .put("conversations", JSONArray(Conversations.encode(Conversations.list.value)))
            .put("personality", Personalities.current())
            .put("memoryOn", Graph.prefs.elianeMemoryOn)
            .put("memories", JSONArray(Graph.prefs.elianeMemories.ifBlank { "[]" }))
            .put("appearance", JSONObject()
                .put("colorMode", Graph.prefs.colorMode).put("accentColor", Graph.prefs.accentColor)
                .put("textSize", Graph.prefs.textSize).put("replyFont", Graph.prefs.replyFont)
                .put("chatDensity", Graph.prefs.chatDensity).put("lineSpacing", Graph.prefs.lineSpacing))
        return JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("sha256", sha(payload.toString())).put("payload", payload).toString(2)
    }

    data class Parsed(val conversations: List<Conversation>, val personality: String,
                      val memoryOn: Boolean, val memories: List<SmartMemory.Item>)

    /** Validates format, version and integrity. Throws with a clear message; changes nothing. */
    fun parse(raw: String): Parsed {
        val root = runCatching { JSONObject(raw) }.getOrElse { throw IllegalArgumentException("Arquivo de backup inválido (não é JSON da Eliane).") }
        if (root.optString("format") != FORMAT) throw IllegalArgumentException("Este arquivo não é um backup da Eliane.")
        if (root.optInt("version", -1) !in 1..VERSION) throw IllegalArgumentException("Versão de backup não suportada.")
        val payload = root.optJSONObject("payload") ?: throw IllegalArgumentException("Backup sem conteúdo.")
        if (sha(payload.toString()) != root.optString("sha256")) throw IllegalArgumentException("Backup corrompido: a integridade não confere. Nada foi restaurado.")
        val convs = Conversations.decode(payload.optJSONArray("conversations")?.toString() ?: "[]")
        val mems = buildList {
            val arr = payload.optJSONArray("memories") ?: JSONArray()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let {
                val t = it.optString("text"); if (t.isNotBlank())
                    add(SmartMemory.Item(it.optString("id").ifBlank { "mem-" + UUID.randomUUID() }, t.take(500), it.optLong("created"))) }
        }
        return Parsed(convs, payload.optString("personality", "normal"), payload.optBoolean("memoryOn", true), mems)
    }

    /** Applies a validated backup. Caller must have confirmed and kept a safety copy. */
    fun apply(p: Parsed) {
        Conversations.replaceAll(p.conversations)
        Graph.prefs.elianePersonality = p.personality
        Graph.prefs.elianeMemoryOn = p.memoryOn
        SmartMemory.replaceAll(p.memories)
    }

    fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
