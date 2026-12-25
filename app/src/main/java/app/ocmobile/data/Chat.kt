package app.ocmobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ocmobile.api.MessageInfo
import app.ocmobile.api.OcJson
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.api.TimeInfo
import app.ocmobile.api.Part
import app.ocmobile.api.arr
import app.ocmobile.api.obj
import app.ocmobile.api.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.sync.withLock

/** [key] is the list key: the server's copy of our message keeps the draft's, so the bubble stays put. */
class ChatMessage(val id: String, info: MessageInfo, val key: String = id) {
    var info by mutableStateOf(info)
    val parts = mutableStateListOf<Part>()

    fun upsertPart(p: Part) {
        val i = parts.indexOfFirst { it.id == p.id }
        if (i >= 0) { parts[i] = p; return }
        // the draft's text and pictures stand in until the server's parts come; each takes its stand-in's place.
        // A picture keeps showing the phone's copy, which is already loaded, so it does not blink.
        // a file that is not a picture goes to the server as a synthetic <attached-file> text: it takes the place
        // of the draft's file with that name, or the file showed twice and its phone-only content:// link went
        // back to the server on Retry and edits ("URL scheme must be http, https or data")
        val attached = if (p.type == "text") Attachments.parseAttached(p.text)?.first else null
        val stand = if (attached != null)
            parts.indexOfFirst { it.id.startsWith("zzzz-local-") && it.type == "file" && it.raw.str("filename") == attached }
                .takeIf { it >= 0 } ?: parts.indexOfFirst { it.id.startsWith("zzzz-local-") && it.type == "file" }
        else parts.indexOfFirst { it.id.startsWith("zzzz-local-") && it.type == p.type && p.raw.str("synthetic") != "true" }
        if (stand < 0) { parts.add(p); return }
        if (attached != null) { parts[stand] = p; return }
        val preview = parts[stand].raw.str("url")
        parts[stand] = if (p.type == "file" && preview != null) Part(JsonObject(p.raw + ("preview" to JsonPrimitive(preview)))) else p
    }
}

data class Todo(val content: String, val status: String, val priority: String)

/** State of an open chat. All changes come from the main thread (SSE events and loading). */
class Chat(val id: String, private val api: OpenCodeApi) {
    var directory: String? = null
    val messages = mutableStateListOf<ChatMessage>()
    var loading by mutableStateOf(true)
    var loadError by mutableStateOf<String?>(null)
    var todos by mutableStateOf<List<Todo>>(emptyList())
    /** Messages that came with the initial load: they need no appear animation. */
    val initialIds = HashSet<String>()
    var live = false
    private val loadMutex = kotlinx.coroutines.sync.Mutex()

    /** Shows a sent message right away, before the server confirms it. */
    /** Our message shown at once, before the server has it; with its pictures, so text and images arrive together. */
    fun addLocalUser(text: String, atts: List<Attachment> = emptyList()): String {
        val id = "zzzz-local-" + System.nanoTime()
        val raw = kotlinx.serialization.json.buildJsonObject {
            put("id", kotlinx.serialization.json.JsonPrimitive("$id-p")); put("messageID", kotlinx.serialization.json.JsonPrimitive(id))
            put("type", kotlinx.serialization.json.JsonPrimitive("text")); put("text", kotlinx.serialization.json.JsonPrimitive(text))
        }
        val m = ChatMessage(id, MessageInfo(id = id, sessionID = this.id, role = "user", time = TimeInfo(created = System.currentTimeMillis())))
        m.parts.add(Part(raw))
        atts.forEachIndexed { i, a ->
            m.parts.add(Part(kotlinx.serialization.json.buildJsonObject {
                put("id", kotlinx.serialization.json.JsonPrimitive("$id-f$i")); put("messageID", kotlinx.serialization.json.JsonPrimitive(id))
                put("type", kotlinx.serialization.json.JsonPrimitive("file")); put("mime", kotlinx.serialization.json.JsonPrimitive(a.mime))
                put("filename", kotlinx.serialization.json.JsonPrimitive(a.name)); put("url", kotlinx.serialization.json.JsonPrimitive(a.uri.toString()))
            }))
        }
        messages.add(m)
        return id
    }

    fun dropLocal(id: String) { messages.removeAll { it.id == id } }

    fun truncateFrom(messageId: String) { messages.removeAll { it.id >= messageId } }

    suspend fun load() = loadMutex.withLock { loadLocked() }

    private suspend fun loadLocked() {
        try {
            val asked = System.currentTimeMillis()
            val list = api.messages(id, directory, 400)
            val fresh = list.map { m -> ChatMessage(m.info.id, m.info).also { it.parts.addAll(m.parts) } }
            // online-brain turns live only in prefs (never in the local session): the stored
            // copy is authoritative, so live bubbles of a stored turn are dropped here and
            // the stored bubbles are rebuilt below — keeping both showed every turn twice.
            // Matching is a multiset (consume one stored text per live bubble), so legit
            // repeated identical messages still count one-for-one; the stored turn must
            // also not predate the live bubble, so a fresh identical message sent after
            // an earlier reload already deduped the old copy is not eaten by that turn.
            val stored = Hybrid.storedTurns(id)
            val storedUser = stored.filter { it[0] == "user" }
                .map { it[1].trim() to (it[3].toLongOrNull() ?: 0L) }.toMutableList()
            val storedAsst = stored.filter { it[0] == "assistant" }
                .map { it[1].trim() to (it[3].toLongOrNull() ?: 0L) }.toMutableList()
            fun textOf(m: ChatMessage) = m.parts
                .filter { it.type == "text" && it.raw.str("synthetic") != "true" }
                .joinToString("\n\n") { it.text }.trim()
            fun consume(pool: MutableList<Pair<String, Long>>, text: String, eligible: (Long) -> Boolean): Boolean {
                val i = pool.indexOfFirst { it.first == text && eligible(it.second) }
                if (i < 0) return false
                pool.removeAt(i); return true
            }
            val locals = messages.filter { m ->
                m.id.startsWith("zzzz-local-") &&
                    !consume(storedUser, textOf(m)) { ts -> ts >= m.info.time.created - 1000 }
            }
            // messages the events brought while the list was on its way: the list may be older than them, and
            // dropping them lost a just-sent message's parts. A finished online reply whose turn is
            // stored goes (the stored bubble replaces it); a still-streaming one (no completed
            // stamp yet) always stays, however long it has been writing. Last load's stored
            // bubbles go too: they are rebuilt from prefs below, every time.
            val ids = fresh.mapTo(HashSet()) { it.id }
            val newer = messages.filter { m ->
                !m.id.startsWith("zzzz-local-") && !m.id.startsWith("zzzz-brain-stored-") && m.id !in ids &&
                    (m.info.time.created == 0L || m.info.time.created >= asked - 60_000 ||
                        (m.id.startsWith("zzzz-brain-") && m.info.time.completed == null)) &&
                    !(m.id.startsWith("zzzz-brain-") && m.info.time.completed != null &&
                        consume(storedAsst, textOf(m)) { ts ->
                            ts >= m.info.time.created - 1000 &&
                                ts <= (m.info.time.completed?.plus(1000) ?: Long.MAX_VALUE)
                        })
            }
            messages.clear()
            messages.addAll(fresh)
            newer.forEach { insert(it) }
            // a message we showed right away and the server hasn't returned yet must not blink and vanish
            locals.forEach { l -> if (fresh.none { it.info.isUser && it.parts.firstOrNull()?.text == l.parts.firstOrNull()?.text && it.id > "" && (it.info.time.created >= l.info.time.created - 5000) }) messages.add(l) }
            // put the stored bubbles back, in time order, so switching brains keeps the whole conversation
            val storedIds = ArrayList<String>()
            if (stored.isNotEmpty()) {
                stored.forEachIndexed { i, (role, content, source, ts) ->
                    val mid = "zzzz-brain-stored-$ts-$i"
                    val m = ChatMessage(mid, MessageInfo(id = mid, sessionID = id, role = role,
                        time = TimeInfo(created = ts.toLongOrNull() ?: 0L, completed = ts.toLongOrNull() ?: 0L),
                        modelID = "openrouter", providerID = "openrouter"))
                    m.parts.add(Part(kotlinx.serialization.json.buildJsonObject {
                        put("id", kotlinx.serialization.json.JsonPrimitive("$mid-p"))
                        put("messageID", kotlinx.serialization.json.JsonPrimitive(mid))
                        put("type", kotlinx.serialization.json.JsonPrimitive("text"))
                        put("text", kotlinx.serialization.json.JsonPrimitive(content))
                    }))
                    messages.add(m); storedIds.add(mid)
                    if (source.isNotBlank()) Hybrid.recordOrigin(mid, source)
                }
                val sorted = messages.sortedBy { it.info.time.created }
                messages.clear(); messages.addAll(sorted)
            }
            initialIds.clear(); initialIds.addAll(fresh.map { it.id }); initialIds.addAll(storedIds)
            live = true
            loadError = null
            runCatching { api.todos(id, directory) }.getOrNull()?.let { todos = parseTodos(it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Leaving the screen cancels the load; that is not a chat error
            // (it used to paint "The coroutine scope left the composition" red).
            loadError = null
            throw e
        } catch (e: Exception) {
            loadError = e.message?.takeUnless { it.contains("coroutine scope left the composition", true) }
                ?: "Could not load the chat"
        } finally {
            loading = false
        }
    }

    private val pending = LinkedHashMap<Pair<String, String>, StringBuilder>()
    private var flushQueued = false
    private val frameHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val flusher = Runnable { flushQueued = false; flushDeltas() }

    private fun flushDeltas() {
        if (pending.isEmpty()) return
        for ((key, sb) in pending) {
            val m = find(key.first) ?: continue
            val i = m.parts.indexOfFirst { it.id == key.second }
            if (i >= 0) m.parts[i] = m.parts[i].withText(m.parts[i].text + sb)
        }
        pending.clear()
    }

    fun onEvent(type: String, props: JsonObject) {
        // any other part event must see the text accumulated so far
        if (type != "message.part.delta") flushDeltas()
        when (type) {
            "message.updated" -> {
                val info = props.obj("info")?.let { runCatching { OcJson.decodeFromJsonElement(MessageInfo.serializer(), it) }.getOrNull() } ?: return
                val m = find(info.id)
                if (m != null) {
                    m.info = info
                    if (info.role == "user") messages.firstOrNull { it.id.startsWith("zzzz-local-") }?.let { messages.remove(it) }
                } else {
                    // the real user message replaces the "local" one (the one we showed right away): same list key,
                    // and the draft's parts until the server sends its own, so the bubble neither empties nor jumps
                    val local = if (info.role == "user") messages.firstOrNull { it.id.startsWith("zzzz-local-") } else null
                    if (local != null) messages.remove(local)
                    insert(ChatMessage(info.id, info, local?.key ?: info.id).also { real -> local?.parts?.let { real.parts.addAll(it) } })
                }
            }
            "message.removed" -> props.str("messageID")?.let { mid -> messages.removeAll { it.id == mid } }
            "message.part.updated" -> {
                val part = props.obj("part")?.let(::Part) ?: return
                // a part can come before its message. A reply always opens with its step-start, so a message whose first
                // part is text or a file is one of ours: it takes the draft's place instead of showing as a reply
                // that repeats what you sent, pictures and all
                val m = find(part.messageID) ?: run {
                    if (part.type == "text" || part.type == "file") {
                        val local = messages.firstOrNull { it.id.startsWith("zzzz-local-") }
                        if (local != null) messages.remove(local)
                        val info = MessageInfo(id = part.messageID, sessionID = id, role = "user", time = local?.info?.time ?: TimeInfo(created = System.currentTimeMillis()))
                        insert(ChatMessage(part.messageID, info, local?.key ?: part.messageID).also { real -> local?.parts?.let { real.parts.addAll(it) } })
                    } else insert(ChatMessage(part.messageID, MessageInfo(id = part.messageID, sessionID = id, role = "assistant")))
                }
                m.upsertPart(part)
            }
            "message.part.delta" -> {
                if (props.str("field") != "text") return
                val mid = props.str("messageID") ?: return
                val pid = props.str("partID") ?: return
                // Tokens arrive dozens per second: buffer them and apply at most once per frame.
                pending.getOrPut(mid to pid) { StringBuilder() }.append(props.str("delta") ?: "")
                if (!flushQueued) { flushQueued = true; frameHandler.postDelayed(flusher, 16) }
            }
            "message.part.removed" -> {
                val m = find(props.str("messageID") ?: return) ?: return
                val pid = props.str("partID")
                m.parts.removeAll { it.id == pid }
            }
            "todo.updated" -> props.arr("todos")?.let { todos = parseTodos(it) }
        }
    }

    private fun find(mid: String) = messages.firstOrNull { it.id == mid }

    /** Message ids grow over time, so the order is lexicographic. */
    private fun insert(m: ChatMessage): ChatMessage {
        var i = messages.size
        while (i > 0 && messages[i - 1].id > m.id) i--
        messages.add(i, m)
        return m
    }

    private fun parseTodos(a: kotlinx.serialization.json.JsonArray) = a.mapNotNull {
        val o = it as? JsonObject ?: return@mapNotNull null
        Todo(o.str("content") ?: "", o.str("status") ?: "pending", o.str("priority") ?: "medium")
    }
}
