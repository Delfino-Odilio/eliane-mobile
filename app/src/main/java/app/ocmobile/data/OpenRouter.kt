package app.ocmobile.data

import app.ocmobile.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * OpenRouter direct mode: chat and voice talk straight to openrouter.ai with the user's own
 * API key (created by them at https://openrouter.ai/keys and pasted in the app). The key is
 * kept only in the phone's preferences — never in the repo, never logged. No local OpenCode
 * server or proot is involved, so Android closing the local environment doesn't cut the chat.
 */
object OpenRouter {
    const val KEYS_URL = "https://openrouter.ai/keys"
    private const val API = "https://openrouter.ai/api/v1"

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS).build()

    /** Direct mode is on and a key is saved: chat/voice go to OpenRouter, not the local server. */
    val enabled: Boolean get() = Graph.prefs.aiMode == "openrouter" && Graph.prefs.openRouterKey.isNotBlank()
    val model: String get() = Graph.prefs.openRouterModel.ifBlank { "openrouter/free" }
    val modelName: String get() = Graph.prefs.openRouterModelName.ifBlank { model }

    /** Text typed on the home screen, carried into the direct chat to send itself. */
    @Volatile var pendingText: String? = null

    data class Model(val id: String, val name: String, val free: Boolean)

    private fun request(path: String, key: String): Request.Builder = Request.Builder()
        .url("$API$path")
        .header("Authorization", "Bearer $key")
        .header("X-Title", "Eliane")
        .header("HTTP-Referer", "https://github.com/Delfino-Odilio/eliane-mobile")

    private fun errorOf(code: Int, body: String): String {
        val msg = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull().orEmpty()
        return when {
            code == 401 || code == 403 -> "Chave recusada pela OpenRouter. Confira se copiou a chave inteira (começa com sk-or-)."
            code == 402 -> "Sem créditos na OpenRouter para esse modelo. Escolha um modelo gratuito ou adicione créditos no site."
            code == 429 -> "Limite de uso atingido na OpenRouter. Espere um pouco ou escolha outro modelo."
            msg.isNotBlank() -> msg.take(240)
            else -> "A OpenRouter respondeu com erro $code. Tente de novo."
        }
    }

    /** Checks a key against the API; returns a friendly label on success, throws with a pt-BR message otherwise. */
    suspend fun validate(key: String): String = withContext(Dispatchers.IO) {
        val k = key.trim()
        if (k.isBlank()) throw IllegalStateException("Cole a chave da OpenRouter primeiro.")
        val req = request("/auth/key", k).get().build()
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw IllegalStateException(errorOf(r.code, body))
            val data = runCatching { JSONObject(body).optJSONObject("data") }.getOrNull()
            val label = data?.optString("label").orEmpty()
            val freeTier = data?.optBoolean("is_free_tier", false) == true
            when {
                label.isNotBlank() -> "Chave válida ($label)"
                freeTier -> "Chave válida (conta gratuita)"
                else -> "Chave válida"
            }
        }
    }

    /** Models from the API, free ones first; empty on any error (the default free router still works). */
    suspend fun models(): List<Model> = withContext(Dispatchers.IO) {
        runCatching {
            val req = request("/models", Graph.prefs.openRouterKey.trim()).get().build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use emptyList()
                val arr = JSONObject(r.body?.string().orEmpty()).optJSONArray("data") ?: return@use emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val m = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = m.optString("id"); if (id.isBlank()) return@mapNotNull null
                    val pricing = m.optJSONObject("pricing")
                    fun zero(field: String) = pricing?.optString(field)?.toDoubleOrNull()?.let { it == 0.0 } ?: false
                    val free = id.endsWith(":free") || (zero("prompt") && zero("completion"))
                    Model(id, m.optString("name").ifBlank { id }, free)
                }.sortedWith(compareByDescending<Model> { it.free }.thenBy { it.name.lowercase() })
            }
        }.getOrDefault(emptyList())
    }

    /**
     * One chat turn with streaming: [history] is (role, content) pairs, oldest first, ending with
     * the new user message. [onDelta] receives the reply text so far as it arrives.
     * Returns the full reply; throws with a pt-BR message on failure.
     */
    suspend fun chat(history: List<Pair<String, String>>, onDelta: (String) -> Unit = {}): String = withContext(Dispatchers.IO) {
        val key = Graph.prefs.openRouterKey.trim()
        if (key.isBlank()) throw IllegalStateException("Conecte sua chave da OpenRouter primeiro (Configurações → OpenRouter).")
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content",
            "Você é a Eliane, assistente pessoal do Delfino. Responda em português brasileiro, de forma clara, curta e prestativa."))
        history.takeLast(30).forEach { (role, content) ->
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", true)
            .toString().toRequestBody("application/json".toMediaType())
        val req = request("/chat/completions", key).post(payload).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException(errorOf(r.code, r.body?.string().orEmpty()))
            val source = r.body?.source() ?: throw IllegalStateException("A OpenRouter não respondeu. Tente de novo.")
            val out = StringBuilder()
            while (true) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val delta = runCatching {
                    JSONObject(data).optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("delta")?.optString("content").orEmpty()
                }.getOrDefault("")
                if (delta.isNotEmpty()) {
                    out.append(delta)
                    val soFar = out.toString()
                    withContext(Dispatchers.Main) { onDelta(soFar) }
                }
            }
            out.toString().trim().ifBlank { throw IllegalStateException("O modelo não respondeu nada. Tente outro modelo gratuito.") }
        }
    }
}
