package app.ocmobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ocmobile.Graph
import app.ocmobile.api.obj
import app.ocmobile.api.str
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull

/**
 * Mega search (beta): the agent searches the web for a long time while the chat shows a planet and
 * a card for every page it opens. Picked in the model menu; the next message starts it. The limits
 * (time, sites, tokens) are watched here, on the phone: when one runs out the agent is stopped and
 * asked for the report from what it has. The search itself is an ordinary chat: the pages are its
 * webfetch calls, the report is its last reply.
 */
object MegaSearch {
    enum class Phase { Search, Paused, Report, Done }

    class Run(val id: String, val started: Long, phase: Phase) {
        var phase by mutableStateOf(phase)
        var pausedAt = 0L
        var pausedMs = 0L
        var sawBusy = false
        @Volatile var stopping = false
        /** Hosts the user took out of this search, and pages they asked to keep for the report. */
        val skipped = mutableStateMapOf<String, Boolean>()
        val kept = mutableStateMapOf<String, Boolean>()
        val deeper = mutableStateMapOf<String, Boolean>()
        var job: Job? = null
        fun elapsed(now: Long = System.currentTimeMillis()) = now - started - pausedMs - (if (phase == Phase.Paused && pausedAt > 0) now - pausedAt else 0)
    }

    private val prefs get() = Graph.prefs
    val runs = mutableStateMapOf<String, Run>()

    /** The risk notice waits for an answer here; the screen shakes once before it opens. */
    var consent by mutableStateOf<CompletableDeferred<Boolean>?>(null)
    var shake by mutableIntStateOf(0)
    /** The solar system plays in full once per app start, then only the flight to Earth. */
    var introsPlayed = 0

    val on get() = prefs.megaEnabled && prefs.megaArmed

    // ---------- which chats are Mega searches ----------

    private fun ids(): Map<String, Long> = prefs.megaIds.split(',').mapNotNull { e ->
        val id = e.substringBefore('@'); val at = e.substringAfter('@', "").toLongOrNull()
        if (id.isBlank() || at == null) null else id to at
    }.toMap()

    fun isMega(id: String) = id in runs || id in ids()

    fun run(id: String): Run? = runs[id] ?: ids()[id]?.let { at ->
        val busy = Graph.chats.statuses.value[id].let { it == "busy" || it == "retry" }
        Run(id, at, if (busy) Phase.Search else Phase.Done).also { runs[id] = it; if (busy) watch(it) }
    }

    fun searching(id: String) = runs[id]?.phase.let { it == Phase.Search || it == Phase.Paused }

    /** The agent stopped because the app stopped it (pause, or before the report): no "done" for that. */
    fun quiet(id: String) = runs[id]?.let { it.phase == Phase.Paused || it.stopping } == true

    // ---------- limits as numbers ----------

    val timeLimitMs get() = (prefs.megaTime.toLongOrNull() ?: 30L).let { if (it <= 0) Long.MAX_VALUE else it * 60_000 }
    val siteLimit get() = prefs.megaSites.toIntOrNull() ?: 40
    val tokenLimit get() = (prefs.megaTokens.toLongOrNull() ?: 400L).let { if (it <= 0) Long.MAX_VALUE else it * 1000 }

    // ---------- what goes with a message ----------

    class Prep(val text: String, val system: String, val rules: List<JsonObject>, val provider: String?, val model: String?)
    class Cancelled : Exception("Mega search cancelled")

    /**
     * Called by ChatHub.send for every message. A new search (picked in the menu) asks for the risk
     * notice once and starts the watch; a message while it searches goes in as a hint. Null for
     * ordinary chats.
     */
    suspend fun prepare(sessionId: String, text: String, internal: Boolean = false): Prep? {
        val run = runs[sessionId] ?: run(sessionId)
        val active = run != null && run.phase != Phase.Done
        // a finished search answers follow-ups as an ordinary chat, unless Mega search is picked again
        if (!active && !(on && !internal)) return null
        if (!active) {
            if (!prefs.megaConsent && !confirm()) throw Cancelled()
            val now = System.currentTimeMillis()
            prefs.megaIds = (ids() + (sessionId to now)).entries.joinToString(",") { "${it.key}@${it.value}" }
            val r = Run(sessionId, now, Phase.Search)
            runs[sessionId] = r
            watch(r)
            return prep(text)
        }
        if (internal || run!!.phase == Phase.Report) return prep(text)
        if (run.phase == Phase.Paused) resume(run)
        return prep("The user adds a hint while you search: $text") // i18n-ignore
    }

    /** Before a new chat is made or the input cleared: the risk notice, if it wasn't accepted yet. False: the user said no. */
    suspend fun ready(sessionId: String?): Boolean {
        if (!on || prefs.megaConsent) return true
        if (sessionId != null && runs[sessionId]?.phase.let { it != null && it != Phase.Done }) return true
        return confirm()
    }

    private suspend fun confirm(): Boolean {
        shake++
        val d = CompletableDeferred<Boolean>()
        consent = d
        val ok = try { d.await() } finally { consent = null }
        if (ok) prefs.megaConsent = true
        return ok
    }

    private fun prep(text: String): Prep {
        val m = prefs.megaModel.takeIf { it.contains('/') }
        return Prep(text, instruction(), rules(), m?.substringBefore('/'), m?.substringAfter('/'))
    }

    fun ruleKey(id: String) = listOf(prefs.megaActions, prefs.megaAskLinks, prefs.megaBlock, prefs.megaSaveFile, prefs.megaSaveMemory, runs[id]?.skipped?.keys?.sorted()).joinToString("/")

    private fun rule(permission: String, action: String, pattern: String = "*") = buildJsonObject {
        put("permission", JsonPrimitive(permission)); put("pattern", JsonPrimitive(pattern)); put("action", JsonPrimitive(action))
    }

    private val SHORT_LINKS = listOf("bit.ly", "t.co", "tinyurl.com", "goo.gl", "is.gd", "cutt.ly", "ow.ly", "rb.gy", "clck.ru", "shorturl.at")

    fun blocked(): List<String> = prefs.megaBlock.split(Regex("[\\s,]+")).map { it.trim().lowercase().removePrefix("https://").removePrefix("http://").trimEnd('/') }.filter { it.isNotBlank() }

    /** Rules added after the chat's own (the last ones win): the web is open, the rest as the settings say. */
    private fun rules(): List<JsonObject> = buildList {
        add(rule("webfetch", "allow")); add(rule("websearch", "allow"))
        when (prefs.megaActions) {
            "read" -> { add(rule("bash", "deny")); if (!prefs.megaSaveFile) add(rule("edit", "deny")) }
            "download" -> add(rule("bash", "deny"))
        }
        if (prefs.megaSaveMemory) listOf("external_directory", "read", "edit").forEach { p ->
            add(rule(p, "allow", "$MEMORY_DIR/*")); add(rule(p, "allow", "$MEMORY_DIR/**"))
        }
        if (prefs.megaAskLinks) SHORT_LINKS.forEach { add(rule("webfetch", "ask", "*://$it/*")) }
        (blocked() + runs.values.flatMap { it.skipped.keys }).distinct().forEach { d ->
            add(rule("webfetch", "deny", "*://$d/*")); add(rule("webfetch", "deny", "*.$d/*"))
        }
    }

    private fun instruction(): String {
        val time = prefs.megaTime.toLongOrNull()?.takeIf { it > 0 }?.let { "$it minutes" } ?: "no time limit"
        val tokens = prefs.megaTokens.toLongOrNull()?.takeIf { it > 0 }?.let { "${it}k tokens" } ?: "no token limit" // i18n-ignore
        val prefer = prefs.megaPrefer.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
        val par = prefs.megaParallel.toIntOrNull() ?: 1
        val report = when (prefs.megaReport) {
            "short" -> "a short answer of a few sentences" // i18n-ignore
            "table" -> "a comparison table first, then a short answer" // i18n-ignore
            else -> "a short answer first, then the details under headings" // i18n-ignore
        }
        return buildList {
            add("This is a Mega search: a long, careful web research task. The user watches a live view of every page you open.") // i18n-ignore
            add("- Search by fetching result pages, for example https://html.duckduckgo.com/html/?q=your+query (or use websearch if you have it), then open the best results with webfetch. Prefer primary sources over reposts.")
            add("- After each page you open, write exactly one short line that starts with \"Found:\" and says what the page gave you, or \"Found: nothing useful\". Keep other text short while you search.") // i18n-ignore
            if (par > 1) add("- Follow several leads. If you have helpers, you may run up to $par directions at once with the task tool.") // i18n-ignore
            if (prefer.isNotEmpty()) add("- Check these sites first: ${prefer.joinToString(", ")}.") // i18n-ignore
            blocked().takeIf { it.isNotEmpty() }?.let { add("- Never open: ${it.joinToString(", ")}.") } // i18n-ignore
            when (prefs.megaActions) {
                "read" -> add("- Only read pages. Do not run commands or change files.") // i18n-ignore
                "download" -> add("- You may download files when it helps, but do not run commands.") // i18n-ignore
            }
            add("- Hints from the user can arrive while you work: follow them.") // i18n-ignore
            add("- Limits: $time, ${siteLimit} pages, $tokens. Keep going until you can answer well; the app stops you at a limit and asks for the report.")
            add("- When you are done, write the report: $report. End it with every source you used as markdown links.") // i18n-ignore
            if (prefs.megaSaveFile) add("- Also save the report as a markdown file in /root/outbox and put its link on its own line.") // i18n-ignore
            if (prefs.megaSaveMemory) add("- Save the key facts you found to memory.") // i18n-ignore
        }.joinToString("\n")
    }

    // ---------- the watch: limits and the end ----------

    private fun watch(r: Run) {
        r.job?.cancel()
        r.job = Graph.scope.launch {
            val hub = Graph.chats
            while (true) {
                delay(1000)
                val st = hub.statuses.value[r.id]
                val busy = st == "busy" || st == "retry"
                if (busy) r.sawBusy = true
                when (r.phase) {
                    Phase.Search -> {
                        if (r.sawBusy && !busy) { r.phase = Phase.Done; break }
                        val chat = hub.chat(r.id)
                        val reason = when {
                            r.elapsed() >= timeLimitMs -> "the time limit is up"
                            sites(chat, r.started).count { it.search == null } >= siteLimit -> "it opened the most pages allowed"
                            tokens(chat, r.started) >= tokenLimit -> "the token budget is used"
                            else -> null
                        }
                        if (reason != null) { finish(r.id, reason); break }
                    }
                    Phase.Report -> if (r.sawBusy && !busy) { r.phase = Phase.Done; break }
                    Phase.Paused -> {}
                    Phase.Done -> break
                }
            }
        }
    }

    /** Stop searching and ask for the report from what it found so far. */
    fun finish(id: String, reason: String) {
        val r = runs[id] ?: return
        if (r.phase == Phase.Report || r.phase == Phase.Done) return
        r.phase = Phase.Report
        Graph.scope.launch {
            val hub = Graph.chats
            val dir = hub.session(id)?.directory
            r.stopping = true
            runCatching { Graph.api.abort(id, dir) }
            for (i in 0 until 20) { if (hub.statuses.value[id].let { it == null || it == "idle" }) break; delay(250) }
            delay(300)
            r.stopping = false
            r.sawBusy = false
            watch(r)
            runCatching { hub.send(Graph.app, id, "Stop searching: $reason. Write the report now from what you found.", emptyList(), internal = true) } // i18n-ignore
                .onFailure { r.phase = Phase.Done; hub.toasts.tryEmit(it.message ?: "Couldn't ask for the report") }
        }
    }

    fun pause(id: String) {
        val r = runs[id] ?: return
        if (r.phase != Phase.Search) return
        r.phase = Phase.Paused; r.pausedAt = System.currentTimeMillis()
        Graph.scope.launch { runCatching { Graph.api.abort(id, Graph.chats.session(id)?.directory) } }
    }

    private fun resume(r: Run) {
        if (r.phase != Phase.Paused) return
        r.pausedMs += System.currentTimeMillis() - r.pausedAt; r.pausedAt = 0
        r.phase = Phase.Search; r.sawBusy = false
        watch(r)
    }

    /** "Resume" from the top bar: the agent picks the search up again. */
    fun resumeSearch(id: String) {
        val r = runs[id] ?: return
        resume(r)
        Graph.scope.launch { runCatching { Graph.chats.send(Graph.app, id, "Continue the search where you stopped.", emptyList(), internal = true) } } // i18n-ignore
    }

    // ---------- the card actions ----------

    fun skip(id: String, host: String) {
        val r = runs[id] ?: return
        r.skipped[host] = true
        Graph.scope.launch {
            val dir = Graph.chats.session(id)?.directory
            runCatching {
                Graph.api.setSessionPermission(id, dir, kotlinx.serialization.json.JsonArray(listOf(rule("webfetch", "deny", "*://$host/*"), rule("webfetch", "deny", "*.$host/*"))))
            }
            hint(id, "Skip $host: don't open it again and don't rely on it.") // i18n-ignore
        }
    }

    fun deeper(id: String, url: String) {
        runs[id]?.deeper?.set(url, true)
        Graph.scope.launch { hint(id, "Go deeper on $url: open the most useful pages it links to.") } // i18n-ignore
    }

    fun keep(id: String, host: String) {
        runs[id]?.kept?.set(host, true)
        Graph.scope.launch { hint(id, "Keep what you found on $host for the report.") } // i18n-ignore
    }

    private suspend fun hint(id: String, text: String) {
        if (!searching(id)) return
        runCatching { Graph.chats.send(Graph.app, id, text, emptyList(), internal = true) }
    }

    // ---------- pages, read from the chat ----------

    class Site(
        val key: String, val url: String, val host: String, val search: String?, val running: Boolean,
        val failed: Boolean, val found: String?, val title: String?, val place: MegaGeo.Place?, val at: Long,
    )

    private val SEARCH_HOSTS = listOf("duckduckgo.com", "bing.com", "google.com", "yandex.ru", "search.brave.com", "startpage.com")

    /** Every page the agent opened since the search began, oldest first, with its "Found:" line. */
    fun sites(chat: Chat, since: Long): List<Site> {
        val out = ArrayList<Site>()
        for (m in chat.messages.toList()) {
            if (m.info.isUser || m.info.time.created < since - 2000) continue
            val parts = m.parts.toList()
            parts.forEachIndexed { i, p ->
                if (p.type != "tool") return@forEachIndexed
                val tool = p.raw.str("tool")
                if (tool != "webfetch" && tool != "websearch") return@forEachIndexed
                val st = p.raw.obj("state")
                val input = st?.obj("input")
                val status = st?.str("status") ?: "pending"
                val start = (st?.obj("time")?.get("start") as? JsonPrimitive)?.longOrNull ?: m.info.time.created
                var found: String? = null
                for (j in i + 1 until parts.size) {
                    val q = parts[j]
                    if (q.type == "tool") break
                    if (q.type == "text") q.text.lineSequence().map { it.trim().trimStart('*', '-', ' ') }
                        .firstOrNull { it.startsWith("Found:", ignoreCase = true) } // i18n-ignore
                        ?.let { found = it.substringAfter(':').trim().trim('*').ifBlank { null }; return@let }
                    if (found != null) break
                }
                if (tool == "websearch") {
                    val q = input?.str("query") ?: return@forEachIndexed
                    out += Site(p.id, "", "search", q, status == "running" || status == "pending", status == "error", found, null, null, start)
                    return@forEachIndexed
                }
                val url = input?.str("url") ?: return@forEachIndexed
                val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase()?.removePrefix("www.") ?: return@forEachIndexed
                val query = if (SEARCH_HOSTS.any { host == it || host.endsWith(".$it") })
                    runCatching { java.net.URI(url).rawQuery?.split('&')?.firstOrNull { it.startsWith("q=") || it.startsWith("text=") }?.substringAfter('=')?.let { java.net.URLDecoder.decode(it, "UTF-8") } }.getOrNull()
                else null
                out += Site(
                    p.id, url, host, query, status == "running" || status == "pending", status == "error", found,
                    st?.str("title")?.takeIf { it.isNotBlank() && !it.startsWith("http") }, MegaGeo.locate(host), start,
                )
            }
        }
        return out.sortedBy { it.at }
    }

    /** Tokens the search has used: everything the replies since the start read and wrote. */
    fun tokens(chat: Chat, since: Long): Long = chat.messages.toList().filter { !it.info.isUser && it.info.time.created >= since - 2000 }
        .sumOf { m -> m.info.tokens?.let { it.input + it.output + it.reasoning + it.cache.read + it.cache.write } ?: 0L }
}
