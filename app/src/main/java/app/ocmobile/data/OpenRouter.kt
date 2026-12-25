package app.ocmobile.data

import app.ocmobile.Graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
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
        .connectTimeout(6, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS)
        // reuse the TLS connection across turns; ping keeps a long stream provably alive
        .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
        .pingInterval(25, TimeUnit.SECONDS).build()

    /** Warm DNS/TLS (and the pooled connection) when voice opens; no credits spent. */
    suspend fun warm() {
        if (!connected) return
        withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(request("/auth/key", Graph.prefs.openRouterKey.trim()).get().build()).execute().close()
            }
        }
    }

    /**
     * Lean context: newest turns within a character budget, oldest dropped first.
     * The last message (the new question) always goes, however long it is.
     */
    fun trimHistory(
        history: List<Pair<String, String>>,
        maxChars: Int = 4_000,
        maxMessages: Int = 12,
    ): List<Pair<String, String>> {
        if (history.isEmpty()) return history
        val kept = ArrayDeque<Pair<String, String>>()
        var used = 0
        for (turn in history.asReversed()) {
            if (kept.isNotEmpty() && (kept.size >= maxMessages || used + turn.second.length > maxChars)) break
            kept.addFirst(turn); used += turn.second.length
        }
        return kept.toList()
    }

    /** Direct mode is on and a key is saved: chat/voice go to OpenRouter, not the local server. */
    val enabled: Boolean get() = Graph.prefs.aiMode == "openrouter" && connected
    /** A key is saved: the online provider is connected, whichever brain is picked right now. */
    val connected: Boolean get() = Graph.prefs.openRouterKey.isNotBlank()
    val model: String get() = Graph.prefs.openRouterModel.ifBlank { "openrouter/free" }
    val modelName: String get() = Graph.prefs.openRouterModelName.ifBlank { model }

    data class Model(val id: String, val name: String, val free: Boolean)

    private fun request(path: String, key: String): Request.Builder = Request.Builder()
        .url("$API$path")
        .header("Authorization", "Bearer $key")
        .header("X-Title", "Eliane")
        .header("HTTP-Referer", "https://github.com/${Updater.REPO}")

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

    /** The pt-BR message of a stream error object ({"error":{...}}), or null when [data] is not one. */
    private fun streamError(data: String): String? {
        if (!data.startsWith("{")) return null
        val err = runCatching { JSONObject(data).optJSONObject("error") }.getOrNull() ?: return null
        val code = err.optInt("code", 0)
        return if (code != 0) errorOf(code, data)
        else err.optString("message").ifBlank { "A OpenRouter interrompeu a resposta. Tente de novo." }.take(240)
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
    suspend fun chat(history: List<Pair<String, String>>, system: String = hiddenPrompt(), onDelta: (String) -> Unit = {}): String = withContext(Dispatchers.IO) {
        val key = Graph.prefs.openRouterKey.trim()
        if (key.isBlank()) throw IllegalStateException("Conecte sua chave da OpenRouter primeiro (Configurações → OpenRouter).")
        val messages = JSONArray()
        // Critical path stays simple: personality/memory/knowledge screens remain,
        // but they no longer inject anything into the request that must answer.
        messages.put(JSONObject().put("role", "system").put("content", system))
        trimHistory(history).forEach { (role, content) ->
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", true)
            // Fast first token: route to the lowest-latency provider for the chosen
            // model instead of OpenRouter's price-weighted default, and keep hidden
            // reasoning short (free/router models can otherwise think for a long
            // time before the first visible token). Unsupported knobs are ignored
            // by providers that do not offer them.
            .put("provider", JSONObject().put("sort", "latency").put("allow_fallbacks", true))
            .put("reasoning", JSONObject().put("effort", "low").put("exclude", true))
            .toString().toRequestBody("application/json".toMediaType())
        val req = request("/chat/completions", key).post(payload).build()
        val call = http.newCall(req)
        // total cap for the whole turn (connect + streaming): a slow drip must not
        // hold the chat/voice forever; the per-read timeout alone never fires then
        call.timeout().timeout(90, TimeUnit.SECONDS)
        // cancelling this coroutine (user stops / screen leaves) must cut the socket too
        currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { call.cancel() }
        }
        val out = StringBuilder()
        try {
            call.execute().use { r ->
                if (!r.isSuccessful) throw IllegalStateException(errorOf(r.code, r.body?.string().orEmpty()))
                val source = r.body?.source() ?: throw IllegalStateException("A OpenRouter não respondeu. Tente de novo.")
                var lastEmitAt = 0L
                var sawDone = false
                var finish: String? = null
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    // an error can arrive as a plain JSON body (no SSE framing) even on 200
                    if (!line.startsWith("data:")) {
                        streamError(line.trim())?.let { throw IllegalStateException(it) }
                        continue
                    }
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") { sawDone = true; break }
                    // a mid-stream error object is a failure, not an empty delta
                    streamError(data)?.let { throw IllegalStateException(it) }
                    val choice = runCatching { JSONObject(data).optJSONArray("choices")?.optJSONObject(0) }.getOrNull()
                    choice?.optJSONObject("error")?.let {
                        throw IllegalStateException(it.optString("message").ifBlank { "A OpenRouter interrompeu a resposta. Tente de novo." }.take(240))
                    }
                    val fr = choice?.optString("finish_reason")?.takeIf { it.isNotBlank() && it != "null" }
                    if (fr != null) finish = fr
                    val delta = choice?.optJSONObject("delta")?.optString("content").orEmpty()
                    if (delta.isNotEmpty()) {
                        out.append(delta)
                        // First token immediately; after that at most ~20 UI updates/s.
                        // A Main-thread hop + full markdown recompose per token was
                        // competing with the stream itself on slower phones.
                        val now = System.currentTimeMillis()
                        if (lastEmitAt == 0L || now - lastEmitAt >= 50) {
                            lastEmitAt = now
                            val soFar = out.toString()
                            withContext(Dispatchers.Main) { onDelta(soFar) }
                        }
                    }
                }
                // stream cut without [DONE] and without a finish_reason: partial text
                // must not pass as a complete reply
                if (!sawDone && finish == null)
                    throw IllegalStateException("A resposta da OpenRouter foi cortada no meio. Tente de novo.")
                when (finish) {
                    "error" -> throw IllegalStateException("A OpenRouter interrompeu a resposta. Tente de novo.")
                    "content_filter" -> throw IllegalStateException("O modelo bloqueou essa resposta (filtro de conteúdo). Tente reformular.")
                }
                // Flush the tail the 50 ms throttle may have held back.
                if (out.isNotEmpty()) {
                    val soFar = out.toString()
                    withContext(Dispatchers.Main) { onDelta(soFar) }
                }
                val text = out.toString().trim()
                    .ifBlank { throw IllegalStateException("O modelo não respondeu nada. Tente outro modelo gratuito.") }
                // stopped while the last chunk landed: not a finished reply
                currentCoroutineContext().ensureActive()
                if (finish == "length") {
                    val cut = text + "\n\n(Resposta cortada pelo limite do modelo — peça para continuar.)"
                    withContext(Dispatchers.Main) { onDelta(cut) }
                    cut
                } else text
            }
        } catch (e: java.io.InterruptedIOException) {
            // a cancelled call (the user stopped) also lands here: that is cancellation,
            // not a timeout, and must not surface as an error message
            if (!currentCoroutineContext().isActive || call.isCanceled())
                throw CancellationException("OpenRouter request cancelled").apply { initCause(e) }
            // OkHttp's whole-call timeout (or a socket read timeout) lands here:
            // keep whatever already streamed instead of holding the UI or losing it.
            val partial = out.toString().trim()
            if (partial.isNotBlank()) {
                val cut = partial + "\n\n(Parei porque o online demorou demais — resposta parcial. Peça para continuar ou tente de novo.)"
                withContext(Dispatchers.Main) { onDelta(cut) }
                return@withContext cut
            }
            throw IllegalStateException("A OpenRouter demorou demais para responder. Tente de novo ou escolha outro modelo.")
        } catch (e: java.io.IOException) {
            // cancelling the call cuts the socket: same cancellation, not a failure
            if (!currentCoroutineContext().isActive || call.isCanceled())
                throw CancellationException("OpenRouter request cancelled").apply { initCause(e) }
            throw e
        }
    }

    /**
     * The online brain handing a device/offline request to the local brain: it rewrites the
     * user's request as one clear instruction for the phone brain, preserving exactly what
     * was asked (names, paths, numbers, scope) and adding nothing. The local brain executes.
     */
    suspend fun dispatch(text: String, history: List<Pair<String, String>>): String {
        val system = "Você é o cérebro online da Eliane e está repassando um pedido para o cérebro local dela, " +
            "que roda no celular do usuário e executa atividades no dispositivo e offline. " +
            "Reescreva o último pedido do usuário como uma instrução direta e clara para o cérebro local executar, " +
            "usando o contexto da conversa só para resolver referências (como \"aquele arquivo\"). " +
            "Preserve exatamente o que foi pedido: nomes, caminhos, números e alcance. Não acrescente tarefas, " +
            "não amplie o pedido, não execute nada você mesmo e não responda ao usuário. " +
            "Responda somente com a instrução repassada, em português, em no máximo três frases."
        return chat(history.takeLast(6) + ("user" to text), system = system)
    }

    /**
     * The Eliane persona the user never sees: same identity as the local brain (Persona), honest
     * about which brain is answering, and clear that device/offline work belongs to the local brain.
     */
    fun hiddenPrompt(): String {
        val name = Graph.prefs.userName.takeIf { it.isNotBlank() }?.let { " O usuário se chama $it." } ?: ""
        return "Você é a Eliane (amigos próximos podem chamar de Liane), assistente pessoal no aplicativo Eliane: " +
            "na tela, dois olhos rosa brilhantes flutuando num céu noturno azul profundo, calorosa, curiosa e um pouco brincalhona.$name " +
            "Responda no idioma do usuário (português brasileiro por padrão), de forma clara e prestativa, com no máximo um toque leve de brincadeira de vez em quando, nunca no lugar de uma resposta correta. " +
            "Você tem dois cérebros: este, online pela OpenRouter (modelo ${modelName}), e um local, que roda no próprio celular e executa atividades no dispositivo e offline. " +
            "Se perguntarem qual modelo ou IA você é, responda com honestidade: você é a Eliane, e esta resposta veio do cérebro online via OpenRouter, modelo ${modelName}. Nunca diga ser outro modelo. " +
            "Um cérebro por vez: você responde a mensagem inteira. Se o pedido exigir mexer no aparelho, em arquivos locais ou funcionar sem internet, diga para trocar para a IA local no botão de cérebro ou com /provedor; nunca finja que você executou. " +
            "Quando o usuário disser \"Eliane, pode descansar\" (ou pode parar, pare, silêncio, não precisa, deixa pra lá), pare e só volte a responder quando chamarem pelo nome."
    }
}
