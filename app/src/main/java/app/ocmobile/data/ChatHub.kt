package app.ocmobile.data

import android.content.Context
import android.net.Uri
import app.ocmobile.Graph
import app.ocmobile.api.EventHub
import app.ocmobile.api.OcJson
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.api.PermissionReq
import app.ocmobile.api.QuestionReq
import app.ocmobile.api.Session
import app.ocmobile.api.obj
import app.ocmobile.api.parsePermission
import app.ocmobile.api.parseQuestion
import app.ocmobile.api.str
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Session list, statuses, permission requests and open chats: everything that comes over SSE. */
class ChatHub(private val api: OpenCodeApi, private val events: EventHub, private val prefs: Prefs) {
    private val all = MutableStateFlow<Map<String, Session>>(emptyMap())
    val sessions = MutableStateFlow<List<Session>>(emptyList())
    val statuses = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Text to put in the input when the chat opens (for example "/skill "). */
    val drafts = mutableMapOf<String, String>()
    fun draft(id: String, text: String) { drafts[id] = text }
    val permissions = MutableStateFlow<List<PermissionReq>>(emptyList())
    val questions = MutableStateFlow<List<QuestionReq>>(emptyList())
    private val QUESTION_WAIT = 10 * 60_000L
    val loaded = MutableStateFlow(false)
    /** Why sessions are retrying: free-tier limit, provider error and so on. */
    val retries = MutableStateFlow<Map<String, RetryInfo>>(emptyMap())
    /** Free-limit notice kept after the turn is stopped, until the user chooses what to do. */
    val limitNotices = MutableStateFlow<Map<String, RetryInfo>>(emptyMap())
    private val limitStoppedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val retrySince = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun dismissLimit(id: String) { limitNotices.update { it - id } }
    private fun stopForLimit(id: String, info: RetryInfo) {
        retrySince.remove(id)
        limitNotices.update { it + (id to info) }
        retries.update { it - id }
        statuses.update { it - id }
        saveBusy()
        val now = System.currentTimeMillis()
        if (now - (limitStoppedAt[id] ?: 0L) < 5_000) return
        limitStoppedAt[id] = now
        stoppedAt[id] = now
        Graph.scope.launch { runCatching { api.abort(id, session(id)?.directory) } }
    }

    /** A sent message the agent never started on: no work, no reply. What was typed comes back for "Send again". */
    class Stall(val text: String, val atts: List<Attachment>, val error: String?)
    val stalled = MutableStateFlow<Map<String, Stall>>(emptyMap())
    private val lastError = HashMap<String, String>()
    private val cutForSend = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** OpenCode's word for a turn that was cut off, not failed. */
    /** Replies sent on again after the provider cut them off, per chat, since the user's last message. */
    private val continued = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** The provider dropped the reply midway (a reseller's "stream interrupted"), not a failure of the request. */
    fun isCutOff(msg: String) = msg.lowercase().let { it.contains("stream_interrupted") || it.contains("stream interrupted") || it.contains("поток прерван") } // i18n-ignore

    /**
     * Picks the task up where the cut-off reply stopped, by sending "continue" the way a person would: the steps
     * already done stay (sending the message again would undo them). Three times at most per message, so a
     * provider that keeps cutting off doesn't burn the balance in a loop. Off in Settings.
     */
    private fun autoContinue(id: String): Boolean {
        val n = continued[id] ?: 0
        if (!prefs.autoContinue || n >= 3) return false
        continued[id] = n + 1
        val lastUserId = chats[id]?.messages?.lastOrNull { it.info.isUser }?.id
        Graph.scope.launch {
            kotlinx.coroutines.withTimeoutOrNull(15_000) { statuses.first { it[id] == null } }
            delay(2000)
            // A newer user message supersedes the cut-off turn: never inject
            // "continue" into the new conversation turn.
            if (chats[id]?.messages?.lastOrNull { it.info.isUser }?.id != lastUserId) return@launch
            runCatching { send(Graph.app, id, I18n.t("Continue from where you stopped."), emptyList(), internal = true) }
                .onFailure { toasts.tryEmit(it.message ?: "Couldn't send again") }
        }
        return true
    }

    private fun isInterrupt(msg: String) = msg.contains("interrupted", ignoreCase = true) || msg.contains("aborted", ignoreCase = true)

    /** A server error as one line a person can read: no stack trace, and the cut-off case in plain words. */
    private fun readable(msg: String): String = when {
        msg.contains("All fibers interrupted") -> "The server cut the reply off. Send the message again." // i18n-ignore
        // Server internals are not an answer: session gone / DB insert failure
        // reads as a recoverable hiccup, never a stack trace in the chat.
        msg.contains("Session not found", true) || msg.contains("EffectDrizzle", true) ||
            msg.contains("insert into \"part\"", true) ->
            "A sessão local foi recriada. Envie de novo que eu continuo daqui."
        else -> msg.removePrefix("Error: ").lineSequence().first().trim().take(240) // i18n-ignore
    }
    val toasts = MutableSharedFlow<String>(extraBufferCapacity = 8)

    private val chats = HashMap<String, Chat>()

    /** Tasks cut off when the server stopped: the chat offers to continue or cancel. */
    val interrupted = MutableStateFlow(prefs.interruptedIds.split(',').filter { it.isNotBlank() }.toSet())

    private fun saveBusy() { prefs.busyIds = statuses.value.filterValues { it != "idle" }.keys.joinToString(",") }

    fun dismissInterrupted(id: String) {
        interrupted.update { it - id }
        prefs.interruptedIds = interrupted.value.joinToString(",")
    }

    suspend fun resumeInterrupted(ctx: android.content.Context, id: String) {
        dismissInterrupted(id)
        send(ctx, id, I18n.t("The server was stopped in the middle of your last task. Check what is already done and continue from where you stopped."), emptyList())
    }

    /** Was busy before the stop and is idle now: if the last reply is unfinished or cut off, it was interrupted. */
    private suspend fun findInterrupted(nowBusy: Set<String>) {
        val was = prefs.busyIds.split(',').filter { it.isNotBlank() }.toSet()
        val found = was.filter { it !in nowBusy && it in all.value && !isIncognito(it) }.filter { id ->
            val last = runCatching { api.messages(id, session(id)?.directory, 4) }.getOrNull()?.lastOrNull { !it.info.isUser }?.info
            last == null || last.time.completed == null || last.error != null
        }
        if (found.isNotEmpty()) {
            interrupted.update { it + found }
            prefs.interruptedIds = interrupted.value.joinToString(",")
            // long tasks (#19): picked up again by themselves when the server is back, if you allowed it
            if (prefs.autoResume) found.forEach { id -> runCatching { resumeInterrupted(Graph.app, id) } }
        }
    }

    fun start() {
        // Incognito sessions don't survive a restart: leftovers are deleted on start. Only the ones from before:
        // read after the pause, the list took an anonymous chat started in those seconds too ("Session not found")
        val leftovers = incognitoSet()
        Graph.scope.launch {
            delay(4000)
            leftovers.forEach { id -> runCatching { dropIncognito(id) } }
        }
        // Device switch (Remote control): everything tied to the previous server is reset.
        Graph.scope.launch {
            Graph.devices.activeId.drop(1).collect {
                chats.clear(); all.value = emptyMap(); sessions.value = emptyList(); statuses.value = emptyMap()
                permissions.value = emptyList(); questions.value = emptyList(); retries.value = emptyMap(); limitNotices.value = emptyMap(); loaded.value = false
            }
        }
        Graph.scope.launch { events.events.collect(::handle) }
        Graph.scope.launch {
            events.generation.collect { g ->
                if (g > 0) {
                    refreshSessions()
                    chats.values.forEach { c -> launch { c.load() } }
                }
            }
        }
    }

    fun session(id: String): Session? = all.value[id]

    /** All known sessions, including child ones (team helpers). */
    val allSessions: kotlinx.coroutines.flow.StateFlow<Map<String, Session>> get() = all

    /** Child sessions of [id]: helpers the main agent started with the task tool. */
    fun children(id: String): List<Session> = all.value.values.filter { it.parentID == id }.sortedBy { it.time.created }

    fun chat(id: String): Chat = chats.getOrPut(id) {
        Chat(id, api).also { it.directory = session(id)?.directory }
    }

    fun forget(id: String) { chats.remove(id) }

    /**
     * A regular chat's own folder, /root/chats/<id>: its uploads and the files the agent makes for it, so chats
     * no longer share one uploads and one outbox folder (asked in issue #30). Null for code sessions, which work in
     * their project, and for a remote computer, whose disk the phone can't arrange.
     */
    fun workspace(id: String): String? {
        if (Graph.devices.isRemote) return null
        val s = session(id) ?: return null
        if (!isChat(s)) return null
        return "$CHAT_DIR/$id".also { Graph.paths.host("$it/outbox").mkdirs() }
    }

    /** The chat's folder goes with the chat. */
    private fun dropWorkspace(id: String, dir: String?) {
        if (Graph.devices.isRemote || dir?.trimEnd('/') != CHAT_DIR || id.isBlank() || '/' in id) return
        // without following links: an agent may have linked a project folder in there
        runCatching { app.ocmobile.runtime.Storage.deleteTree(Graph.paths.host("$CHAT_DIR/$id")) }
    }

    @Volatile private var lastRefreshSessionsAt = 0L

    suspend fun refreshSessions() {
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastRefreshSessionsAt < 5_000 && sessions.value.isNotEmpty()) return
        lastRefreshSessionsAt = nowMs
        try {
            // OpenCode answers per project: without a folder it leaves out the sessions of git repositories
            // (each repo is a project of its own), so every project is also asked by its folder
            val repos = runCatching { api.projects() }.getOrNull().orEmpty()
                .mapNotNull { (it as? JsonObject)?.str("worktree") }.filter { it != "/" }.distinct().take(24)
            // the chats by themselves: asked together with the helpers, a busy agent's helpers filled the 500 and
            // older chats dropped off the list as if deleted. The recent ones with helpers are for showing those.
            // In parallel, not in series: up to ~50 localhost calls back-to-back on
            // every stream reconnect competed with the reply the user was waiting for.
            val list = coroutineScope {
                val jobs = listOf(
                    async { runCatching { api.listSessions(limit = 500, roots = true) }.getOrDefault(emptyList()) },
                    async { runCatching { api.listSessions(limit = 300) }.getOrDefault(emptyList()) },
                ) + repos.map { d -> async {
                    runCatching { api.listSessions(directory = d, limit = 500, roots = true) + api.listSessions(directory = d, limit = 100) }.getOrDefault(emptyList())
                } }
                jobs.awaitAll().flatten().distinctBy { it.id }
            }
            all.value = list.associateBy { it.id }
            publish()
            loaded.value = true
            // fetch what's waiting for an answer in every project that has sessions
            val dirs = list.map { it.directory }.distinct().take(12)
            val perms = ArrayList<PermissionReq>()
            val qs = ArrayList<QuestionReq>()
            val st = HashMap<String, String>()
            coroutineScope {
                dirs.map { d -> async {
                    Triple(
                        runCatching { api.permissions(d) }.getOrDefault(emptyList()),
                        runCatching { api.questions(d) }.getOrDefault(emptyList()),
                        runCatching { api.statuses(d) }.getOrDefault(emptyMap()),
                    )
                } }.awaitAll().forEach { (p2, q2, s2) ->
                    perms += p2; qs += q2
                    s2.forEach { (k, v) -> v.str("type")?.takeIf { it != "idle" }?.let { t -> st[k] = t } }
                }
            }
            val (auto, manual) = perms.partition { autoAllows(it.permission) }
            permissions.value = manual
            auto.forEach { r -> Graph.scope.launch { runCatching { api.replyPermission(r.id, session(r.sessionID)?.directory, "once") } } }
            questions.value = qs
            findInterrupted(st.keys)
            statuses.value = st
            saveBusy()
        } catch (_: Exception) { }
    }

    fun incognitoSet(): Set<String> = prefs.incognitoIds.split(',').filter { it.isNotBlank() }.toSet()
    fun markIncognito(id: String) { prefs.incognitoIds = (incognitoSet() + id).joinToString(",") }
    fun isIncognito(id: String) = id in incognitoSet()

    /** How many chat screens show each session: a screen can be shown twice for a moment (a swipe back, a transition). */
    val viewers = HashMap<String, Int>()

    /**
     * The chat is on the screen now. Counted by its open screens, not by [viewing]: with two copies of a chat
     * composed at once (the back gesture shows the screen underneath) one leaving cleared [viewing] while you
     * still looked at it, and the reply then came with a banner and an unread dot.
     */
    fun onScreen(id: String) = foreground && ((viewers[id] ?: 0) > 0 || viewing == id)

    /** The last screen of an incognito chat closed: delete it, unless a screen shows it again by then. */
    fun leaveIncognito(id: String) {
        Graph.scope.launch {
            delay(1500)
            if ((viewers[id] ?: 0) == 0 && isIncognito(id)) dropIncognito(id)
        }
    }

    /** Deletes an incognito session and forgets it. */
    suspend fun dropIncognito(id: String) {
        val dir = session(id)?.directory
        runCatching { api.deleteSession(id, dir) }
        dropWorkspace(id, dir)
        prefs.incognitoIds = (incognitoSet() - id).joinToString(",")
        chats.remove(id)
        all.update { it - id }
        publish()
    }

    /** Something that can be taken back for a few seconds: the bar at the bottom shows [text] and "Undo". */
    class Undo(val text: String, val undo: () -> Unit, val id: Long = System.nanoTime())
    val undo = MutableStateFlow<Undo?>(null)
    private val leaving = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Sessions deleted (drawer, recents, this chat, server event): screens that
     *  stay open on one must show the deleted-chat popup instead of sending into
     *  a dead session. Undo / reappearing clears it. */
    val deleted = MutableStateFlow<Set<String>>(emptySet())
    fun isDeleted(id: String): Boolean = id in deleted.value || id in leaving

    /**
     * Deletes chats the way a phone app should: they disappear at once, and for four seconds "Undo" brings
     * them back. Only after that are they removed on the server, so nothing is lost by a slip of the finger.
     */
    fun deleteWithUndo(ids: List<String>) {
        if (ids.isEmpty()) return
        val dirs = ids.associateWith { session(it)?.directory }
        leaving += ids; publish()
        var undone = false
        deleted.update { it + ids.toSet() }
        val u = Undo(if (ids.size == 1) "Chat deleted" else "${ids.size} chats deleted",
            { undone = true; leaving -= ids.toSet(); deleted.update { d -> d - ids.toSet() }; publish() })
        undo.value = u
        Graph.scope.launch {
            delay(4200)
            if (undo.value === u) undo.value = null
            if (undone) return@launch
            ids.forEach { id -> runCatching { api.deleteSession(id, dirs[id]) }; dropWorkspace(id, dirs[id]); forget(id) }
            leaving -= ids.toSet()
            refreshSessions()
        }
    }

    private fun publish() {
        val hidden = incognitoSet() + leaving
        sessions.value = all.value.values
            .filter { it.parentID == null && it.time.archived == null && it.id !in hidden }
            .sortedByDescending { it.time.updated }
    }

    private fun upsert(s: Session) {
        if (s.id !in leaving) deleted.update { it - s.id }
        all.update { it + (s.id to s) }
        chats[s.id]?.directory = s.directory
        publish()
    }

    private fun handle(e: EventHub.Event) {
        val p = e.props
        // the app's own sessions (a chess move, a level test) stay out of the chats and the notification
        if ((e.type == "session.created" || e.type == "session.updated") && HiddenSessions.claim(p.obj("info"), "/tmp")) return
        if (HiddenSessions.has(p.str("sessionID") ?: p.obj("info")?.str("sessionID") ?: p.obj("part")?.str("sessionID") ?: p.obj("info")?.str("id"))) return
        when (e.type) {
            "session.created", "session.updated" -> p.obj("info")?.let {
                runCatching { OcJson.decodeFromJsonElement(Session.serializer(), it) }.getOrNull()?.let(::upsert)
            }
            "session.deleted" -> p.obj("info")?.str("id")?.let { id ->
                deleted.update { it + id }; all.update { it - id }; publish()
            }
            "session.status" -> {
                val id = p.str("sessionID") ?: return
                val t = p.obj("status")?.str("type") ?: return
                val was = statuses.value[id]
                statuses.update { if (t == "idle") it - id else it + (id to t) }
                saveBusy()
                if (t != "idle" && id in interrupted.value) dismissInterrupted(id)
                if (t == "idle" && was != null) finished(id)
                val st = p.obj("status")
                if (t == "retry" && st != null) {
                    val a = st.obj("action")
                    val msg = st.str("message") ?: "Retrying…"
                    val nextAt = st.str("next")?.toLongOrNull()
                    val now = System.currentTimeMillis()
                    val longWait = nextAt != null && nextAt - now > 5 * 60_000L
                    val since = retrySince.getOrPut(id) { now }
                    val hardLimit = Regex("(?i)free (tier|usage|plan)|usage limit|daily limit|quota|insufficient.*credit|limit (reached|exceeded)|exceeded.*limit").containsMatchIn(msg)
                    val capped = when {
                        msg.contains("Free usage", ignoreCase = true) || hardLimit -> prefs.providerId
                        msg.contains(ToolCallFix.COPILOT_CAPPED) && prefs.providerId == FreeModels.COPILOT_ID -> FreeModels.COPILOT_ID
                        // A short 429/rate-limit retry is normal provider behaviour and
                        // must keep retrying; a long wait, or 90 s of limit retries with
                        // no first text, is the used-up allowance: stop and offer a way out
                        // instead of "thinking" forever behind the provider queue.
                        (longWait || now - since > 90_000L) && Limits.isLimit(null, msg) -> prefs.providerId
                        else -> null
                    }
                    val info = RetryInfo(msg, a?.str("label"), a?.str("link"), a?.str("title"), st.str("next")?.toLongOrNull(), capped)
                    // A used-up free allowance is not a reason to keep the turn
                    // "working" until the next retry (often an hour away), and
                    // switching models is the user's choice: stop now, keep the
                    // notice and the message, let them pick free/online/stop.
                    if (capped != null) stopForLimit(id, info) else retries.update { it + (id to info) }
                } else { retrySince.remove(id); retries.update { it - id } }
            }
            "session.idle" -> p.str("sessionID")?.let { id -> val was = statuses.value[id]; retrySince.remove(id); statuses.update { it - id }; saveBusy(); if (was != null) finished(id) }
            "permission.asked" -> {
                val r = parsePermission(p)
                // the mode already allows this: answer ourselves, don't bother the user (old sessions, agent rules)
                if (autoAllows(r.permission)) {
                    val dir = e.directory ?: session(r.sessionID)?.directory
                    Graph.scope.launch { runCatching { api.replyPermission(r.id, dir, "once") }.onFailure { permissions.update { l -> l.filterNot { it.id == r.id } + r } } }
                } else permissions.update { l -> l.filterNot { it.id == r.id } + r }
            }
            "permission.replied" -> p.str("requestID")?.let { rid -> permissions.update { l -> l.filterNot { it.id == rid } } }
            "question.asked" -> {
                val q = parseQuestion(p)
                questions.update { l -> l.filterNot { it.id == q.id } + q }
                autoAnswer(q, e.directory)
            }
            "question.replied", "question.rejected" -> p.str("requestID")?.let { rid -> questions.update { l -> l.filterNot { it.id == rid } } }
            "session.error" -> {
                if (p.obj("error")?.str("name") == "MessageAbortedError" || p.str("sessionID")?.let(::stoppedByHand) == true) return
                val msg = p.obj("error")?.obj("data")?.str("message") ?: p.obj("error")?.str("name")
                if (msg != null) p.str("sessionID")?.let { lastError[it] = msg }
                // the app itself cut the old turn to send a new message: the interruption is ours, not a failure
                // (if it took the new message with it, the "reply didn't start" card says so)
                if (p.str("sessionID")?.let { cutForSend[it]?.let { t -> System.currentTimeMillis() - t < 10_000 } } == true && msg?.let(::isInterrupt) != false) return
                val cut = p.str("sessionID")
                if (cut != null && msg != null && isCutOff(msg) && autoContinue(cut)) { toasts.tryEmit(I18n.t("The provider cut the reply off, continuing")); return }
                val sid = p.str("sessionID")
                val capped = when {
                    msg?.contains("Free usage", ignoreCase = true) == true -> prefs.providerId
                    msg?.contains(ToolCallFix.COPILOT_CAPPED) == true && prefs.providerId == FreeModels.COPILOT_ID -> FreeModels.COPILOT_ID
                    msg != null && Regex("(?i)free (tier|usage|plan)|usage limit|daily limit|quota|insufficient.*credit|rate.?limit|too many requests|\\b429\\b|limit (reached|exceeded)|exceeded.*limit").containsMatchIn(msg) -> prefs.providerId
                    else -> null
                }
                if (sid != null && msg != null && capped != null) {
                    stopForLimit(sid, RetryInfo(msg, null, null, null, null, capped))
                    return
                }
                if (msg != null) toasts.tryEmit(readable(msg))
                if (foreground) {
                    // a double knock for a failed reply, unlike the single tick of a finished one
                    Haptics.error()
                }
                app.ocmobile.ui.components.MascotSignals.outcome = app.ocmobile.ui.components.Outcome(ok = false, sessionId = p.str("sessionID"))
            }
            else -> {
                val sid = p.str("sessionID") ?: p.obj("info")?.str("sessionID") ?: p.obj("part")?.str("sessionID")
                if (sid != null) chats[sid]?.onEvent(e.type, p)
            }
        }
    }

    // ---------- sending ----------

    /** What the current mode allows without asking. */
    fun autoAllows(permission: String, mode: String = prefs.permissionMode) = when (mode) {
        "auto" -> true
        "edits" -> permission in setOf("edit", "write", "patch", "multiedit", "read", "list", "glob", "grep", "todowrite", "todoread")
        // the plan over the input changes nothing on the phone: never worth a question
        else -> permission == "todowrite" || permission == "todoread"
    }

    /** Permission rules for a session by the selected mode. "Auto" is an explicit "allow all": without it OpenCode asks about bash. */
    fun permissionRules(mode: String = prefs.permissionMode, sessionId: String? = null): JsonArray? {
        val base = when (mode) {
            "ask" -> listOf(rule("*", "ask"))
            "edits" -> listOf(rule("*", "allow"), rule("bash", "ask"), rule("webfetch", "ask"))
            else -> listOf(rule("*", "allow"))
        }
        // memory lives outside the project: the agent reaches it without asking (rules at the end win)
        // memory turned off for this chat: the agent can't open or change it here at all
        val access = if (prefs.memoryOn(sessionId)) "allow" else if (prefs.memoryEnabled) "deny" else null
        val mem = if (access != null) listOf("external_directory", "read", "edit").flatMap { perm ->
            listOf("$MEMORY_DIR/*", "$MEMORY_DIR/**").map { rule(perm, access, it) }
        } else emptyList()
        // a helper model is the user's call in every mode, except the ones they always allow
        val team = if (Team.on) listOf(rule("task", "ask")) + Team.always.mapNotNull { ref ->
            Team.helperFor(ref)?.let { rule("task", "allow", it) }
        } else emptyList()
        // the agent's plan (the Progress card) and its questions are never asked about, whatever the mode
        val plan = listOf(rule("todowrite", "allow"), rule("todoread", "allow"), rule("question", "allow"))
        val all = base + plan + mem + team
        return if (all.isEmpty()) null else buildJsonArray { all.forEach { add(it) } }
    }

    fun isChat(s: Session) = s.directory.trimEnd('/') == CHAT_DIR
    /** Regular chats go to the menu and "Recents"; project ones to the Code tab. A remote device has no such split. */
    fun chatsOnly(l: List<Session>) = if (Graph.devices.isRemote) l else l.filter { isChat(it) }
    /**
     * Sessions for "Remote devices": on a computer, all of them; on this phone, projects and the chats
     * that are really about code (the same <> icon in the drawer, see ChatKind). Team helpers
     * and anonymous chats are left out.
     */
    fun codeOnly(l: List<Session>) = if (Graph.devices.isRemote) l
        else l.filter { s -> s.parentID.isNullOrBlank() && !isIncognito(s.id) && (!isChat(s) || ChatKind.of(s) == ChatKind.Code) }

    private fun rule(permission: String, action: String, pattern: String = "*") = buildJsonObject {
        put("permission", permission); put("pattern", pattern); put("action", action)
    }

    /** Sessions whose rules are already set for the current mode (when the mode changes, we set them again). */
    private val ruled = HashMap<String, String>()

    /** Memory on or off for one chat; its rules are set again before the next message. */
    /** Session rules are sent again with the next message (after the team or its OKs changed). */
    fun forgetRules() = ruled.clear()

    fun setChatMemory(sessionId: String, on: Boolean) { prefs.setChatMemory(sessionId, on); ruled.remove(sessionId) }

    /** [internal]: a message the app sends itself during a Mega search (a hint from a card, "write the report"). */
    suspend fun send(ctx: Context, sessionId: String, text: String, atts: List<Attachment>, keepParts: List<JsonObject> = emptyList(), internal: Boolean = false, context: String? = null, light: Boolean = false) {
        // "certo"/"oi" after a bus answer must not inherit the full agent
        // (system+tools+memory) just because the chat screen sends directly:
        // simple conversational text always takes the light path.
        val effectiveLight = light || (!internal && atts.isEmpty() && keepParts.isEmpty() && Hybrid.isSimple(text))
        // a new message makes an undo final (OpenCode drops the reverted messages then)
        Rewind.undone.remove(sessionId)
        if (!internal) { ChatModels.sent(sessionId); continued.remove(sessionId) }
        val typed = text
        stalled.update { it - sessionId }
        retrySince.remove(sessionId)
        if (!internal) dismissLimit(sessionId)
        lastError.remove(sessionId)
        // a Mega search: the risk notice on the first one, its instructions and web rules on every message
        val mega = MegaSearch.prepare(sessionId, text, internal)
        // the bubble first, in the same frame the input empties: the rules below may wait on the network
        val localId = if (keepParts.isEmpty()) chat(sessionId).addLocalUser(mega?.text ?: text, atts) else null
        val dir = session(sessionId)?.directory
        // a limit or an overloaded provider keeps OpenCode retrying the old model for hours, and a new message
        // would wait behind it: stop the retries so the message goes out now, with the model picked for it
        if (statuses.value[sessionId] == "retry") {
            cutForSend[sessionId] = System.currentTimeMillis()
            runCatching { api.abort(sessionId, dir) }
            retries.update { it - sessionId }
            // the new message must not go in before the old turn is really gone, or the abort takes it too
            kotlinx.coroutines.withTimeoutOrNull(8000) { statuses.first { it[sessionId] == null } }
        }
        val ruleKey = prefs.permissionMode + "/" + prefs.memoryOn(sessionId) + "/" + prefs.memoryEnabled + "/" + Team.mode + Team.always.sorted() + Team.pool + prefs.teamMembers.hashCode() +
            (if (mega != null) "/mega/" + MegaSearch.ruleKey(sessionId) else "")
        if (ruled[sessionId] != ruleKey) {
            val rules = (permissionRules(sessionId = sessionId) ?: JsonArray(emptyList())) + mega?.rules.orEmpty()
            // a busy proot must not hold "thinking… wait" for the HTTP read timeout
            // before the message even goes out: rules are re-sent next message if this misses
            val set = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(8_000) { api.setSessionPermission(sessionId, dir, JsonArray(rules)); true }
            }.getOrNull()
            if (set == true) ruled[sessionId] = ruleKey
        }
        val text = expandSlash(mega?.text ?: text)
        // fresh memory goes into the instructions before the request (the agent may have changed it in the last reply)
        if (!effectiveLight && prefs.memoryEnabled && !Graph.devices.isRemote) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Memory.sync() }
        try {
            // a regular chat keeps its files in a folder of its own: what was sent in, what the agent made
            val space = workspace(sessionId)
            val attParts = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { atts.map { Attachments.toPart(ctx, it, space?.let { "$it/uploads" } ?: Attachments.UPLOADS) } }
            val parts = buildJsonArray {
                if (text.isNotBlank() || (keepParts.isEmpty() && attParts.isEmpty())) add(buildJsonObject { put("type", "text"); put("text", text) })
                keepParts.forEach { add(it) }
                // conversation context from the other brain (online), hidden from the bubble
                if (!context.isNullOrBlank()) add(Attachments.synthetic(context))
                // the date and time, as a hidden part of the message (in the system text it would break the prompt cache every minute)
                add(Attachments.synthetic(nowLine()))
                // several files: number them in the order the user arranged, so "photo 2" means the second one
                if (attParts.size > 1) {
                    add(Attachments.synthetic("The user attached ${atts.size} files, numbered in the order they put them: " + // i18n-ignore
                        atts.mapIndexed { i, a -> "${i + 1} = ${a.name}" }.joinToString(", ") + ". When they say \"the first photo\", \"image 2\" and so on, they mean this numbering."))
                    attParts.forEachIndexed { i, p -> add(Attachments.synthetic("Attachment ${i + 1}: ${atts[i].name}")); add(p) } // i18n-ignore
                } else attParts.forEach { add(it) }
            }
            // agent team: helpers in the config and a note to the main agent on how to use them
            val team = if (effectiveLight) null else if (Team.on) run { Team.sync(); Team.instruction() } else Team.instruction()
            // in the Eliane look the agent is the Eliane cloud (Persona), unless turned off
            // anonymous chat: tell the agent not to remember anything from it
            val anon = if (isIncognito(sessionId)) "This is an anonymous chat. Do not save anything from it to memory, notes or files outside the task." else null // i18n-ignore
            val memory = if (!effectiveLight && prefs.memoryOn(sessionId) && !Graph.devices.isRemote) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Memory.systemBlock() } else null
            // Simple message ("certo", "oi", short question): the full system
            // (persona+toolbox+team+memory+plan/ask/plot/charts) plus every tool
            // schema made the local model think ~30s before the first word.
            // Light = short persona + user instructions only, tools off,
            // lowest reasoning variant the model actually offers.
            val lightVariant = if (!effectiveLight) null else {
                val have = Graph.catalog.model(prefs.providerId, prefs.modelId)?.variantNames.orEmpty()
                listOf("none", "minimal", "low").firstOrNull { it in have } ?: prefs.variant
            }
            val repliesBefore = chat(sessionId).messages.count { !it.info.isUser }
            val busyBefore = statuses.value.containsKey(sessionId)
            val completedBefore = chat(sessionId).messages.count { !it.info.isUser && it.info.time.completed != null }
            // prompt_async normally answers 204 at once. If a busy/limited server
            // does not even confirm the send, do not sit in "thinking… wait" for the
            // 180 s HTTP read timeout: keep the bubble + message, offer recovery,
            // and let watchStart clear the card if the server did accept it after all.
            val accepted = try {
                kotlinx.coroutines.withTimeoutOrNull(35_000) {
                    api.promptAsync(
                        sessionId, dir, parts, mega?.provider ?: prefs.providerId, mega?.model ?: prefs.modelId, prefs.agent,
                        if (mega?.model != null) "" else lightVariant ?: prefs.variant,
                        if (effectiveLight) listOfNotNull(Persona.shortInstruction().takeUnless { Instructions.replacesPersona() }, Instructions.block(), anon).joinToString("\n\n").ifBlank { null }
                        else listOfNotNull(Persona.instruction().takeUnless { Instructions.replacesPersona() }, Instructions.block(), app.ocmobile.runtime.Toolbox.instruction(), team, anon, memory, mega?.system, space?.let(::workspaceInstruction), PLAN_INSTRUCTION, NARRATE_INSTRUCTION, SECTIONS_INSTRUCTION.takeIf { prefs.replyCards }, ASK_INSTRUCTION, Plot.INSTRUCTION, app.ocmobile.ui.components.Charts.INSTRUCTION).joinToString("\n\n").ifBlank { null },
                        toolsOff = effectiveLight,
                    )
                    true
                }
            } catch (e: Exception) {
                val m = (e.message ?: "").lowercase()
                if (m.contains("timeout") || m.contains("timed out") || m.contains("socket")) null else throw e
            }
            if (accepted == null && internal) throw IllegalStateException("O servidor local não confirmou o envio em 35 s (ocupado ou preso no limite/fila do modelo).")
            if (accepted == null && !internal) {
                stalled.update { it + (sessionId to Stall(typed, atts,
                    "O servidor local não confirmou o envio em 35 s. Ele pode estar ocupado, iniciando ou preso no limite/fila do modelo grátis. Sua mensagem ficou preservada.")) }
            }
            if (!internal) Graph.scope.launch { watchStart(sessionId, dir, repliesBefore, typed, atts, effectiveLight, busyBefore, completedBefore) }
        } catch (e: Exception) {
            localId?.let { chat(sessionId).dropLocal(it) }
            throw e
        }
    }

    /**
     * The server takes the message at once and works on it after, so a reply that never starts (a lost event,
     * a model that fails before it answers) used to leave an empty black chat. Twice it asks the server itself,
     * and if there is still nothing, the chat says so and offers to send the message again.
     */
    private suspend fun watchStart(id: String, dir: String?, repliesBefore: Int, typed: String, atts: List<Attachment>, light: Boolean = false, busyBefore: Boolean = false, completedBefore: Int = 0) {
        var startedAt = System.currentTimeMillis()
        var queued = busyBefore
        var lastProgressAt = startedAt
        var lastShape = ""
        var sawReply = false
        fun fresh() = chat(id).messages.filter { !it.info.isUser }.drop(repliesBefore)
        fun shape(): String {
            val f = fresh()
            return f.size.toString() + ":" + f.sumOf { m ->
                m.parts.sumOf { p -> p.text.length + if (p.type == "tool") 1000 else 0 } +
                    if (m.info.time.completed != null) 100_000 else 0
            }.toString()
        }
        fun hasTextOrTool() = fresh().any { m -> m.parts.any { p ->
            (p.type == "text" && p.text.isNotBlank()) || p.type == "tool" || p.type == "reasoning"
        } }
        fun toolRunning() = fresh().any { m -> m.parts.any { p ->
            p.type == "tool" && p.raw.obj("state")?.str("status") in setOf("running", "pending")
        } }
        while (true) {
            if (stoppedByHand(id) || limitNotices.value.containsKey(id)) return
            val now = System.currentTimeMillis()
            val busy = statuses.value.containsKey(id)
            // queued behind an earlier legit turn: its clock starts when that
            // turn ends, and the watchdog must not abort the earlier work
            val completedNow = chat(id).messages.count { !it.info.isUser && it.info.time.completed != null }
            if (queued && fresh().isEmpty() && (!busy || completedNow > completedBefore)) { queued = false; startedAt = now; lastProgressAt = now }
            val replies = fresh()
            if (replies.isNotEmpty()) sawReply = true
            val sh = shape()
            if (sh != lastShape) { lastShape = sh; lastProgressAt = now }
            // it did start after all (e.g. a send the server confirmed late):
            // the recovery card must not offer a duplicate resend
            if (busy || sawReply) stalled.update { it - id }
            if (!busy && sawReply) return
            // answer complete and stable but status never went idle: end it
            if (busy && sawReply && !toolRunning() && fresh().any { it.info.time.completed != null } &&
                now - lastProgressAt > 15_000L) {
                runCatching { api.abort(id, dir) }
                statuses.update { it - id }; retries.update { it - id }; retrySince.remove(id); saveBusy()
                return
            }
            val err = lastError[id]
            if (err != null && !busy && !sawReply) {
                if (Limits.isLimit(null, err)) {
                    stopForLimit(id, RetryInfo(err, null, null, null, null, prefs.providerId)); return
                }
                break
            }
            // limit retries that keep rolling without a first text: same way out
            val retry = retries.value[id]
            if (retry != null && Limits.isLimit(null, retry.message) &&
                now - (retrySince[id] ?: startedAt) > 90_000L && !hasTextOrTool()) {
                stopForLimit(id, retry.copy(cappedProvider = prefs.providerId)); return
            }
            if (!busy && !sawReply && now - startedAt > 25_000L) {
                // ask the server itself once before declaring it never started
                runCatching { api.statuses(dir)[id]?.str("type")?.takeIf { it != "idle" }?.let { t -> statuses.update { it + (id to t) } } }
                runCatching { chat(id).load() }
                if (statuses.value.containsKey(id) || fresh().isNotEmpty()) continue
                break
            }
            // Started, but the model/provider never returned a first text/tool:
            // free-model queue or used-up allowance is the usual cause. Give a
            // slow free model real grace, then stop the turn and offer recovery
            // instead of "thinking" forever.
            if (busy && !queued && !hasTextOrTool() && now - startedAt > if (light) 50_000L else 75_000L) {
                runCatching { api.abort(id, dir) }
                statuses.update { it - id }; retries.update { it - id }; retrySince.remove(id); saveBusy()
                stalled.update { it + (id to Stall(typed, atts,
                    "O modelo não devolveu nem o primeiro texto. Causa provável: limite grátis acabado ou fila do provedor (Big Pickle/modelo free), não a sua mensagem. Parei esse turno e preservei o texto: tente de novo, troque para outro modelo grátis ou use o cérebro online.")) }
                return
            }
            // Progress happened, then nothing at all changed for 5 minutes and
            // no tool is running: a hung turn, not a long task.
            if (busy && !queued && sawReply && !toolRunning() && now - lastProgressAt > 300_000L) {
                runCatching { api.abort(id, dir) }
                statuses.update { it - id }; retries.update { it - id }; retrySince.remove(id); saveBusy()
                stalled.update { it + (id to Stall(typed, atts,
                    "A resposta parou de avançar por 5 minutos e parei esse turno para não ficar pensando sem fim. O que já apareceu ficou no chat; sua mensagem está preservada para tentar de novo, trocar de modelo grátis ou usar o online.")) }
                return
            }
            delay(500)
        }
        if (stoppedByHand(id) || limitNotices.value.containsKey(id)) return
        stalled.update { it + (id to Stall(typed, atts, lastError[id]?.let(::readable)
            ?: "A mensagem chegou ao servidor local, mas o agente não começou. Causa provável: servidor ocupado/iniciando, sessão presa ou limite/fila do modelo grátis. Sua mensagem ficou preservada.")) }
    }

    /**
     * "/name args": for a skill, ask the agent to load it (the skill tool); for a command, use its template.
     * An unknown "/…" is sent as is.
     */
    fun expandSlash(text: String): String {
        // skills in the middle of the text: ask the agent to load each one, the text stays as is
        if (!text.startsWith("/")) {
            val cmds = Graph.catalog.commands.value
            val skills = app.ocmobile.ui.components.SLASH_TOKEN.findAll(text).map { it.groupValues[2] }
                .filter { n -> cmds.any { it.name == n && it.source == "skill" } }.distinct().toList()
            return if (skills.isEmpty()) text else skills.joinToString("\n") { "Use the \"$it\" skill." } + "\n\n" + text // i18n-ignore
        }
        val name = text.drop(1).substringBefore(' ').substringBefore('\n')
        val args = text.drop(1 + name.length).trim()
        val c = Graph.catalog.commands.value.firstOrNull { it.name == name } ?: return text
        return if (c.source == "skill") "Use the \"$name\" skill." + (if (args.isNotBlank()) "\n\n$args" else "") // i18n-ignore
        else c.template?.replace("\$ARGUMENTS", args)?.takeIf { it.isNotBlank() } ?: text
    }

    /**
     * Editing a message (and "retry"): revert the session to that message, together with the agent's
     * file changes, and send the new text; the original's attachments are kept.
     */
    /** Undoes the agent's work from [m] on: those messages go and the files it changed come back as they were. */
    suspend fun undoFrom(sessionId: String, m: ChatMessage) {
        if (m.id.startsWith("zzzz-")) throw IllegalStateException("Essa mensagem é do cérebro online e não pode ser desfeita no servidor local.")
        val dir = session(sessionId)?.directory
        runCatching { api.abort(sessionId, dir) }
        api.revert(sessionId, dir, m.id)
        chats[sessionId]?.truncateFrom(m.id)
        Rewind.undone[sessionId] = true
    }

    /** Brings back what undoFrom took away; possible until the next message is sent. */
    suspend fun restoreUndone(sessionId: String) {
        api.unrevert(sessionId, session(sessionId)?.directory)
        Rewind.undone.remove(sessionId)
        chats[sessionId]?.load()
    }

    /** [drop]: ids of the message's files the user took off while editing; the rest go with the new text. */
    suspend fun edit(ctx: Context, sessionId: String, m: ChatMessage, text: String, atts: List<Attachment>, drop: Set<String> = emptySet()) {
        if (m.id.startsWith("zzzz-")) throw IllegalStateException("Essa mensagem é do cérebro online e não pode ser editada no servidor local.")
        val dir = session(sessionId)?.directory
        runCatching { api.abort(sessionId, dir) }
        api.revert(sessionId, dir, m.id)
        chats[sessionId]?.truncateFrom(m.id)
        // only files the server has: a draft's stand-in points at content:// on the phone, which the server refuses
        val keep = m.parts.filter { it.type == "file" && it.id !in drop && it.raw.str("url")?.let { u -> u.startsWith("data:") || u.startsWith("http") } == true }.map { p ->
            buildJsonObject {
                put("type", "file")
                p.raw.str("mime")?.let { put("mime", it) }
                p.raw.str("filename")?.let { put("filename", it) }
                p.raw.str("url")?.let { put("url", it) }
            }
        } + m.parts.filter { it.type == "text" && it.id !in drop && Attachments.parseAttached(it.text) != null }.map { p ->
            buildJsonObject { put("type", "text"); put("text", p.text); put("synthetic", true) }
        }
        send(ctx, sessionId, text, atts, keep)
    }

    /**
     * A question left unanswered for [QUESTION_WAIT] (you walked away): the agent is told to pick what it thinks
     * best and go on, so a long task doesn't stand still all night. Off in Settings → Permissions.
     */
    private fun autoAnswer(q: app.ocmobile.api.QuestionReq, dir: String?) {
        if (!Graph.prefs.questionAuto) return
        Graph.scope.launch {
            kotlinx.coroutines.delay(QUESTION_WAIT)
            if (questions.value.none { it.id == q.id } || !Graph.prefs.questionAuto) return@launch
            val answers = q.questions.map { item ->
                if (item.custom) listOf("No answer from me for 10 minutes. Pick the option you think is best and carry on.") // i18n-ignore
                else listOfNotNull(item.options.firstOrNull()?.label)
            }
            runCatching { api.replyQuestion(q.id, dir ?: session(q.sessionID)?.directory, answers) }
                .onSuccess { questions.update { l -> l.filterNot { it.id == q.id } } }
        }
    }

    /** A chat finished while the app was open on another screen: Root shows a banner for it. */
    val replied = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** The app is on screen: set by MainActivity. */
    @Volatile var foreground = false
    /** The chat open on the screen right now, if any. */
    @Volatile var viewing: String? = null
    /** Chats whose task finished while you weren't looking at them: a bright dot until you open them. */
    val doneUnseen = MutableStateFlow<Set<String>>(emptySet())
    fun seen(id: String) { if (id in doneUnseen.value) doneUnseen.update { it - id } }
    /** Open a chat from a notification tap. */
    val openRequest = MutableStateFlow<String?>(null)

    /** The agent finished: a light vibration in the app, a notification with the start of the reply in the background. */
    /** Chats the user stopped by hand, and when: the stop is neither a failure nor a finished task. */
    private val stoppedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun stoppedByHand(id: String) = stoppedAt[id]?.let { System.currentTimeMillis() - it < 8000 } == true

    /** The stop button: quietly, with no error sound, no double knock, no sad or happy cloud. */
    suspend fun stop(id: String) {
        stoppedAt[id] = System.currentTimeMillis()
        retrySince.remove(id)
        retries.update { it - id }
        statuses.update { it - id }
        saveBusy()
        api.abort(id, session(id)?.directory)
    }

    private fun finished(id: String) {
        if (stoppedByHand(id)) { stoppedAt.remove(id); return }
        // a failed reply also ends with "idle": don't let it turn the sad reaction into a happy one
        val was = app.ocmobile.ui.components.MascotSignals.outcome
        if (!(was != null && !was.ok && was.sessionId == id && System.currentTimeMillis() - was.at < 3000))
            app.ocmobile.ui.components.MascotSignals.outcome = app.ocmobile.ui.components.Outcome(ok = true, sessionId = id)
        if (isIncognito(id)) return
        // a helper of the open chat counts as the open chat; its own end is never worth a dot or a banner
        if (all.value[id]?.parentID?.isNotBlank() == true) return
        val looking = onScreen(id)
        if (!looking) doneUnseen.update { it + id }
        // a Mega search pauses between steps (a hint, the report): only its end is worth a notification
        if (MegaSearch.isMega(id) && (MegaSearch.quiet(id) || !prefs.megaNotify)) return
        Limits.checkSpending()
        val ctx = Graph.app
        if (foreground) {
            // on another screen of the app: a banner from the top, a tap opens the chat
            if (!looking) replied.tryEmit(id)
            Haptics.done()
            return
        }
        Graph.scope.launch {
            delay(400)
            val msg = chats[id]?.messages?.lastOrNull { !it.info.isUser }
            val text = msg?.parts?.filter { it.type == "text" }?.joinToString(" ") { it.text }?.replace(Regex("[`*#>_]"), "")?.trim()
                ?.takeIf { it.isNotBlank() } ?: msg?.info?.errorMessage ?: I18n.t("The task is done")
            val title = session(id)?.displayTitle?.ifBlank { null } ?: "OpenCode"
            runCatching {
                val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
                // high importance: the reply drops down from the top of the screen, not only into the shade
                if (nm.getNotificationChannel("replies-top") == null) nm.createNotificationChannel(android.app.NotificationChannel("replies-top", I18n.t("Replies"), android.app.NotificationManager.IMPORTANCE_HIGH))
                runCatching { nm.deleteNotificationChannel("replies") }
                val open = android.app.PendingIntent.getActivity(
                    ctx, id.hashCode(), android.content.Intent(ctx, app.ocmobile.MainActivity::class.java).putExtra("session", id).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                )
                nm.notify(id.hashCode(), android.app.Notification.Builder(ctx, "replies-top")
                    .setSmallIcon(app.ocmobile.R.drawable.ic_stat).setContentTitle(title).setContentText(text.take(160))
                    .setStyle(android.app.Notification.BigTextStyle().bigText(text.take(600)))
                    .setContentIntent(open).setAutoCancel(true).build())
            }
        }
    }

    private var switching = false

    /**
     * User chose "Free options" after a limit: switch to another free model
     * (Copilot when signed in) and resend the preserved last message.
     * Returns false when no free route is available, so the UI can open the
     * free-options/login screen instead of pretending it switched.
     */
    suspend fun continueWithFree(id: String, capped: String?): Boolean {
        if (switching) return false
        switching = true
        try {
            val last = chats[id]?.messages?.lastOrNull { it.info.isUser } ?: return false
            val text = last.parts.filter { it.type == "text" && it.raw.str("synthetic") != "true" }.joinToString("\n") { it.text }
            if (text.isBlank()) return false
            val avoid = capped ?: prefs.providerId
            val next = Limits.nextFree(avoid = avoid)
            when {
                next != null -> { prefs.providerId = next.first; prefs.modelId = next.second; prefs.variant = ""; toasts.tryEmit("Limite grátis acabou — troquei para ${next.third} e reenviei sua mensagem.") }
                avoid != FreeModels.COPILOT_ID && FreeModels.copilotAvailable() && FreeModels.enableCopilot() ->
                    toasts.tryEmit("Limite grátis acabou — troquei para GitHub Copilot e reenviei sua mensagem.")
                else -> return false
            }
            dismissLimit(id)
            stalled.update { it - id }
            // a stalled send may only exist as the local draft bubble: edit()
            // would refuse it, so resend the preserved text directly
            if (last.id.startsWith("zzzz-")) { chats[id]?.dropLocal(last.id); send(Graph.app, id, text, emptyList()) }
            else edit(Graph.app, id, last, text, emptyList())
            return true
        } catch (e: Exception) {
            toasts.tryEmit(e.message ?: "Could not switch the model")
            return false
        } finally { switching = false }
    }

    suspend fun createSession(directory: String): Session {
        val s = api.createSession(directory, permission = permissionRules())
        upsert(s)
        return s
    }
}

data class RetryInfo(val message: String, val label: String?, val link: String?, val title: String?, val nextAt: Long? = null, val cappedProvider: String? = null)

data class Attachment(val uri: Uri, val mime: String, val name: String) {
    val isImage get() = mime.startsWith("image/")
}

/** Choices the agent would otherwise make quietly come to the user as a question card: up to three options or their own answer. */
internal const val ASK_INSTRUCTION = "When the request leaves a real choice open (which approach, what it should look like, how much to do) " + // i18n-ignore
    "or something is unclear, don't pick silently: ask with the question tool before doing that part. Give two or three short " + // i18n-ignore
    "options in the user's language, the one you'd pick first with \"(Recommended)\" after its label; the user can also type " + // i18n-ignore
    "their own answer. Ask everything you need in one go, then carry on. Don't ask about what you can find out yourself, " + // i18n-ignore
    "about small details, or for permission to continue." // i18n-ignore

private fun workspaceInstruction(dir: String) = "This chat has its own folder, $dir: files the user sent are in $dir/uploads. " + // i18n-ignore
    "Work there (cd $dir first) and save files you make for the user in $dir/outbox, then put their absolute paths in your reply. " + // i18n-ignore
    "Don't use the shared /root/outbox for this chat." // i18n-ignore

// the tool steps stay folded until the user opens them, so the agent says in a line what it is about to do,
// the way Claude Code and Codex narrate their work, and the chat reads as a story instead of a closed box
private const val NARRATE_INSTRUCTION = "Do not narrate tool use repeatedly. For simple questions answer directly with no tools and no narration. For real work, at most one short sentence total before tools, never repeat 'vou conferir/verificar/checar' variants, use as many tool steps as the task genuinely needs, never retry the same failing tool more than once, and stop with a clear partial answer instead of looping." // i18n-ignore

// "Replies with sections" on: the app frames each part that starts with a heading as a card of its own, so
// the agent has to write those headings; without them the reply stayed one plain block (reported in the chat)
private const val SECTIONS_INSTRUCTION = "Replies are shown with sections: every part that starts with a Markdown heading (## Heading) becomes its own card. When a reply has more than one part (steps, options, a summary and details), start each part with a short ## heading in the user's language. A short answer of a few sentences needs no heading." // i18n-ignore
/** The user sees the todo list as a "Progress" card over their input, so the agent keeps one for real work. */
internal const val PLAN_INSTRUCTION = "For a task with three or more steps, keep a plan with the todowrite tool: write the steps " + // i18n-ignore
    "(short, in the user's language), then start on the first one right away in the same reply and work through all of them " + // i18n-ignore
    "without stopping to ask for permission, unless you truly need something from the user. Keep exactly one step in_progress " + // i18n-ignore
    "and mark each completed with todowrite as soon as it is done, before moving to the next. Don't talk about the list or " + // i18n-ignore
    "where it is shown. Skip the plan for questions, chat and one-step work." // i18n-ignore

/** "Now: Sunday, 15 November 2026, 15:42 (Europe/Warsaw)", for the agent. */
internal fun nowLine(): String {
    val z = java.time.ZonedDateTime.now()
    return "Now: " + z.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm", java.util.Locale.ENGLISH)) + " (" + z.zone.id + ")" // i18n-ignore
}

