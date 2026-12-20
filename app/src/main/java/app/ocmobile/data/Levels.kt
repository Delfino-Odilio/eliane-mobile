package app.ocmobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ocmobile.Graph
import app.ocmobile.api.ModelInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Reasoning levels: their names and the tester. A model only offers the levels its provider's defaults list
 * (often three of five), so the tester adds the missing ones to the global config the way the model's own
 * levels are written, asks the model once at each level, and switches off the ones the provider refuses.
 */
object Levels {
    class Level(val id: String, val title: String, val sub: String, val bars: Int)

    val ALL = listOf(
        Level("none", "None", "Answers at once, without thinking", 0),
        Level("minimal", "Minimal", "Barely thinks, answers fast", 1),
        Level("low", "Low", "Quick and light on tokens", 1),
        Level("medium", "Medium", "A balance of speed and depth", 2),
        Level("high", "High", "Deep analysis and hard code", 3),
        Level("xhigh", "Extra High", "The most depth for hard tasks", 4),
        Level("max", "Max", "The largest thinking budget", 4),
    )
    /** What the tester tries on every model. */
    val TESTED = listOf("low", "medium", "high", "xhigh", "max")

    fun of(id: String) = ALL.firstOrNull { it.id == id } ?: Level(id, id.replaceFirstChar { it.uppercase() }, "", 2)
    fun title(id: String) = if (id.isBlank()) "Auto" else of(id).title

    /** The model's levels, weakest first. */
    fun ordered(m: ModelInfo?): List<String> =
        m?.variantNames.orEmpty().sortedBy { n -> ALL.indexOfFirst { it.id == n }.let { if (it < 0) 99 else it } }

    sealed class Result {
        object Running : Result()
        class Works(val reasoning: Long) : Result()
        class Failed(val why: String) : Result()
    }

    /** Results of the last test, by "provider/model/level". */
    val results = mutableStateMapOf<String, Result>()
    /** "provider/model" while its test runs. */
    var running by mutableStateOf<String?>(null)
        private set

    fun result(pid: String, mid: String, level: String) = results["$pid/$mid/$level"]

    // a probe session lives outside the chats, so it never shows in the list
    private const val DIR = "/tmp"
    private const val ASK = "Reply with the single word OK." // i18n-ignore

    suspend fun test(pid: String, mid: String) {
        if (running != null) return
        val m = Graph.catalog.model(pid, mid) ?: return
        running = "$pid/$mid"
        try {
            TESTED.forEach { results.remove("$pid/$mid/$it") }
            val have = m.variants.orEmpty()
            val missing = TESTED.filter { it !in have }
            if (missing.isNotEmpty()) {
                patch(pid, mid, missing.associateWith { make(have, it) })
                Graph.catalog.refresh()
            }
            for (lv in TESTED) {
                results["$pid/$mid/$lv"] = Result.Running
                results["$pid/$mid/$lv"] = probe(pid, mid, lv)
            }
            val refused = TESTED.filter { results["$pid/$mid/$it"] is Result.Failed }
            // every level failing says the model is down or out of its limit, not that the levels are wrong
            if (refused.isNotEmpty() && refused.size < TESTED.size) patch(pid, mid, refused.associateWith { buildJsonObject { put("disabled", true) } })
            Graph.catalog.refresh()
            val p = Graph.prefs
            if (p.providerId == pid && p.modelId == mid && p.variant in refused && refused.size < TESTED.size) p.variant = ""
        } finally {
            running = null
        }
    }

    /** A new level written like the model's own: the level name inside an existing one swapped for the new name. */
    private fun make(have: Map<String, JsonObject>, level: String): JsonObject {
        val like = have.entries.firstOrNull { (k, v) -> mentions(v, k) }
        val body = like?.let { swap(it.value, it.key, level) as JsonObject } ?: buildJsonObject { put("reasoningEffort", level) }
        // a level switched off by an earlier test comes back on
        return JsonObject(body + ("disabled" to JsonPrimitive(false)))
    }

    private fun mentions(e: JsonElement, s: String): Boolean = when (e) {
        is JsonPrimitive -> e.isString && e.content == s
        is JsonObject -> e.values.any { mentions(it, s) }
        is JsonArray -> e.any { mentions(it, s) }
    }

    private fun swap(e: JsonElement, from: String, to: String): JsonElement = when (e) {
        is JsonPrimitive -> if (e.isString && e.content == from) JsonPrimitive(to) else e
        is JsonObject -> JsonObject(e.mapValues { swap(it.value, from, to) })
        is JsonArray -> JsonArray(e.map { swap(it, from, to) })
    }

    private suspend fun patch(pid: String, mid: String, variants: Map<String, JsonObject>) {
        Graph.api.patchGlobalConfig(buildJsonObject {
            put("provider", buildJsonObject {
                put(pid, buildJsonObject { put("models", buildJsonObject { put(mid, buildJsonObject { put("variants", JsonObject(variants)) }) }) })
            })
        })
    }

    private suspend fun probe(pid: String, mid: String, level: String): Result {
        val api = Graph.api
        val s = runCatching { api.createSession(DIR, "Reasoning level test") }.getOrElse { return Result.Failed(it.message ?: "No session") } // i18n-ignore
        HiddenSessions.add(s.id)
        try {
            api.promptAsync(s.id, DIR, buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", ASK) }) }, pid, mid, null, level)
            return withTimeoutOrNull(120_000) {
                while (true) {
                    delay(1500)
                    val a = runCatching { api.messages(s.id, DIR, 10) }.getOrNull()?.lastOrNull { !it.info.isUser } ?: continue
                    a.info.errorMessage?.let { return@withTimeoutOrNull Result.Failed(it) }
                    if (a.info.time.completed != null) return@withTimeoutOrNull Result.Works(a.info.tokens?.reasoning ?: 0)
                }
                @Suppress("UNREACHABLE_CODE") null
            } ?: Result.Failed("No answer in 2 minutes")
        } catch (e: Exception) {
            return Result.Failed(e.message ?: "No answer")
        } finally {
            runCatching { api.abort(s.id, DIR) }
            runCatching { api.deleteSession(s.id, DIR) }
        }
    }
}
