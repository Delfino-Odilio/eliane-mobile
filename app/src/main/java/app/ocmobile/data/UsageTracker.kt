package app.ocmobile.data

import android.content.Context
import app.ocmobile.Graph
import app.ocmobile.api.EventHub
import app.ocmobile.api.OcJson
import app.ocmobile.api.OpenCodeApi
import app.ocmobile.api.dbl
import app.ocmobile.api.long
import app.ocmobile.api.obj
import app.ocmobile.api.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

data class UsageWindow(
    val label: String,
    val used: Double,
    val limit: Double,
    /** When it starts to "let go": the oldest entry in the window plus the window length. */
    val resetAt: Long?,
    /** True when the percent is OpenCode Go's own (used is the percent, limit 100); false for the app's own estimate. */
    val official: Boolean = false,
) {
    val fraction get() = if (limit > 0) (used / limit).coerceIn(0.0, 1.0) else 0.0
    val percent get() = if (limit > 0) (used / limit * 100) else 0.0
}

data class ModelUsage(val provider: String, val model: String, val cost: Double, val tokens: Long, val messages: Int)

data class UsageSnapshot(
    val fiveHour: UsageWindow,
    val week: UsageWindow,
    val month: UsageWindow,
    val byModel: List<ModelUsage>,
    val totalMonth: Double,
    val tracked: Int,
    /** Cost per day for the last 14 days, oldest first (today last). */
    val daily: List<Double> = emptyList(),
    /** When the plan's own limits were last read; null while the windows are the app's estimate. */
    val officialAt: Long? = null,
    /** Whose limits these are: the provider of the model in use, or the ones picked by hand. */
    val provider: String = "",
    /** The plan's name as shown ("OpenCode Go", "ChatGPT", "Claude", "GitHub Copilot", or the provider's). */
    val planName: String = "",
    /** Where the plan's own numbers come from ("opencode.ai", "chatgpt.com"…); empty for the estimate. */
    val source: String = "",
)

/**
 * Go limits come from opencode.ai itself (the same numbers as the console) when OpenCode has a Go key.
 * Without one we count ourselves: the cost of each reply (or its list price when Go reports 0) over
 * sliding windows of 5 hours / 7 days / 30 days; that only sees replies that went through this server.
 * Per-model and per-day totals are always that estimate.
 */
class UsageTracker(
    private val ctx: Context,
    private val api: OpenCodeApi,
    private val prefs: Prefs,
    private val events: EventHub,
) {
    private data class Rec(val t: Long, val provider: String, val model: String, val cost: Double, val tokens: Long)

    private val file = File(ctx.filesDir, "usage.json")
    private val recs = LinkedHashMap<String, Rec>()
    private val backfilled = HashMap<String, Long>()
    /** A plan's own numbers: window ("5h", "week", "month") to percent and reset time, read at [read]. */
    private data class Plan(val name: String, val source: String, val windows: Map<String, Pair<Double, Long?>>, val read: Long)
    /** By provider id; only providers signed in with a plan that tells its limits (Go key, ChatGPT, Claude, Copilot). */
    @Volatile private var official: Map<String, Plan> = emptyMap()
    private var officialAt = 0L
    val snapshot = MutableStateFlow(compute())
    val refreshing = MutableStateFlow(false)

    fun start() {
        load()
        snapshot.value = compute()
        prefs.onProviderChanged = { snapshot.value = compute(); refreshOfficial(force = true) }
        Graph.scope.launch {
            events.events.collect { e ->
                if (e.type == "message.updated") e.props.obj("info")?.let { if (!Graph.devices.isRemote) record(it); if (it.obj("time")?.long("completed") != null) refreshOfficial() }
            }
        }
        Graph.scope.launch { events.generation.collect { if (it > 0) { if (!Graph.devices.isRemote) backfill(); refreshOfficial(force = true) } } }
    }

    private fun record(info: JsonObject, publish: Boolean = true) {
        if (info.str("role") != "assistant") return
        val id = info.str("id") ?: return
        val provider = info.str("providerID") ?: return
        // OpenCode Go bills from its allowance and reports cost 0: price the tokens from the catalog instead
        val cost = (info.dbl("cost") ?: return).takeIf { it > 0.0 } ?: estimate(provider, info.str("modelID"), info.obj("tokens"))
        val time = info.obj("time")
        val t = time?.long("completed") ?: time?.long("created") ?: return
        val tokens = info.obj("tokens")?.let { o ->
            (o.long("total") ?: ((o.long("input") ?: 0) + (o.long("output") ?: 0) + (o.long("reasoning") ?: 0)))
        } ?: 0
        val old = recs[id]
        if (old != null && old.cost == cost && old.tokens == tokens) return
        if (cost <= 0.0 && old == null && tokens == 0L) return
        recs[id] = Rec(t, provider, info.str("modelID") ?: "", cost, tokens)
        if (publish) { snapshot.value = compute(); save() }
    }

    /**
     * The plans' own limits, the numbers their sites show, with the sign-in OpenCode keeps in auth.json on this
     * phone (also while working with a computer: the allowance belongs to the account, not the server):
     * OpenCode Go (zen/go/v1/usage), ChatGPT signed in through the browser (the same call Codex makes for /status),
     * Claude Pro/Max (api/oauth/usage), GitHub Copilot (copilot_internal/user). At most once a minute; an expired
     * sign-in or no network leaves that plan to the estimate.
     */
    fun refreshOfficial(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - officialAt < 60_000) return
        officialAt = now
        Graph.scope.launch(Dispatchers.IO) {
            val auth = runCatching { OcJson.parseToJsonElement(Graph.paths.host("/root/.local/share/opencode/auth.json").readText()) as JsonObject }.getOrNull() ?: return@launch
            fun get(url: String, vararg headers: Pair<String, String>): JsonObject? = runCatching {
                val req = okhttp3.Request.Builder().url(url).header("User-Agent", "eliane").apply { headers.forEach { (k, v) -> header(k, v) } }.build()
                api.http.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }?.let { OcJson.parseToJsonElement(it) as? JsonObject }
            }.getOrNull()
            fun iso(t: String?) = t?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
            val read = System.currentTimeMillis()
            val found = HashMap<String, Plan>()
            auth.obj("opencode-go")?.str("key")?.takeIf { it.isNotBlank() }?.let { key ->
                get("https://opencode.ai/zen/go/v1/usage", "Authorization" to "Bearer $key")?.obj("usage")?.let { u ->
                    fun w(k: String) = u.obj(k)?.let { o -> (o.dbl("percent") ?: return@let null) to iso(o.str("resetsAt")) }
                    found["opencode-go"] = Plan("OpenCode Go", "opencode.ai", listOfNotNull(w("rolling")?.let { "5h" to it }, w("weekly")?.let { "week" to it }, w("monthly")?.let { "month" to it }).toMap(), read) // i18n-ignore
                }
            }
            auth.obj("openai")?.takeIf { it.str("type") == "oauth" }?.let { a ->
                val token = a.str("access") ?: return@let
                val acct = a.str("accountId") ?: a.str("account_id")
                val r = get("https://chatgpt.com/backend-api/wham/usage", *listOfNotNull("Authorization" to "Bearer $token", acct?.let { "ChatGPT-Account-Id" to it }).toTypedArray())?.obj("rate_limit") ?: return@let // i18n-ignore
                fun w(k: String) = r.obj(k)?.let { o ->
                    val pct = o.dbl("used_percent") ?: return@let null
                    val reset = o.long("reset_at")?.let { it * 1000 } ?: o.long("reset_after_seconds")?.let { read + it * 1000 }
                    // the window's own length decides where it goes: 5 hours, or a week
                    val len = o.long("limit_window_seconds") ?: 0
                    (if (len in 1..(24 * 3600)) "5h" else "week") to (pct to reset)
                }
                found["openai"] = Plan("ChatGPT", "chatgpt.com", listOfNotNull(w("primary_window"), w("secondary_window")).toMap(), read) // i18n-ignore
            }
            auth.obj("anthropic")?.takeIf { it.str("type") == "oauth" }?.let { a ->
                val token = a.str("access") ?: return@let
                val u = get("https://api.anthropic.com/api/oauth/usage", "Authorization" to "Bearer $token", "anthropic-beta" to "oauth-2025-04-20") ?: return@let
                fun w(k: String) = u.obj(k)?.let { o -> (o.dbl("utilization") ?: return@let null) to iso(o.str("resets_at")) }
                found["anthropic"] = Plan("Claude", "claude.ai", listOfNotNull(w("five_hour")?.let { "5h" to it }, w("seven_day")?.let { "week" to it }).toMap(), read) // i18n-ignore
            }
            auth.obj("github-copilot")?.takeIf { it.str("type") == "oauth" }?.let { a ->
                val gh = a.str("refresh") ?: return@let
                val u = get("https://api.github.com/copilot_internal/user", "Authorization" to "token $gh", "Accept" to "application/json") ?: return@let
                val q = u.obj("quota_snapshots")?.obj("premium_interactions") ?: return@let
                if (q.str("unlimited") == "true") return@let
                val left = q.dbl("percent_remaining") ?: return@let
                val reset = u.str("quota_reset_date")?.let { d -> runCatching { java.time.LocalDate.parse(d).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull() }
                found["github-copilot"] = Plan("GitHub Copilot", "GitHub", mapOf("month" to ((100.0 - left).coerceIn(0.0, 100.0) to reset)), read) // i18n-ignore
            }
            official = found
            snapshot.value = compute()
        }
    }

    /** Whose limits to show: the provider of the model in use, unless providers were picked by hand. */
    private fun planProvider(): String = prefs.providerId.ifBlank { "opencode-go" }

    /** List price of a reply from the model's per-1M prices; 0 when the catalog has none. */
    private fun estimate(provider: String, model: String?, t: JsonObject?): Double {
        val c = Graph.catalog.model(provider, model ?: return 0.0)?.cost ?: return 0.0
        t ?: return 0.0
        fun price(k: String) = c.dbl(k) ?: 0.0
        val cache = t.obj("cache")
        return ((t.long("input") ?: 0) * price("input") + ((t.long("output") ?: 0) + (t.long("reasoning") ?: 0)) * price("output") +
            (cache?.long("read") ?: 0) * price("cache_read") + (cache?.long("write") ?: 0) * price("cache_write")) / 1_000_000.0
    }

    /** Rereads recent sessions so that usage from before the counter existed is included. */
    suspend fun backfill() {
        if (refreshing.value) return
        refreshing.value = true
        try {
            val since = System.currentTimeMillis() - 31L * DAY
            val list = api.listSessions(limit = 500).filter { it.time.updated >= since }
            for (s in list) {
                if ((backfilled[s.id] ?: 0) >= s.time.updated) continue
                val msgs = runCatching { api.messages(s.id, s.directory, 1000) }.getOrNull() ?: continue
                for (m in msgs) if (!m.info.isUser) {
                    record(
                        buildJsonObject {
                            put("role", "assistant"); put("id", m.info.id)
                            m.info.cost?.let { put("cost", it) }
                            m.info.providerID?.let { put("providerID", it) }
                            m.info.modelID?.let { put("modelID", it) }
                            put("time", buildJsonObject {
                                (m.info.time.completed ?: m.info.time.created).let { put("completed", it) }
                            })
                            m.info.tokens?.let { put("tokens", buildJsonObject { put("total", it.sum); put("input", it.input); put("output", it.output); put("reasoning", it.reasoning); put("cache", buildJsonObject { put("read", it.cache.read); put("write", it.cache.write) }) }) }
                        },
                        publish = false,
                    )
                }
                backfilled[s.id] = s.time.updated
            }
            snapshot.value = compute()
            save()
        } finally { refreshing.value = false }
    }

    fun compute(now: Long = System.currentTimeMillis()): UsageSnapshot {
        val auto = prefs.limitAuto
        val prov = if (auto) planProvider() else ""
        val counted = if (auto) setOf(prov) else prefs.limitProviders.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val relevant = recs.values.filter { counted.isEmpty() || it.provider in counted }
        val plan = if (auto) official[prov] else official["opencode-go"]?.takeIf { "opencode-go" in counted || counted.isEmpty() }
        // dollar allowances only mean something for Go (and for limits set by hand); other plans without numbers of
        // their own show what was spent, without a bar against a made-up limit
        val dollars = !auto || prov == "opencode-go"
        fun window(label: String, ms: Long, limit: Double): UsageWindow {
            // the plan's own percent when it has been read: the counter only sees replies that went through this server
            if (plan != null) return plan.windows[label]?.let { (pct, reset) -> UsageWindow(label, pct, 100.0, reset, official = true) }
                ?: UsageWindow(label, 0.0, 0.0, null, official = true)
            val inWin = relevant.filter { it.t > now - ms }
            return UsageWindow(label, inWin.sumOf { it.cost }, if (dollars) limit else 0.0, inWin.minOfOrNull { it.t }?.plus(ms))
        }
        val monthRecs = recs.values.filter { it.t > now - 30 * DAY }
        val byModel = monthRecs.groupBy { it.provider to it.model }.map { (k, v) ->
            ModelUsage(k.first, k.second, v.sumOf { it.cost }, v.sumOf { it.tokens }, v.size)
        }.sortedByDescending { it.cost }
        return UsageSnapshot(
            fiveHour = window("5h", 5 * HOUR, prefs.limit5h),
            week = window("week", 7 * DAY, prefs.limitWeek),
            month = window("month", 30 * DAY, prefs.limitMonth),
            byModel = byModel,
            totalMonth = monthRecs.sumOf { it.cost },
            tracked = recs.size,
            officialAt = plan?.read,
            provider = if (auto) prov else counted.joinToString(","),
            planName = plan?.name ?: if (auto) Graph.catalog.providerName(prov) else "",
            source = plan?.source.orEmpty(),
            daily = run {
                val zone = java.time.ZoneId.systemDefault()
                val today = java.time.LocalDate.now(zone)
                val by = relevant.groupBy { java.time.Instant.ofEpochMilli(it.t).atZone(zone).toLocalDate() }
                (13 downTo 0).map { d -> by[today.minusDays(d.toLong())]?.sumOf { it.cost } ?: 0.0 }
            },
        )
    }

    fun recompute() { snapshot.value = compute() }

    private fun load() {
        runCatching {
            if (!file.exists()) return
            val o = OcJson.parseToJsonElement(file.readText()) as JsonObject
            o.obj("recs")?.forEach { (id, v) ->
                val r = v as? JsonObject ?: return@forEach
                recs[id] = Rec(r.long("t") ?: 0, r.str("p") ?: "", r.str("m") ?: "", r.dbl("c") ?: 0.0, r.long("k") ?: 0)
            }
            o.obj("bf")?.forEach { (id, v) -> (v as? JsonPrimitive)?.content?.toLongOrNull()?.let { backfilled[id] = it } }
        }
    }

    private fun save() {
        Graph.scope.launch(Dispatchers.IO) {
            runCatching {
                val cutoff = System.currentTimeMillis() - 35 * DAY
                recs.entries.removeAll { it.value.t < cutoff }
                val o = buildJsonObject {
                    put("recs", buildJsonObject {
                        recs.forEach { (id, r) ->
                            put(id, buildJsonObject { put("t", r.t); put("p", r.provider); put("m", r.model); put("c", r.cost); put("k", r.tokens) })
                        }
                    })
                    put("bf", buildJsonObject { backfilled.forEach { (id, t) -> put(id, t.toString()) } })
                }
                val tmp = File(file.path + ".tmp")
                tmp.writeText(o.toString())
                tmp.renameTo(file)
            }
        }
    }

    companion object {
        const val HOUR = 3_600_000L
        const val DAY = 24 * HOUR
    }
}
