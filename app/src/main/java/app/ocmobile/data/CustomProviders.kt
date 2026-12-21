package app.ocmobile.data

import app.ocmobile.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Your own model server (issue #8): anything that speaks the OpenAI or Anthropic API (vLLM, Ollama,
 * LM Studio, llama.cpp, a proxy), plus Pollinations with a key. It is written to OpenCode's global config
 * as a provider of its own, so its models show in the model menu like any other. The same on both apps.
 */
object CustomProviders {
    /** openai: /v1/chat/completions, the key as a Bearer token. anthropic: /v1/messages, the key as x-api-key. */
    enum class Kind(val title: String, val npm: String, val hint: String) {
        OpenAI("OpenAI-compatible", "@ai-sdk/openai-compatible", "vLLM, LM Studio, llama.cpp, OpenRouter-like proxies"),
        Ollama("Ollama", "@ai-sdk/openai-compatible", "Ollama on this or another computer"),
        Anthropic("Anthropic-compatible", "@ai-sdk/anthropic", "Servers that speak the Messages API"),
    }

    const val POLLINATIONS_KEY_ID = "pollinations-key"
    const val POLLINATIONS_BASE = "https://gen.pollinations.ai/v1"
    private const val MARK = "eliane-custom"

    /** context and output: what the server says about the model in GET /models, 0 when it doesn't. */
    class Model(val id: String, val name: String, val context: Long = 0, val output: Long = 0)

    /**
     * Without a context size OpenCode never compacts a chat (it only does when it knows the window), so every
     * step of an agent sent the whole history and the requests grew until the provider cut them off midway
     * ("stream interrupted", "check your spending"). A model the server says nothing about gets 128k, which is
     * small enough for most and only means compacting early for the rest; the output cap is what OpenCode
     * asked for anyway.
     */
    private const val CONTEXT = 128_000L
    private const val OUTPUT = 32_000L

    private fun kotlinx.serialization.json.JsonObjectBuilder.limit(context: Long = 0, output: Long = 0) {
        val c = context.takeIf { it > 0 } ?: CONTEXT
        putJsonObject("limit") { put("context", c); put("output", (output.takeIf { it > 0 } ?: OUTPUT).coerceAtMost(c / 2)) }
    }

    private fun JsonObject.long(vararg keys: String): Long =
        keys.firstNotNullOfOrNull { k -> (this[k] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()?.takeIf { it > 0 } } ?: 0

    /** "http://host:11434" for Ollama becomes ".../v1"; a trailing slash goes. */
    fun normalize(kind: Kind, url: String): String {
        var u = url.trim().trimEnd('/')
        if (u.isNotEmpty() && !u.startsWith("http")) u = "http://$u"
        if (kind == Kind.Ollama && !u.endsWith("/v1")) u += "/v1"
        return u
    }

    fun slug(name: String) = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "custom" }.take(32)

    /** Asks the server which models it has (GET /models); an empty list when it doesn't say. */
    suspend fun fetchModels(kind: Kind, base: String, key: String): List<Model> = withContext(Dispatchers.IO) {
        // a chave iria no cabeçalho: HTTP público bloqueado antes de conectar
        HttpGuard.requireSafe(base)
        val c = java.net.URL("$base/models").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 15000
        if (key.isNotBlank()) {
            if (kind == Kind.Anthropic) { c.setRequestProperty("x-api-key", key); c.setRequestProperty("anthropic-version", "2023-06-01") }
            else c.setRequestProperty("Authorization", "Bearer $key") // i18n-ignore
        }
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) error("The server answered $code: " + body.take(200))
        val root = runCatching { Json.parseToJsonElement(body) }.getOrNull()
        val arr = (root as? JsonObject)?.get("data") as? JsonArray ?: (root as? JsonObject)?.get("models") as? JsonArray ?: root as? JsonArray ?: JsonArray(emptyList())
        arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = (o["id"] ?: o["name"] ?: o["model"])?.let { (it as? JsonPrimitive)?.content } ?: return@mapNotNull null
            // OpenRouter-likes say context_length, vLLM max_model_len, others context_window
            val top = o["top_provider"] as? JsonObject
            Model(
                id, (o["display_name"] as? JsonPrimitive)?.content ?: id,
                o.long("context_length", "context_window", "max_model_len", "max_context_length").takeIf { it > 0 } ?: top?.long("context_length") ?: 0,
                o.long("max_completion_tokens", "max_output_tokens").takeIf { it > 0 } ?: top?.long("max_completion_tokens") ?: 0,
            )
        }.distinctBy { it.id }.sortedBy { it.id }
    }

    /** Writes the provider to the global config and makes it visible right away. */
    suspend fun save(id: String, name: String, kind: Kind, base: String, key: String, models: List<Model>, priced: Boolean = false) {
        // provedor público por HTTP nem é guardado: chave e conversa iriam em claro
        HttpGuard.requireSafe(base)
        val disabled = disabledList().filter { it != id }
        Graph.api.patchGlobalConfig(buildJsonObject {
            putJsonArray("disabled_providers") { disabled.forEach { add(JsonPrimitive(it)) } }
            putJsonObject("provider") {
                putJsonObject(id) {
                    put("name", name)
                    put("npm", kind.npm)
                    putJsonObject("options") {
                        put("baseURL", base)
                        // Ollama and most local servers take any key; OpenCode wants one set
                        put("apiKey", key.ifBlank { "none" })
                        put(MARK, kind.name)
                    }
                    putJsonObject("models") {
                        models.forEach { m ->
                            putJsonObject(m.id) {
                                put("name", m.name); put("tool_call", true)
                                // OpenCode offers effort levels only for models marked as thinking ones
                                if (thinks(m.id)) put("reasoning", true)
                                // without this OpenCode keeps photos from the model and it answers that it can't see them
                                if (sees(m.id)) seeing()
                                limit(m.context, m.output)
                                // a paid service shouldn't be counted as free when a free model is looked for
                                if (priced) putJsonObject("cost") { put("input", 0.15); put("output", 0.6) }
                            }
                        }
                    }
                }
            }
        })
        runCatching { Graph.api.disposeAll() }
        runCatching { Graph.catalog.refresh() }
    }

    /**
     * Model ids typed by hand for any connected provider, also a built-in one (OpenAI, OpenRouter…): a model the
     * catalogue doesn't list yet, or one your plan has under another name. Added to that provider in the config.
     */
    suspend fun addModels(providerId: String, ids: List<String>) {
        if (ids.isEmpty()) return
        Graph.api.patchGlobalConfig(buildJsonObject {
            putJsonObject("provider") {
                putJsonObject(providerId) {
                    putJsonObject("models") {
                        ids.forEach { mid ->
                            putJsonObject(mid) {
                                put("name", mid); put("tool_call", true)
                                if (thinks(mid)) put("reasoning", true)
                                if (sees(mid)) seeing()
                                limit()
                            }
                        }
                    }
                }
            }
        })
        runCatching { Graph.api.disposeAll() }
        runCatching { Graph.catalog.refresh() }
    }

    /**
     * Models that think before answering, by their id: GPT-5 and later, o-series, DeepSeek, Qwen, Kimi, GLM,
     * Grok, Claude, Gemini 2.5+. A server is only asked for a level when the model is marked, so a wrong
     * guess for an unknown id costs nothing.
     */
    private val THINKING = Regex(
        "gpt-?[5-9]|(^|[/:_-])o[1-9]($|[-.])|deepseek|qwq|qwen-?3|kimi|glm-?[45]|grok-?[3-9]|claude|gemini-?([3-9]|2\\.5)|magistral|minimax|thinking|reason",
        RegexOption.IGNORE_CASE,
    )

    fun thinks(modelId: String) = THINKING.containsMatchIn(modelId)

    /**
     * Models that take pictures, by their id: GPT-4o, 4.1 and 5+, Claude, Gemini, Grok 4+, Llama 4, Pixtral,
     * Mistral Medium and Small 3.1+, Kimi K2.5+, GLM V, Qwen VL and anything named vision or vl.
     */
    private val VISION = Regex(
        "gpt-?4o|gpt-?4\\.1|gpt-?[5-9]|claude|gemini|grok-?[4-9]|llama-?4|pixtral|mistral-(medium|small-3\\.[1-9])|kimi-?k2\\.[5-9]|glm-?4\\.\\dv|[-_]vl\\b|vision",
        RegexOption.IGNORE_CASE,
    )

    fun sees(modelId: String) = VISION.containsMatchIn(modelId)

    private fun kotlinx.serialization.json.JsonObjectBuilder.seeing() {
        put("attachment", true)
        putJsonObject("modalities") {
            put("input", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("text")); add(kotlinx.serialization.json.JsonPrimitive("image")) })
            put("output", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("text")) })
        }
    }

    /**
     * Providers added before the thinking, picture and size marks existed get them now: effort levels, photos
     * that reach the model, and a context size so long chats get compacted.
     */
    suspend fun markThinking() {
        val cfg = runCatching { Graph.api.config() }.getOrNull() ?: return
        val prov = cfg["provider"] as? JsonObject ?: return
        val patch = buildJsonObject {
            prov.forEach { (id, v) ->
                val o = v as? JsonObject ?: return@forEach
                if ((o["options"] as? JsonObject)?.get(MARK) == null) return@forEach
                val models = (o["models"] as? JsonObject)?.filter { (mid, mv) ->
                    val m = mv as? JsonObject
                    (thinks(mid) && m?.get("reasoning") == null) || (sees(mid) && m?.get("modalities") == null) || m?.get("limit") == null
                } ?: return@forEach
                if (models.isEmpty()) return@forEach
                putJsonObject(id) { putJsonObject("models") { models.forEach { (mid, mv) -> putJsonObject(mid) {
                    if (thinks(mid) && (mv as? JsonObject)?.get("reasoning") == null) put("reasoning", true)
                    if (sees(mid) && (mv as? JsonObject)?.get("modalities") == null) seeing()
                    if ((mv as? JsonObject)?.get("limit") == null) limit()
                } } } }
            }
        }
        // provedor customizado guardado antes do HttpGuard com HTTP público: desliga,
        // senão o servidor local continuaria mandando chave e conversa em claro
        val off = disabledList(cfg)
        val unsafe = prov.mapNotNull { (id, v) ->
            val opts = (v as? JsonObject)?.get("options") as? JsonObject ?: return@mapNotNull null
            if (opts[MARK] == null || id in off) return@mapNotNull null
            val base = (opts["baseURL"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            if (HttpGuard.isSafe(base)) null else id
        }
        if (patch.isEmpty() && unsafe.isEmpty()) return
        Graph.api.patchGlobalConfig(buildJsonObject {
            if (patch.isNotEmpty()) put("provider", patch)
            if (unsafe.isNotEmpty()) putJsonArray("disabled_providers") { (off + unsafe).distinct().forEach { add(JsonPrimitive(it)) } }
        })
        if (unsafe.isNotEmpty()) Graph.chats.toasts.tryEmit("Provedor com HTTP público desativado por segurança: " + unsafe.joinToString(", ") + ". Reconfigure com HTTPS ou rede local.")
        // the reload cuts off a reply in progress ("All fibers interrupted without error"), and this runs as the
        // server comes up, right when a chat may be resuming: wait until every chat is idle, up to ten minutes,
        // else the patch is read on the next server start
        Graph.scope.launch {
            kotlinx.coroutines.withTimeoutOrNull(600_000) { Graph.chats.statuses.first { s -> s.values.none { it == "busy" || it == "retry" } } } ?: return@launch
            runCatching { Graph.api.disposeAll() }
            runCatching { Graph.catalog.refresh() }
        }
    }

    /** The address a provider was given in the config, null when it uses its own default one. */
    suspend fun baseUrl(id: String): String? =
        ((((Graph.api.config()["provider"] as? JsonObject)?.get(id) as? JsonObject)?.get("options") as? JsonObject)?.get("baseURL") as? JsonPrimitive)?.content

    /**
     * A connected provider's address and key changed in place, models kept: empty means leave it as it is. Your
     * own servers keep the key in the config, built-in providers in OpenCode's sign-ins.
     */
    suspend fun edit(id: String, base: String, key: String) {
        if (base.isNotBlank()) HttpGuard.requireSafe(base.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" })
        val custom = isCustom(id, runCatching { Graph.api.config() }.getOrNull())
        if (base.isNotBlank() || custom && key.isNotBlank()) Graph.api.patchGlobalConfig(buildJsonObject {
            putJsonObject("provider") { putJsonObject(id) { putJsonObject("options") {
                if (base.isNotBlank()) put("baseURL", base.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" })
                if (custom && key.isNotBlank()) put("apiKey", key.trim())
            } } }
        })
        if (!custom && key.isNotBlank()) Graph.api.setApiKey(id, key.trim())
    }

    /** OpenCode merges config patches, so a provider can't be deleted from it: it is switched off instead. */
    suspend fun remove(id: String) {
        val off = (disabledList() + id).distinct()
        Graph.api.patchGlobalConfig(buildJsonObject { putJsonArray("disabled_providers") { off.forEach { add(JsonPrimitive(it)) } } })
        runCatching { Graph.api.disposeAll() }
        runCatching { Graph.catalog.refresh() }
    }

    /** Back on after a new key or sign-in: a provider disconnected earlier stays in disabled_providers otherwise. */
    suspend fun enable(id: String) {
        val off = disabledList()
        if (id !in off) return
        Graph.api.patchGlobalConfig(buildJsonObject { putJsonArray("disabled_providers") { off.filter { it != id }.forEach { add(JsonPrimitive(it)) } } })
    }

    /** The providers added here (they carry our mark), switched-off ones left out. */
    suspend fun list(): List<Pair<String, String>> {
        val cfg = runCatching { Graph.api.config() }.getOrNull() ?: return emptyList()
        val off = disabledList(cfg)
        val prov = cfg["provider"] as? JsonObject ?: return emptyList()
        return prov.mapNotNull { (id, v) ->
            val o = v as? JsonObject ?: return@mapNotNull null
            val opts = o["options"] as? JsonObject ?: return@mapNotNull null
            if (opts[MARK] == null || id in off) null else id to ((o["name"] as? JsonPrimitive)?.content ?: id)
        }
    }

    fun isCustom(id: String, cfg: JsonObject?): Boolean =
        ((cfg?.get("provider") as? JsonObject)?.get(id) as? JsonObject)?.get("options")?.let { (it as? JsonObject)?.get(MARK) } != null

    private suspend fun disabledList(cfg: JsonObject? = null): List<String> =
        ((cfg ?: runCatching { Graph.api.config() }.getOrNull())?.get("disabled_providers") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()

    private val Json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
}
