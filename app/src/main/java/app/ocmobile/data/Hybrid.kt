package app.ocmobile.data

import android.content.Context
import app.ocmobile.Graph
import app.ocmobile.api.MessageInfo
import app.ocmobile.api.Part
import app.ocmobile.api.TimeInfo
import app.ocmobile.api.obj
import app.ocmobile.api.str
import app.ocmobile.runtime.RuntimeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject

/**
 * Eliane's two brains in ONE chat (no separate OpenRouter screen) — ONE brain at a time.
 *
 * The brain chosen in the switch/button/command answers the whole message. No race, no
 * automatic hand-off, no silent fallback: switching happens only when the user taps the
 * brain button or sends /provedor, /trocar, /conectar. "auto" resolves once, before the
 * message starts (online when OpenRouter is connected, otherwise local) and then behaves
 * exactly like that single brain. A device/offline request while online is chosen gets a
 * plain instruction to switch to local instead of being handed over behind the scenes.
 * Nothing here starts or stops the local server except the local brain itself needing it.
 *
 * Every reply carries where it was generated ([onlineLabel] / [localLabel]), shown under it.
 */
object Hybrid {
    val onlineLabel: String get() = "Cérebro online · OpenRouter (${OpenRouter.modelName})"
    const val localLabel = "Cérebro local · no aparelho"

    /** Live brain mode for the UI: button/ring follow switches made by command too. */
    private val _mode = MutableStateFlow(Graph.prefs.brainMode)
    val modeFlow: StateFlow<String> = _mode

    data class Reply(val text: String, val source: String, val sessionId: String? = null, val spoken: String? = null)

    // Words that mean "do it on this phone / without internet": the local brain must join.
    private val DEVICE = Regex(
        """(?i)\b(offline|sem internet|sem rede|no (meu )?(celular|aparelho|dispositivo|telefone)|do (celular|aparelho|dispositivo)|arquivos?|pastas?|downloads?|terminal|comando|instalar|desinstalar|abrir o app|fecha o app|apaga|apagar|cria(r)? (um |o )?arquivo|salva(r)? (no|em)|foto|galeria|contatos?|alarme|lembrete no|lanterna|wifi|wi-fi|bluetooth|bateria|armazenamento|memória do celular|memoria do celular|executa|rodar no|script)\b"""
    )

    fun isDeviceTask(text: String): Boolean = DEVICE.containsMatchIn(text)

    private val TASKY = Regex(
        """(?i)\b(código|codigo|programa|script|arquivo|pasta|baixa|baixar|instala|instalar|cria|criar|apaga|apagar|edita|editar|corrige|corrigir|pesquisa|pesquisar|busca|buscar|procura|procurar|analisa|analisar|resume|resumir|traduz|traduzir|escreve|escrever|calcula|calcular|planeja|monta|faz um|faça um|gera|gerar|desenha|gráfico|grafico|tabela|ônibus|onibus|linha|parada|lembrete|tarefa|email|e-mail|github|site|internet|notícia|noticia|preço|preco|clima|tempo hoje)\b"""
    )

    /**
     * A short conversational message ("certo", "oi", "obrigado", a brief
     * question) that needs no tools, files or deep reasoning. These take the
     * light local path; anything task-like keeps the full agent.
     */
    fun isSimple(text: String): Boolean {
        // Light path (no tools/memory) only for greeting/confirmation: a real
        // question ("qual meu nome?", "continua daí") keeps the full agent.
        val t = text.trim().lowercase().trim('.', '!', '?', ',')
        if (t.isEmpty() || '\n' in t) return false
        return t in setOf(
            "oi", "ola", "olá", "eae", "opa", "bom dia", "boa tarde", "boa noite",
            "certo", "beleza", "ok", "okay", "sim", "nao", "não", "entendi",
            "obrigado", "obrigada", "valeu", "tchau", "ate mais", "até mais",
            "tudo bem", "como vai", "pode ser", "combinado", "perfeito", "show",
        )
    }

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
    fun historyOf(chat: Chat): List<Pair<String, String>> = chat.messages.takeLast(24).mapNotNull { m ->
        val text = BusCard.strip(
            m.parts.filter { it.type == "text" && it.raw.str("synthetic") != "true" }
                .joinToString("\n\n") { it.text }.trim(),
        )
        // cap each turn: a giant bus listing must not ride along on every message
        if (text.isBlank()) null else (if (m.info.isUser) "user" else "assistant") to text.take(if (m.info.isUser) 800 else 1_200)
    }

    /** Puts an online reply into the current chat as a normal assistant message. Main thread only. */
    fun injectAssistant(chat: Chat, text: String, source: String): ChatMessage {
        val id = "zzzz-brain-" + System.nanoTime()
        val now = System.currentTimeMillis()
        val m = ChatMessage(
            id,
            MessageInfo(
                id = id, sessionID = chat.id, role = "assistant",
                // no completed stamp while it streams: Chat.load dedupes only finished
                // live replies against the stored turns, so a partial always survives
                time = TimeInfo(created = now, completed = null),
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

    /** Stamps an injected reply finished (or failed): from here a reload may dedupe it. */
    fun finishAssistant(m: ChatMessage) {
        if (m.info.time.completed == null)
            m.info = m.info.copy(time = m.info.time.copy(completed = System.currentTimeMillis()))
    }

    /**
     * Asks Eliane once, with the single chosen brain as described above.
     * [history] is the conversation so far WITHOUT [text]; [sessionId] reuses a local session
     * (the current chat) when there is one. [onDelta] receives (text so far, source label)
     * whenever the reply text changes, only from that one brain.
     */
    suspend fun ask(
        ctx: Context,
        text: String,
        history: List<Pair<String, String>>,
        sessionId: String? = null,
        onDelta: (String, String) -> Unit = { _, _ -> },
    ): Reply {
        val reply = askInner(ctx, text, history, sessionId, onDelta)
        // stopped at the last moment: nothing is persisted, so no bubble comes back on reload
        currentCoroutineContext().ensureActive()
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
            listOf(o.optString("role"), BusCard.strip(o.optString("content")).take(2_000), o.optString("source"), o.optLong("ts").toString())
        } }.filter { it[1].isNotBlank() }
    }.getOrDefault(emptyList())

    private fun recordBrainTurn(sessionId: String, userText: String, replyText: String, source: String) {
        runCatching {
            val root = org.json.JSONObject(Graph.prefs.brainTurns.ifBlank { "{}" })
            val arr = root.optJSONArray(sessionId) ?: org.json.JSONArray()
            val now = System.currentTimeMillis()
            arr.put(org.json.JSONObject().put("role", "user").put("content", BusCard.strip(userText).take(2_000)).put("source", "").put("ts", now))
            arr.put(org.json.JSONObject().put("role", "assistant").put("content", BusCard.strip(replyText).take(2_000)).put("source", source).put("ts", now + 1))
            while (arr.length() > 80) arr.remove(0)
            root.put(sessionId, arr)
            while (root.length() > 40) root.remove(root.keys().next())
            Graph.prefs.brainTurns = root.toString()
        }
    }

    /**
     * Exclusive brain switch — the ONE path used by the brain button, the token ring and
     * /provedor, /trocar, /conectar. Turning online ON turns the local server OFF (once,
     * only if it is actually running/starting); turning local ON starts it (startServer is
     * idempotent: already running/starting = no-op). Picking the brain that is already
     * chosen changes nothing, so tapping repeatedly can never restart the server in a loop
     * (the event-stream timeout / "Stopping a server left from before" cycle).
     * Returns false when online was asked for but OpenRouter is not connected yet.
     */
    fun switchBrain(target: String): Boolean {
        if (target == "online" && !OpenRouter.connected) return false
        if (target != "local" && target != "online" && target != "auto") return false
        val effective = if (target == "auto") (if (OpenRouter.connected) "online" else "local") else target
        Graph.prefs.brainMode = target
        _mode.value = target
        // same brain again: still reconcile server state idempotently (a settings toggle
        // may have stopped/started it behind our back) — start/stop below are no-ops
        // when already in the desired state, so this can never churn or loop.
        if (effective == "online") {
            Graph.prefs.aiMode = "openrouter"
            val st = Graph.runtime.state.value
            if (!Graph.devices.isRemote && (st is RuntimeState.Running || st is RuntimeState.Starting))
                runCatching { Graph.runtime.stopServer() }
        } else {
            Graph.prefs.aiMode = "local"
            if (!Graph.devices.isRemote) {
                runCatching { Graph.runtime.startServer() }
                // switched back right after stopping: the old supervise may still be exiting
                // and swallow that start; one delayed, idempotent retry (only if still local)
                // lands it without any restart loop.
                Graph.scope.launch {
                    delay(1800)
                    if (chosenBrain() == "local" && Graph.runtime.state.value !is RuntimeState.Running && Graph.runtime.state.value !is RuntimeState.Starting)
                        runCatching { Graph.runtime.startServer() }
                }
            }
        }
        return true
    }

    /**
     * Pre-warm for the voice screen, in parallel with recognizer/TTS setup: local brain
     * chosen = start the server once now (idempotent, never a restart when already
     * running); online chosen = warm the OpenRouter connection and never touch local.
     * ElevenLabs TLS warms either way when its voice is on.
     */
    @Volatile private var lastWarmAt = 0L

    fun prewarm() {
        val now = System.currentTimeMillis()
        // A failed first start must not be locked out for a minute: while the
        // local server is not up, prewarm may retry every few seconds.
        val localDown = chosenBrain() == "local" && Graph.runtime.state.value !is RuntimeState.Running
        if (now - lastWarmAt < if (localDown) 5_000 else 60_000) return
        lastWarmAt = now
        if (chosenBrain() == "local") {
            if (!Graph.devices.isRemote && Graph.runtime.state.value !is RuntimeState.Running)
                runCatching { Graph.runtime.startServer() }
        } else {
            Graph.scope.launch { runCatching { OpenRouter.warm() } }
        }
        if (ElevenLabs.enabled) Graph.scope.launch { runCatching { ElevenLabs.warm() } }
    }

    /** The single brain that will answer the next message: "local" or "online". */
    fun chosenBrain(): String = when (Graph.prefs.brainMode) {
        "local" -> "local"
        "online" -> "online"
        else -> if (OpenRouter.connected) "online" else "local" // auto: resolved once, then one brain only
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
        return when (chosenBrain()) {
            "local" -> localAsk(ctx, text, sessionId, onDelta, history)
            else -> {
                if (!OpenRouter.connected) {
                    val msg = "O cérebro online não está conectado. Conecte a OpenRouter em Configurações → OpenRouter, " +
                        "ou troque para a IA local no botão de cérebro (ou /provedor)."
                    onDelta(msg, onlineLabel); return Reply(msg, onlineLabel, sessionId)
                }
                if (isDeviceTask(text)) {
                    val msg = "Isso mexe no aparelho, e quem faz é a IA local. Troque para ela no botão de cérebro " +
                        "acima do campo de mensagem (ou mande /provedor) e peça de novo — o contexto da conversa vai junto."
                    onDelta(msg, onlineLabel); return Reply(msg, onlineLabel, sessionId)
                }
                val reply = OpenRouter.chat(history + ("user" to text)) { onDelta(it, onlineLabel) }
                Reply(reply, onlineLabel, sessionId)
            }
        }
    }

    // A local session can vanish under a chat (deleted in the drawer, server DB
    // reset, "Session not found" / Drizzle insert-part failure). Remember the
    // replacement so the same screen keeps talking in the new session instead
    // of recreating (and failing) on every message.
    private val sessionAliases = java.util.concurrent.ConcurrentHashMap<String, String>()

    // Context turns already injected into a session. Bus/online replies never
    // land in the server session, so without this the same giant context block
    // was re-sent (and re-read by the model) on EVERY local message.
    private val injectedContext = java.util.concurrent.ConcurrentHashMap<String, MutableSet<Int>>()

    private fun contextKey(role: String, content: String) = (role + "\u0000" + content).hashCode()

    fun resolveSession(id: String?): String? {
        var cur = id ?: return null
        repeat(4) { cur = sessionAliases[cur] ?: return cur }
        return cur
    }

    private fun isDeadSession(e: Throwable): Boolean {
        val m = (e.message ?: "") + " " + (e.cause?.message ?: "")
        return m.contains("Session not found", true) || m.contains("session_not_found", true) ||
            m.contains("EffectDrizzleQueryError", true) || m.contains("insert into \"part\"", true) ||
            m.contains("no such session", true)
    }

    /** The local brain: OpenCode on the phone, started on demand for device/offline work. */
    private suspend fun localAsk(
        ctx: Context,
        text: String,
        sessionId: String?,
        onDelta: (String, String) -> Unit,
        history: List<Pair<String, String>> = emptyList(),
    ): Reply {
        val resolved = resolveSession(sessionId)
        // Known-dead id (deleted while this screen stayed open): go straight to
        // a fresh session with the visible history as context, no failed send.
        val knownDead = resolved != null && Graph.chats.loaded.value &&
            Graph.chats.session(resolved) == null && !Graph.devices.isRemote
        return try {
            localAskOnce(ctx, text, if (knownDead) null else resolved, onDelta, history)
                .also { r -> if (sessionId != null && r.sessionId != null && r.sessionId != sessionId) sessionAliases[sessionId] = r.sessionId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // fresh-session retry only when the send never started; if the
            // provider was busy/queued/limited, a fresh session hits the same
            // wall and just doubles the "thinking" wait
            val noReply = isSimple(text) && (e.message ?: "").contains("não começou")
            // A limit must never be retried in a fresh session: same capped
            // provider, another long wait. The notice card offers the choice.
            if ((e.message ?: "").contains("Limite grátis")) throw e
            if (!isDeadSession(e) && !noReply) throw e
            // Recover once (dead session or stuck/no-reply turn), compact context
            // only, in a fresh session: conversation on screen is kept,
            // the broken server session is abandoned, never shown as a stack trace.
            val fresh = localAskOnce(ctx, text, null, onDelta, history.takeLast(8))
            if (sessionId != null && fresh.sessionId != null) sessionAliases[sessionId] = fresh.sessionId
            fresh
        }
    }

    /** Drops repeated tool narration ("vou conferir…", "vou verificar…") and duplicate lines. */
    private fun cleanNarration(text: String): String {
        val seenNarration = HashSet<String>()
        val out = mutableListOf<String>()
        for (line in text.lines()) {
            val key = line.trim().lowercase()
            if (key.isBlank()) { if (out.lastOrNull()?.isNotBlank() == true) out.add(line); continue }
            val narration = Regex("^(vou|deixa eu|agora vou|primeiro vou)\\b.*\\b(conferir|verificar|checar|olhar|buscar|procurar|consultar)\\b")
                .containsMatchIn(key)
            if (narration && !seenNarration.add(key.take(48))) continue
            if (out.lastOrNull()?.trim()?.lowercase() == key) continue
            out.add(line)
        }
        return out.joinToString("\n").trim()
    }

    private suspend fun localAskOnce(
        ctx: Context,
        text: String,
        sessionId: String?,
        onDelta: (String, String) -> Unit,
        history: List<Pair<String, String>> = emptyList(),
        onVisible: () -> Unit = {},
        onSession: (String) -> Unit = {},
    ): Reply {
        val turnT0 = System.currentTimeMillis()
        if (Graph.runtime.state.value !is RuntimeState.Running && !Graph.devices.isRemote) {
            // Wait only for the start that is actually needed, retry the start
            // once if it crashed, then fail clearly instead of hanging.
            Graph.runtime.startServer()
            var up = withTimeoutOrNull(30_000) { Graph.runtime.state.first { it is RuntimeState.Running || it is RuntimeState.Crashed } }
            if (up !is RuntimeState.Running) {
                Graph.runtime.startServer()
                up = withTimeoutOrNull(25_000) { Graph.runtime.state.first { it is RuntimeState.Running } }
            }
            if (up !is RuntimeState.Running) throw IllegalStateException(
                "O servidor local não iniciou (${Graph.runtime.state.value.javaClass.simpleName}). " +
                "Veja Configurações → Servidor local → Log, ou troque para o online em /provedor.")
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
        val serverTexts = chat.messages.takeLast(40).filter { !it.id.startsWith("zzzz-") }
            .flatMap { m -> m.parts.filter { it.type == "text" }.map { BusCard.strip(it.text).trim() } }.toHashSet()
        // Compact + stripped: a bus-card payload or a giant answer in this hidden
        // part is what broke the server insert (Drizzle part) after bus replies.
        val simple = isSimple(text)
        val already = injectedContext.getOrPut(id) { java.util.Collections.synchronizedSet(HashSet()) }
        // "certo" after a bus answer needs no context at all: inheriting the
        // bus listing/card context only makes the free model think longer
        val missing = if (simple) emptyList() else history.map { it.first to BusCard.strip(it.second).trim().take(700) }
            .filter { it.second.isNotBlank() && it.second !in serverTexts && contextKey(it.first, it.second) !in already }
            .distinctBy { it.first to it.second }.takeLast(8)
        val codingBrief = if (text.trim().lowercase().startsWith("/codar"))
            "Tarefa de código no aparelho (Eliane): trabalhe no workspace/projeto atual, use a equipe de agentes " +
                "se estiver ativa, terminal e git do Ubuntu local, rode testes/lint quando existirem e reporte o que " +
                "passou/falhou sem inventar. Para mexer em outros apps use as ferramentas phone_* (phone_screen antes/depois, " +
                "confirmação do usuário em ação sensível é obrigatória e cancelamento é final). Não prometa compilar APK " +
                "pesado no celular: prepare o código e, se houver workflow do GitHub, deixe pronto para Run workflow. " +
                "Relatório final curto: arquivos mudados, testes, commit/workflow e próximo passo."
            else null
        val contextBlock = if (missing.isEmpty() && codingBrief == null) null else buildString {
            codingBrief?.let { append(it).append("\n") }
            if (missing.isNotEmpty()) append("Contexto da conversa até aqui (continue daí, sem repetir):\n")
            var budget = 3_500
            for ((role, content) in missing) {
                val line = (if (role == "user") "Usuário: " else "Eliane: ") + content.take(budget) + "\n"
                append(line); budget -= line.length
                if (budget <= 0) break
            }
        }
        // Only a turn already known stuck in a limit retry is cut. A legitimately
        // busy task keeps running and this message queues behind it, as before.
        if (Graph.chats.limitNotices.value.containsKey(id)) {
            runCatching { withTimeoutOrNull(3_000) { Graph.chats.stop(id) } }
            withTimeoutOrNull(3_000) { Graph.chats.statuses.first { it[id] == null } }
        }
        Graph.chats.send(ctx, id, text, emptyList(), context = contextBlock, light = simple)
        missing.forEach { already.add(contextKey(it.first, it.second)) }
        val sentAt = System.currentTimeMillis()
        var visible = false
        var firstVisibleAt = 0L
        fun timedLabel() = if (firstVisibleAt == 0L) localLabel else
            "$localLabel · início ${(sentAt - turnT0) / 1000}s · 1º texto ${(firstVisibleAt - sentAt) / 1000}s"
        var lastEmitted = ""
        // Never wait here: a fast reply may never show a busy status, and waiting
        // for one held the answer back. The loop below watches status live.
        var wasBusy = Graph.chats.statuses.value[id] != null
        var lastChangeAt = System.currentTimeMillis()
        var lastShape = ""
        // Simple chat keeps a short total cap. A real task may legitimately run for
        // minutes (tools, code): it is cut only after 90 s with no visible change,
        // never merely for crossing a total-time line while still working.
        var deadline = System.currentTimeMillis() + if (simple) 45_000 else 90_000
        while (System.currentTimeMillis() < deadline) {
            val fresh = chat.messages.drop(beforeCount).filter { !it.info.isUser }
            if (!visible && fresh.any { m -> m.parts.any { p -> (p.type == "text" && p.text.isNotBlank()) || p.type == "tool" } }) {
                visible = true; firstVisibleAt = System.currentTimeMillis(); onVisible()
                if (simple) deadline = firstVisibleAt + 30_000 // first text landed: let it finish
            }
            // stream the whole time, not only until the first visible chunk: every
            // change of the text so far goes out, so voice/home never freeze mid-reply
            val soFar = cleanNarration(fresh.flatMap { it.parts }.filter { it.type == "text" }.joinToString("\n\n") { it.text })
            if (soFar.isNotBlank() && soFar != lastEmitted) { lastEmitted = soFar; onDelta(soFar, timedLabel()) }
            val shape = soFar.length.toString() + ":" + fresh.flatMap { it.parts }.count { it.type == "tool" }
            if (shape != lastShape) {
                lastShape = shape; lastChangeAt = System.currentTimeMillis()
                if (!simple) deadline = lastChangeAt + 90_000
            }
            val busy = Graph.chats.statuses.value[id] != null
            if (busy) wasBusy = true
            if (Graph.chats.limitNotices.value.containsKey(id)) throw IllegalStateException(
                "Limite grátis do modelo local acabou. Parei o turno para não ficar trabalhando à toa — sua mensagem ficou preservada. Toque em Opções gratuitas para trocar de modelo e reenviar, ou use o cérebro online em /provedor.")
            // never became busy and nothing arrived: the send died silently — fail in
            // ~90s with a spoken error instead of Thinking for the full 15 minutes
            // First-text grace depends on what the server says: busy/retry =
            // provider queue or free limit (a slow free model gets real time,
            // then a clear limit/queue error, no fresh-session retry into the
            // same wall); never busy = the send died, fail fast and recover once.
            val firstTextLimit = when {
                busy && simple -> 35_000L
                busy -> 60_000L
                simple -> 15_000L
                else -> 25_000L
            }
            if (!visible && System.currentTimeMillis() - sentAt > firstTextLimit) {
                runCatching { withTimeoutOrNull(3_000) { Graph.chats.stop(id) } }
                throw IllegalStateException(
                    if (busy) "O modelo local não devolveu nem o primeiro texto — causa provável: limite grátis acabado ou fila do provedor (Big Pickle/modelo free). Parei esse turno, sua mensagem ficou preservada: toque em Opções gratuitas para trocar de modelo, ou use o cérebro online em /provedor."
                    else "O cérebro local não começou esse turno (servidor/sessão sem retorno). Vou tentar uma vez em sessão nova."
                )
            }
            // Tool loop guard: many tool steps with no final answer = stop, keep partial.
            val toolSteps = fresh.flatMap { it.parts }.count { it.type == "tool" }
            if (toolSteps >= 30 && System.currentTimeMillis() - lastChangeAt > 45_000) break
            // a completed message is not the end while the session is still busy (tool
            // steps / follow-up messages may still come): only finish once it is idle
            val done = chat.messages.drop(beforeCount).any { !it.info.isUser && it.info.time.completed != null }
            if (!busy && (done || wasBusy)) break
            // Answer complete and unchanged for 6s but status never went idle:
            // end the turn instead of "Trabalhando" minutes after the full reply.
            val toolRunning = fresh.flatMap { it.parts }.any { part ->
                part.type == "tool" && part.raw.obj("state")?.str("status") in setOf("running", "pending")
            }
            if (done && !toolRunning && soFar.isNotBlank() && System.currentTimeMillis() - lastChangeAt > 6_000) {
                runCatching { withTimeoutOrNull(3_000) { Graph.chats.stop(id) } }
                break
            }
            delay(if (visible) 50 else 16) // first visible text fast, then relax
        }
        val reply = chat.messages.drop(beforeCount).lastOrNull { !it.info.isUser }
            ?: chat.messages.lastOrNull { !it.info.isUser && it.id !in beforeIds }
        // a server/model error is a failure, never the answer text
        reply?.info?.errorMessage?.takeIf { it.isNotBlank() }?.let {
            val dead = it.contains("Session not found", true) || it.contains("EffectDrizzle", true) ||
                it.contains("insert into", true)
            throw IllegalStateException(
                when {
                    dead -> "Session not found" // recovered by localAsk wrapper, never shown
                    Limits.isLimit(null, it) -> "Limite grátis do modelo local acabou. Sua mensagem ficou preservada — toque em Opções gratuitas para trocar de modelo e reenviar, ou use o cérebro online em /provedor."
                    else -> "O cérebro local falhou: ${it.lineSequence().first().trim().take(240)}"
                },
            )
        }
        // last chunk may have landed during the settle delay above; the spoken answer
        // is every fresh message, not only the last one
        val timedOut = System.currentTimeMillis() >= deadline && Graph.chats.statuses.value[id] != null
        if (timedOut) runCatching { withTimeoutOrNull(3_000) { Graph.chats.stop(id) } }
        // Final text is the server's answer verbatim: cleanNarration is only for
        // the provisional stream, never for what gets saved/shown as the reply.
        val finalText = (chat.messages.drop(beforeCount).filter { !it.info.isUser }
            .flatMap { it.parts }.filter { it.type == "text" }.joinToString("\n\n") { it.text })
        val answer = (finalText.trim() + if (timedOut && finalText.isNotBlank())
            "\n\n(Parei esse turno porque demorou demais — isso é a resposta parcial. Peça para continuar ou tente de novo.)" else "").ifBlank {
            reply?.parts?.filter { it.type == "text" }?.joinToString("\n\n") { it.text }?.trim().orEmpty()
        }
        if (answer.isBlank()) throw IllegalStateException(
            if (timedOut) "O cérebro local demorou demais e parei esse turno para não travar o chat. Tente de novo ou troque para o online em /provedor."
            else "O cérebro local não respondeu. Tente de novo.")
        if (finalText.isNotBlank() && finalText != lastEmitted) onDelta(finalText, timedLabel())
        reply?.let { recordOrigin(it.id, timedLabel()) }
        return Reply(answer, timedLabel(), id)
    }
}
