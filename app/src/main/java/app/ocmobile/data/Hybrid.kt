package app.ocmobile.data

import android.content.Context
import app.ocmobile.Graph
import app.ocmobile.api.MessageInfo
import app.ocmobile.api.Part
import app.ocmobile.api.TimeInfo
import app.ocmobile.api.str
import app.ocmobile.runtime.RuntimeState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject

/**
 * Eliane's two brains in ONE chat (no separate OpenRouter screen):
 *
 * - The online brain is the main one: a normal question with OpenRouter connected is answered
 *   by it right in the current chat, with Eliane's hidden prompt, local server stopped.
 * - Device/offline activity: the online brain sends the request on to the local brain and the
 *   local brain takes over and executes it on the phone (no race, one reply, local label).
 * - Local server already running on a normal question (automatic mode): both brains may race,
 *   first visible answer wins and the other is cancelled/blocked.
 * - No internet / online failure: falls back to the local brain on the phone.
 *
 * Every reply carries where it was generated ([onlineLabel] / [localLabel]), shown under it.
 */
object Hybrid {
    val onlineLabel: String get() = "Cérebro online · OpenRouter (${OpenRouter.modelName})"
    const val localLabel = "Cérebro local · no aparelho"

    data class Reply(val text: String, val source: String, val sessionId: String? = null)

    // Words that mean "do it on this phone / without internet": the local brain must join.
    private val DEVICE = Regex(
        """(?i)\b(offline|sem internet|sem rede|no (meu )?(celular|aparelho|dispositivo|telefone)|do (celular|aparelho|dispositivo)|arquivos?|pastas?|downloads?|terminal|comando|instalar|desinstalar|abrir o app|fecha o app|apaga|apagar|cria(r)? (um |o )?arquivo|salva(r)? (no|em)|foto|galeria|contatos?|alarme|lembrete no|lanterna|wifi|wi-fi|bluetooth|bateria|armazenamento|memória do celular|memoria do celular|executa|rodar no|script)\b"""
    )

    fun isDeviceTask(text: String): Boolean = DEVICE.containsMatchIn(text)

    /** The label recorded for a reply message, or null for replies from before this existed. */
    fun originOf(messageId: String): String? = runCatching {
        JSONObject(Graph.prefs.brainOrigins.ifBlank { "{}" }).optString(messageId).ifBlank { null }
    }.getOrNull()

    fun recordOrigin(messageId: String, label: String) {
        runCatching {
            val o = JSONObject(Graph.prefs.brainOrigins.ifBlank { "{}" })
            o.put(messageId, label)
            // keep the map small: only the newest origins matter for the chat on screen
            while (o.length() > 300) o.remove(o.keys().next())
            Graph.prefs.brainOrigins = o.toString()
        }
    }

    /** (role, content) pairs from a chat's visible messages, oldest first. */
    fun historyOf(chat: Chat): List<Pair<String, String>> = chat.messages.mapNotNull { m ->
        val text = m.parts.filter { it.type == "text" && it.raw.str("synthetic") != "true" }
            .joinToString("\n\n") { it.text }.trim()
        if (text.isBlank()) null else (if (m.info.isUser) "user" else "assistant") to text
    }

    /** Puts an online reply into the current chat as a normal assistant message. Main thread only. */
    fun injectAssistant(chat: Chat, text: String, source: String): ChatMessage {
        val id = "zzzz-brain-" + System.nanoTime()
        val now = System.currentTimeMillis()
        val m = ChatMessage(
            id,
            MessageInfo(
                id = id, sessionID = chat.id, role = "assistant",
                time = TimeInfo(created = now, completed = now),
                modelID = if (source == localLabel) "local" else OpenRouter.model,
                providerID = if (source == localLabel) "local" else "openrouter",
            ),
        )
        m.parts.add(Part(buildJsonObject {
            put("id", JsonPrimitive("$id-p")); put("messageID", JsonPrimitive(id))
            put("type", JsonPrimitive("text")); put("text", JsonPrimitive(text))
        }))
        chat.messages.add(m)
        recordOrigin(id, source)
        return m
    }

    /** Streaming update of an injected reply while the online brain is still writing. */
    fun updateAssistant(m: ChatMessage, text: String) {
        val i = m.parts.indexOfFirst { it.type == "text" }
        if (i >= 0) m.parts[i] = m.parts[i].withText(text)
    }

    /**
     * Asks Eliane once, choosing/racing the brains as described above.
     * [history] is the conversation so far WITHOUT [text]; [sessionId] reuses a local session
     * (the current chat) when there is one. [onDelta] receives (text so far, source label) —
     * only from the winning brain, so the chat never shows two replies.
     */
    suspend fun ask(
        ctx: Context,
        text: String,
        history: List<Pair<String, String>>,
        sessionId: String? = null,
        onDelta: (String, String) -> Unit = { _, _ -> },
    ): Reply {
        val reply = askInner(ctx, text, history, sessionId, onDelta)
        // an online/command turn never reaches the local session: persist it, so the bubbles
        // survive a reload and the local brain receives it as context when it takes over
        if (sessionId != null && (reply.source == onlineLabel || BrainCommands.isCommand(text)))
            recordBrainTurn(sessionId, text, reply.text, reply.source)
        return reply
    }

    /** Online turns stored for a local session: (role, content, source, ts). */
    fun storedTurns(sessionId: String): List<List<String>> = runCatching {
        val arr = org.json.JSONObject(Graph.prefs.brainTurns.ifBlank { "{}" }).optJSONArray(sessionId)
            ?: return emptyList()
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { o ->
            listOf(o.optString("role"), o.optString("content"), o.optString("source"), o.optLong("ts").toString())
        } }.filter { it[1].isNotBlank() }
    }.getOrDefault(emptyList())

    private fun recordBrainTurn(sessionId: String, userText: String, replyText: String, source: String) {
        runCatching {
            val root = org.json.JSONObject(Graph.prefs.brainTurns.ifBlank { "{}" })
            val arr = root.optJSONArray(sessionId) ?: org.json.JSONArray()
            val now = System.currentTimeMillis()
            arr.put(org.json.JSONObject().put("role", "user").put("content", userText).put("source", "").put("ts", now))
            arr.put(org.json.JSONObject().put("role", "assistant").put("content", replyText).put("source", source).put("ts", now + 1))
            while (arr.length() > 80) arr.remove(0)
            root.put(sessionId, arr)
            while (root.length() > 40) root.remove(root.keys().next())
            Graph.prefs.brainTurns = root.toString()
        }
    }

    private suspend fun askInner(
        ctx: Context,
        text: String,
        history: List<Pair<String, String>>,
        sessionId: String? = null,
        onDelta: (String, String) -> Unit = { _, _ -> },
    ): Reply {
        // /models, /trocar, /online, /local…: the app itself answers, in chat and voice alike
        BrainCommands.handle(text)?.let { onDelta(it.text, it.source); return it.copy(sessionId = sessionId) }
        val online = OpenRouter.connected
        val device = isDeviceTask(text)
        val localRunning = Graph.runtime.state.value is RuntimeState.Running
        val mode = Graph.prefs.brainMode
        // IA local picked in the chat's top button: local first, online takes over if it is slow
        if (mode == "local" && online) return localFirstAsk(ctx, text, history, sessionId, onDelta)
        // Online is the main brain; a device/offline request is handed by it to the local
        // brain, which takes over and executes it on the phone.
        if (online && device) return delegateToLocal(ctx, text, history, sessionId, onDelta)
        val race = online && mode != "online" && Graph.prefs.hybridRace && localRunning

        if (!online) return localAsk(ctx, text, sessionId, onDelta, history)
        if (!race) {
            // online answers in the current chat; the local server is stopped, not needed
            if (localRunning && sessionId == null) runCatching { Graph.runtime.stopServer() }
            return try {
                val reply = OpenRouter.chat(history + ("user" to text)) { onDelta(it, onlineLabel) }
                Reply(reply, onlineLabel, sessionId)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // offline or the online brain failed: the local brain on the phone takes over
                localAsk(ctx, text, sessionId, onDelta, history)
            }
        }
        return raceAsk(ctx, text, history, sessionId, onDelta)
    }

    /** How long the local brain gets to show a first visible answer before online takes over. */
    private const val LOCAL_FIRST_TIMEOUT_MS = 15_000L

    /**
     * Device/offline request with the online brain in charge: the online brain formulates the
     * request and sends it to the local brain, which takes over and executes it on the phone.
     * If the online formulation fails or takes too long, the user's own words go to the local
     * brain unchanged. If the local brain then fails, the online brain explains — it never
     * pretends the device task was done.
     */
    private suspend fun delegateToLocal(
        ctx: Context,
        text: String,
        history: List<Pair<String, String>>,
        sessionId: String?,
        onDelta: (String, String) -> Unit,
    ): Reply {
        onDelta("Passando para o cérebro local no aparelho…", localLabel)
        val dispatched = try {
            withTimeoutOrNull(LOCAL_FIRST_TIMEOUT_MS) { OpenRouter.dispatch(text, history) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }?.takeIf { it.isNotBlank() && it.length <= 2_000 } ?: text
        return try {
            localAsk(ctx, dispatched, sessionId, onDelta)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val reply = OpenRouter.chat(
                history + ("user" to "O cérebro local não conseguiu executar este pedido no aparelho: \"$text\". " +
                    "Erro: ${e.message ?: "desconhecido"}. Explique em uma ou duas frases, sem fingir que executou, e sugira tentar de novo.")
            ) { onDelta(it, onlineLabel) }
            Reply(reply, onlineLabel, sessionId)
        }
    }

    /**
     * IA local picked: the phone brain answers first. If it shows nothing within
     * [LOCAL_FIRST_TIMEOUT_MS] (still starting, stuck, crashed), the online provider answers
     * instead — one reply only, the local turn is aborted so it can't answer twice — and the
     * local server is reconnected in the background for the next message.
     */
    private suspend fun localFirstAsk(
        ctx: Context,
        text: String,
        history: List<Pair<String, String>>,
        sessionId: String?,
        onDelta: (String, String) -> Unit,
    ): Reply = coroutineScope {
        val visible = CompletableDeferred<Unit>()
        var localSession: String? = sessionId
        val localJob = async {
            localAsk(
                ctx, text, sessionId,
                onDelta = onDelta, history = history,
                onVisible = { visible.complete(Unit) },
                onSession = { localSession = it },
            )
        }
        val showed = withTimeoutOrNull(LOCAL_FIRST_TIMEOUT_MS) { visible.await() } != null || localJob.isCompleted
        if (showed) {
            try {
                return@coroutineScope localJob.await()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // local showed something then died: online finishes the turn, local reconnects
                reconnectLocal()
                val reply = OpenRouter.chat(history + ("user" to text)) { onDelta(it, onlineLabel) }
                return@coroutineScope Reply(reply, onlineLabel, localSession)
            }
        }
        // too slow: block the local turn (no duplicate reply), online answers now
        localSession?.let { sid -> runCatching { Graph.chats.stop(sid) } }
        localJob.cancel()
        reconnectLocal()
        try {
            val reply = OpenRouter.chat(history + ("user" to text)) { onDelta(it, onlineLabel) }
            Reply(reply, onlineLabel, localSession)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // online also failed (offline?): give the local brain a fresh, patient try
            localAsk(ctx, text, localSession, onDelta, history)
        }
    }

    /** Brings the local server back in the background after a timeout/failure, for next time. */
    private fun reconnectLocal() {
        if (Graph.devices.isRemote) return
        Graph.scope.launch {
            repeat(3) {
                if (Graph.runtime.state.value is RuntimeState.Running) return@launch
                runCatching { Graph.runtime.startServer() }
                val up = withTimeoutOrNull(60_000) {
                    Graph.runtime.state.first { it is RuntimeState.Running }
                } != null
                if (up) return@launch
                delay(5_000)
            }
        }
    }

    /** Both brains at once: first visible answer wins, the other is cancelled/blocked. */
    private suspend fun raceAsk(
        ctx: Context,
        text: String,
        history: List<Pair<String, String>>,
        sessionId: String?,
        onDelta: (String, String) -> Unit,
    ): Reply = coroutineScope {
        val winner = CompletableDeferred<String>()
        val winnerName = java.util.concurrent.atomic.AtomicReference<String?>(null)
        fun claim(name: String): Boolean {
            if (!winnerName.compareAndSet(null, name)) return false
            winner.complete(name); return true
        }
        var localSession: String? = sessionId

        val onlineJob = async {
            try {
                val reply = OpenRouter.chat(history + ("user" to text)) { soFar ->
                    if (soFar.isNotBlank()) claim("online") // first visible answer wins
                    if (winnerName.get() == "online") onDelta(soFar, onlineLabel)
                }
                claim("online")
                Reply(reply, onlineLabel, localSession)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // online failed (offline?): only lose if the local brain can still answer
                if (!winner.isCompleted) throw e
                throw e
            }
        }
        val localJob = async {
            val reply = localAsk(
                ctx, text, sessionId, history = history,
                onDelta = { soFar, src -> if (winnerName.get() == null || winnerName.get() == "local") onDelta(soFar, src) },
                onVisible = { claim("local") }, onSession = { localSession = it },
            )
            claim("local")
            reply
        }

        // Wait for the winner, but if one brain fails before producing anything, the other goes on.
        var onlineError: Exception? = null
        var localError: Exception? = null
        while (true) {
            val who = withTimeoutOrNull(200) { winner.await() }
            if (who != null) {
                return@coroutineScope if (who == "online") {
                    // block the local brain: abort its turn so only the online reply exists
                    localSession?.let { sid -> runCatching { Graph.chats.stop(sid) } }
                    localJob.cancel()
                    try { onlineJob.await() } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        // online won the first token but then died: let the local brain finish instead
                        localAsk(ctx, text, localSession, onDelta, history)
                    }
                } else {
                    onlineJob.cancel() // cuts the OpenRouter socket (see OpenRouter.chat)
                    try { localJob.await() } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        val reply = OpenRouter.chat(history + ("user" to text)) { onDelta(it, onlineLabel) }
                        Reply(reply, onlineLabel, localSession)
                    }
                }
            }
            if (onlineJob.isCompleted && onlineError == null) {
                onlineError = runCatching { onlineJob.await() }.exceptionOrNull() as? Exception
                if (onlineError != null && localJob.isCompleted) break
            }
            if (localJob.isCompleted && localError == null) {
                localError = runCatching { localJob.await() }.exceptionOrNull() as? Exception
                if (localError != null && onlineJob.isCompleted) break
            }
            if (onlineJob.isCompleted && !localJob.isCompleted && onlineError != null) {
                // online is out; the local reply is the only one left
                return@coroutineScope localJob.await()
            }
            if (localJob.isCompleted && !onlineJob.isCompleted && localError != null) {
                return@coroutineScope onlineJob.await()
            }
        }
        throw (onlineError ?: localError ?: IllegalStateException("Nenhum cérebro respondeu. Tente de novo."))
    }

    /** The local brain: OpenCode on the phone, started on demand for device/offline work. */
    private suspend fun localAsk(
        ctx: Context,
        text: String,
        sessionId: String?,
        onDelta: (String, String) -> Unit,
        history: List<Pair<String, String>> = emptyList(),
        onVisible: () -> Unit = {},
        onSession: (String) -> Unit = {},
    ): Reply {
        if (Graph.runtime.state.value !is RuntimeState.Running && !Graph.devices.isRemote) {
            Graph.runtime.startServer()
            withTimeoutOrNull(90_000) { Graph.runtime.state.first { it is RuntimeState.Running } }
                ?: throw IllegalStateException("O cérebro local ainda está iniciando. Tente de novo em instantes.")
        }
        val id = sessionId ?: Graph.chats.createSession(CHAT_DIR.also {
            if (!Graph.devices.isRemote) Graph.paths.host(it).mkdirs()
        }).id
        onSession(id)
        val chat = Graph.chats.chat(id)
        if (chat.directory == null) chat.directory = Graph.chats.session(id)?.directory
        val beforeIds = chat.messages.mapTo(HashSet()) { it.id }
        val beforeCount = chat.messages.size
        // context sync: turns the local session never saw (answered by the online brain)
        // travel as a hidden part, so switching brains keeps the whole conversation
        val serverTexts = chat.messages.filter { !it.id.startsWith("zzzz-") }
            .flatMap { m -> m.parts.filter { it.type == "text" }.map { it.text.trim() } }.toHashSet()
        val missing = history.filter { it.second.trim() !in serverTexts }.takeLast(24)
        val contextBlock = if (missing.isEmpty()) null else buildString {
            append("Contexto da conversa até aqui (parte foi respondida pelo cérebro online da Eliane; continue daí, sem repetir):\n")
            var budget = 12_000
            for ((role, content) in missing) {
                val line = (if (role == "user") "Usuário: " else "Eliane: ") + content.take(budget) + "\n"
                append(line); budget -= line.length
                if (budget <= 0) break
            }
        }
        Graph.chats.send(ctx, id, text, emptyList(), context = contextBlock)
        // first visible local answer (text or a tool step) claims the race
        var visible = false
        var wasBusy = withTimeoutOrNull(15_000) { Graph.chats.statuses.first { it[id] != null } } != null
        val deadline = System.currentTimeMillis() + 10 * 60_000
        while (System.currentTimeMillis() < deadline) {
            if (!visible) {
                val fresh = chat.messages.filter { it.id !in beforeIds && !it.info.isUser }
                val seen = fresh.any { m -> m.parts.any { p -> (p.type == "text" && p.text.isNotBlank()) || p.type == "tool" } }
                if (seen) { visible = true; onVisible() }
                val soFar = fresh.flatMap { it.parts }.filter { it.type == "text" }.joinToString("\n\n") { it.text }
                if (soFar.isNotBlank()) onDelta(soFar, localLabel)
            }
            if (Graph.chats.statuses.value[id] != null) wasBusy = true
            val done = chat.messages.drop(beforeCount).any { !it.info.isUser && it.info.time.completed != null }
            if (done || (wasBusy && Graph.chats.statuses.value[id] == null)) break
            delay(250)
        }
        delay(300)
        val reply = chat.messages.drop(beforeCount).lastOrNull { !it.info.isUser }
            ?: chat.messages.lastOrNull { !it.info.isUser && it.id !in beforeIds }
        val answer = reply?.parts?.filter { it.type == "text" }?.joinToString("\n\n") { it.text }?.trim().orEmpty()
            .ifBlank { reply?.info?.errorMessage.orEmpty() }
        if (answer.isBlank()) throw IllegalStateException("O cérebro local não respondeu. Tente de novo.")
        reply?.let { recordOrigin(it.id, localLabel) }
        return Reply(answer, localLabel, id)
    }
}
