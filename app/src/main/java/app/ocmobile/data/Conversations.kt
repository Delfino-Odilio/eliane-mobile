package app.ocmobile.data

import app.ocmobile.Graph
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** One turn of an Eliane conversation (text or voice, online or local brain). */
data class ConvTurn(val role: String, val content: String, val source: String = "")

/**
 * One independent Eliane conversation, ChatGPT-style: its own id, title and history.
 * [localSessionId] is the OpenCode session the local brain created for this conversation,
 * so reopening it (or switching brains) continues the same local session instead of
 * starting a new one per message.
 */
data class Conversation(
    val id: String,
    val title: String,
    val created: Long,
    val updated: Long,
    val turns: List<ConvTurn>,
    val localSessionId: String? = null,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val folder: String = "",
    val trashed: Boolean = false,
)

/**
 * The Eliane conversation store. Conversations live in prefs as JSON and survive closing
 * the app; the home screen always starts on a NEW empty chat and old conversations are
 * only opened from the history — never automatically. The old single unified history
 * (openrouter_history) is migrated once into one saved conversation, not deleted.
 */
object Conversations {
    /** All saved conversations, newest first. Empty until [ensureLoaded]. */
    val list = MutableStateFlow<List<Conversation>>(emptyList())

    /** A conversation the drawer asked the home screen to open; "" means a new empty chat. */
    val handoff = MutableStateFlow<String?>(null)

    private var loaded = false

    fun isConversationId(id: String?) = id != null && id.startsWith("conv-")

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val saved = decode(Graph.prefs.elianeConversations)
        if (saved.isNotEmpty()) {
            // one representation per conversation: records duplicated by an older build
            // (same id, or two conversations linked to the same OpenCode session) are
            // merged here, turns united, nothing dropped
            val clean = dedupe(saved)
            list.value = clean
            if (clean != saved.sortedByDescending { it.updated }) persist()
            return
        }
        // one-time migration: the old single home history becomes one saved conversation
        val legacy = decodeLegacy(Graph.prefs.openRouterHistory)
        if (legacy.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val conv = Conversation(
                id = newId(), title = titleFor(legacy.firstOrNull { it.role == "user" }?.content.orEmpty()),
                created = now, updated = now, turns = legacy.takeLast(200),
            )
            list.value = listOf(conv)
            persist()
            Graph.prefs.openRouterHistory = ""
        }
    }

    fun get(id: String): Conversation? {
        ensureLoaded()
        return list.value.firstOrNull { it.id == id }
    }

    /** Creates and saves a conversation whose first turn is the user's message. */
    @Synchronized
    fun create(firstUserText: String): Conversation {
        ensureLoaded()
        val now = System.currentTimeMillis()
        val conv = Conversation(
            id = newId(), title = titleFor(firstUserText), created = now, updated = now,
            turns = listOf(ConvTurn("user", firstUserText)),
        )
        list.value = listOf(conv) + list.value
        persist()
        return conv
    }

    /**
     * Appends a turn and saves immediately, so a failure, a closed app or a dead battery
     * never loses what was already said. An identical turn right after itself (a retry
     * after an error) is not duplicated.
     */
    @Synchronized
    fun append(id: String, turn: ConvTurn, localSessionId: String? = null) {
        ensureLoaded()
        list.value = appendTurn(list.value, id, turn, localSessionId, System.currentTimeMillis())
        persist()
    }

    /** Rename/pin/archive in place: the id and history never change. */
    @Synchronized fun update(id: String, title: String? = null, pinned: Boolean? = null, archived: Boolean? = null, folder: String? = null, trashed: Boolean? = null) {
        ensureLoaded()
        list.value = dedupe(list.value.map { c -> if (c.id != id) c else c.copy(
            title = title?.trim()?.take(80)?.ifBlank { c.title } ?: c.title,
            pinned = pinned ?: c.pinned, archived = archived ?: c.archived, folder = folder?.trim()?.take(40) ?: c.folder, trashed = trashed ?: c.trashed) })
        persist()
    }

    /** Permanent delete — only from trash, caller confirms. */
    @Synchronized fun deleteForever(id: String) { ensureLoaded(); list.value = list.value.filter { !(it.id == id && it.trashed) }; persist() }
    /** Export one/many conversations as readable text (user action only). */
    fun exportText(all: List<Conversation>): String = all.joinToString("\n\n---\n\n") { c ->
        "# " + c.title + "\n" + c.turns.joinToString("\n") { t -> (if (t.role == "user") "Você: " else "Eliane: ") + BusCard.strip(t.content) } }

    /** Replace the whole store (backup restore, already validated + confirmed by the user). */
    @Synchronized fun replaceAll(all: List<Conversation>) { ensureLoaded(); list.value = dedupe(all); persist() }

    data class Hit(val conv: Conversation, val snippet: String, val inTitle: Boolean)

    /** Title + content search, accent-insensitive, pinned first. Pure and fast on-device. */
    fun search(all: List<Conversation>, query: String): List<Hit> {
        val q = fold(query.trim()); if (q.isBlank()) return emptyList()
        return all.mapNotNull { c ->
            val inTitle = fold(c.title).contains(q)
            val turn = c.turns.firstOrNull { fold(BusCard.strip(it.content)).contains(q) }
            if (!inTitle && turn == null) null else Hit(c, turn?.content?.let { snippet(BusCard.strip(it), q) } ?: c.title, inTitle)
        }.sortedWith(compareByDescending<Hit> { it.inTitle }.thenByDescending { it.conv.pinned }.thenByDescending { it.conv.updated })
    }

    fun fold(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

    private fun snippet(text: String, foldedQuery: String): String {
        val at = fold(text).indexOf(foldedQuery).coerceAtLeast(0)
        val from = (at - 40).coerceAtLeast(0); val to = (at + foldedQuery.length + 60).coerceAtMost(text.length)
        return (if (from > 0) "…" else "") + text.substring(from, to).replace(Regex("\\s+"), " ") + (if (to < text.length) "…" else "")
    }

    // Encoding the whole history to JSON on the caller's thread (the UI thread on
    // send) grew with every conversation and delayed the first token. A single
    // background thread keeps writes in order; the in-memory list is already final.
    private val persistQueue = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "eliane-conversations").apply { isDaemon = true }
    }

    private fun persist() {
        val snapshot = list.value
        persistQueue.execute { runCatching { Graph.prefs.elianeConversations = encode(snapshot) } }
    }

    fun newId(): String = "conv-" + UUID.randomUUID().toString()

    /** First words of the first user message, like ChatGPT titles. */
    fun titleFor(text: String): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isBlank()) return "Nova conversa"
        return if (clean.length <= 42) clean else clean.take(42).trimEnd() + "…"
    }

    /** Pure append: returns the new list, newest first, without duplicating a retry. */
    fun appendTurn(
        all: List<Conversation>, id: String, turn: ConvTurn,
        localSessionId: String? = null, now: Long = 0L,
    ): List<Conversation> {
        val conv = all.firstOrNull { it.id == id } ?: return all
        if (conv.trashed) return all // deleted chat: sending/voice never resurrects it
        val last = conv.turns.lastOrNull()
        // Only an immediate retry is a duplicate; a later identical "oi"/"sim"
        // is a real new turn and must be saved.
        val duplicate = last != null && last.role == turn.role && last.content == turn.content &&
            (now == 0L || now - conv.updated < 3_000)
        val updated = conv.copy(
            turns = if (duplicate) conv.turns else (conv.turns + turn).takeLast(200),
            updated = if (now > 0) now else conv.updated,
            localSessionId = localSessionId ?: conv.localSessionId,
        )
        // if that OpenCode session already belongs to another conversation, the two
        // records are the same conversation: merge them instead of keeping a duplicate,
        // keeping the id that just received the turn so the open chat stays valid
        return dedupe(listOf(updated) + all.filter { it.id != id }, preferId = id)
    }

    /** OpenCode session ids already represented by an Eliane conversation. */
    fun linkedSessionIds(all: List<Conversation> = list.value): Set<String> =
        all.mapNotNull { it.localSessionId?.takeIf { s -> s.isNotBlank() } }.toSet()

    /**
     * Pure dedupe: one record per conversation. Records sharing an id, or linked to the
     * same OpenCode session, are merged — turns united in order without exact repeats,
     * earliest title/creation kept, latest update kept. Conversations with no link, or
     * with different links, are never merged. [preferId] wins as the surviving id.
     */
    fun dedupe(all: List<Conversation>, preferId: String? = null): List<Conversation> {
        val out = mutableListOf<Conversation>()
        for (conv in all) {
            val at = out.indexOfFirst { kept ->
                kept.id == conv.id ||
                    (kept.localSessionId != null && kept.localSessionId == conv.localSessionId)
            }
            if (at < 0) out.add(conv) else out[at] = merge(out[at], conv, preferId)
        }
        return out.sortedWith(compareByDescending<Conversation> { it.pinned }.thenByDescending { it.updated })
    }

    private fun merge(a: Conversation, b: Conversation, preferId: String?): Conversation {
        val older = if (a.created <= b.created) a else b
        val newer = if (older === a) b else a
        // union of turns: older history first, then anything only the other record has
        val turns = (older.turns + newer.turns.filter { t -> older.turns.none { it == t } })
            .takeLast(200)
        return Conversation(
            id = when (preferId) { a.id -> a.id; b.id -> b.id; else -> older.id },
            title = older.title.ifBlank { newer.title },
            created = minOf(a.created, b.created),
            updated = maxOf(a.updated, b.updated),
            turns = turns,
            localSessionId = a.localSessionId ?: b.localSessionId,
            pinned = a.pinned || b.pinned,
            archived = a.archived && b.archived,
            folder = a.folder.ifBlank { b.folder },
            trashed = a.trashed && b.trashed,
        )
    }

    fun encode(all: List<Conversation>): String {
        val arr = JSONArray()
        all.forEach { c ->
            val turns = JSONArray()
            c.turns.forEach { t ->
                turns.put(JSONObject().put("role", t.role).put("content", t.content).put("source", t.source))
            }
            arr.put(
                JSONObject().put("id", c.id).put("title", c.title).put("created", c.created)
                    .put("updated", c.updated).put("local", c.localSessionId ?: "").put("pinned", c.pinned).put("archived", c.archived).put("folder", c.folder).put("trashed", c.trashed).put("turns", turns)
            )
        }
        return arr.toString()
    }

    fun decode(raw: String): List<Conversation> = runCatching {
        val arr = JSONArray(raw.ifBlank { "[]" })
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                val turnsArr = o.optJSONArray("turns") ?: JSONArray()
                val turns = buildList {
                    for (j in 0 until turnsArr.length()) {
                        val t = turnsArr.optJSONObject(j) ?: continue
                        val role = t.optString("role"); val content = t.optString("content")
                        if (role.isNotBlank() && content.isNotBlank())
                            add(ConvTurn(role, content, t.optString("source")))
                    }
                }
                add(
                    Conversation(
                        id = id, title = o.optString("title").ifBlank { "Nova conversa" },
                        created = o.optLong("created"), updated = o.optLong("updated"),
                        turns = turns, localSessionId = o.optString("local").ifBlank { null }, pinned = o.optBoolean("pinned"), archived = o.optBoolean("archived"), folder = o.optString("folder"), trashed = o.optBoolean("trashed"),
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    /** The pre-conversations home history: [{role, content, source}]. */
    fun decodeLegacy(raw: String): List<ConvTurn> = runCatching {
        val arr = JSONArray(raw.ifBlank { "[]" })
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val role = o.optString("role"); val content = o.optString("content")
                if (role.isNotBlank() && content.isNotBlank())
                    add(ConvTurn(role, content, o.optString("source")))
            }
        }
    }.getOrDefault(emptyList())
}
