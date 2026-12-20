package app.ocmobile.data

import app.ocmobile.Graph
import org.json.JSONObject
import java.io.File

/**
 * Free fallback routes for when Zen's built-in free models hit the server limit
 * (it's counted on Zen's side, doesn't always reset and doesn't depend on the client):
 *  - GitHub Copilot: the sign-in is there, but OpenCode server 1.19.4 hides Copilot models unless the API marks them
 *    "model_picker_enabled", so the models that really answer on the free plan are added as our own provider;
 *  - Pollinations used to be the no-account route, but since November 2026 it refuses any prompt over 16,000
 *    characters without a key, and OpenCode's own prompt with its tools is longer: it is switched off (retirePollinations).
 * Everything is written to the global opencode.jsonc inside the environment.
 */
object FreeModels {
    const val COPILOT_ID = "copilot-chat"
    const val POLLINATIONS_ID = "pollinations"
    const val COPILOT_DEFAULT = "gpt-4.1-2025-04-14"
    const val POLLINATIONS_DEFAULT = "openai-fast"

    private val configFile get() = Graph.paths.host("/root/.config/opencode/opencode.jsonc")
    private val authFile get() = Graph.paths.host("/root/.local/share/opencode/auth.json")

    private fun copilotToken(): String? = runCatching {
        JSONObject(authFile.readText()).optJSONObject("github-copilot")?.optString("refresh")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun copilotAvailable(): Boolean = copilotToken() != null

    fun isEnabled(providerId: String): Boolean = runCatching {
        JSONObject(configFile.readText()).optJSONObject("provider")?.has(providerId) == true
    }.getOrDefault(false)

    private fun model(name: String, context: Int, output: Int, tools: Boolean, reasoning: Boolean, images: Boolean) = JSONObject()
        .put("name", name).put("tool_call", tools).put("reasoning", reasoning).put("attachment", images)
        .put("limit", JSONObject().put("context", context).put("output", output))

    private fun disabledList(): List<String> = runCatching {
        val arr = JSONObject(configFile.readText()).optJSONArray("disabled_providers") ?: return emptyList()
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())

    /** Applied through the server: it writes the global config and picks it up at once (editing the file by hand would need a restart). */
    private suspend fun apply(providerId: String, block: JSONObject?) {
        val disabled = disabledList().filter { it != providerId }.toMutableList()
        if (block == null) disabled.add(providerId)
        val patch = JSONObject().put("disabled_providers", org.json.JSONArray(disabled))
        if (block != null) patch.put("provider", JSONObject().put(providerId, block))
        Graph.api.patchGlobalConfig(app.ocmobile.api.OcJson.parseToJsonElement(patch.toString()) as kotlinx.serialization.json.JsonObject)
    }

    /** Copilot models that answer on the free plan via /chat/completions. */
    /** [select] = false: only add the models without changing the selected one (GitHub sign-in shouldn't force Copilot). */
    suspend fun enableCopilot(select: Boolean = true): Boolean {
        val token = copilotToken() ?: return false
        apply(
            COPILOT_ID,
            JSONObject()
                .put("name", "GitHub Copilot") // i18n-ignore
                .put("npm", "@ai-sdk/openai-compatible")
                .put(
                    "options",
                    JSONObject().put("baseURL", base(COPILOT_ID)).put("apiKey", token).put(
                        "headers",
                        JSONObject().put("Copilot-Integration-Id", "vscode-chat").put("Editor-Version", "vscode/1.107.0").put("User-Agent", "opencode-mobile"),
                    ),
                )
                .put(
                    "models",
                    JSONObject()
                        .put("gpt-4.1-2025-04-14", model("GPT-4.1", 128000, 16384, true, false, true)) // i18n-ignore
                        .put("gpt-4o-2024-11-20", model("GPT-4o", 128000, 16384, true, false, true)) // i18n-ignore
                        .put("gpt-4o-mini-2024-07-18", model("GPT-4o mini", 128000, 16384, true, false, true)), // i18n-ignore
                ),
        )
        if (select) finish(COPILOT_ID, COPILOT_DEFAULT) else { runCatching { Graph.api.disposeAll() }; runCatching { Graph.catalog.refresh() }; Vault.save() }
        return true
    }

    /**
     * Installs that fell back to Pollinations got "Prompt too long for the free Classic API" on every message,
     * even "hi": switch it off and move the chat to another free model (or leave the choice to the model menu).
     */
    suspend fun retirePollinations() {
        if (!isEnabled(POLLINATIONS_ID) || POLLINATIONS_ID in disabledList()) return
        disable(POLLINATIONS_ID)
        val p = Graph.prefs
        if (p.providerId != POLLINATIONS_ID) return
        val next = Limits.nextFree()
        if (next != null) { p.providerId = next.first; p.modelId = next.second; p.variant = "" }
        else { p.providerId = ""; p.modelId = "" }
        Graph.chats.toasts.tryEmit("Pollinations no longer works without a key. " + (next?.let { "Switched to ${it.third}." } ?: "Pick another model.")) // i18n-ignore
    }

    /** On this phone the provider goes through ToolCallFix; a computer can't reach the phone's localhost. */
    private fun base(providerId: String) =
        if (Graph.devices.isRemote) ToolCallFix.upstream.getValue(providerId) else ToolCallFix.baseUrl(providerId)

    /** Entries added before beta-5 point straight at the provider: move them to the proxy. */
    suspend fun routeThroughFix() {
        if (Graph.devices.isRemote) return
        val prov = runCatching { JSONObject(configFile.readText()).optJSONObject("provider") }.getOrNull() ?: return
        val off = disabledList()
        for (id in ToolCallFix.upstream.keys) {
            if (id in off) continue     // apply() would switch it back on
            val block = prov.optJSONObject(id) ?: continue
            val opts = block.optJSONObject("options") ?: continue
            if (opts.optString("baseURL") == base(id)) continue
            opts.put("baseURL", base(id))
            runCatching { apply(id, block) }
        }
    }

    suspend fun disable(providerId: String) {
        runCatching { apply(providerId, null) }
        runCatching { Graph.catalog.refresh() }
        Vault.save()
    }

    private suspend fun finish(providerId: String, modelId: String) {
        runCatching { Graph.api.disposeAll() }
        runCatching { Graph.catalog.refresh() }
        Graph.prefs.providerId = providerId; Graph.prefs.modelId = modelId; Graph.prefs.variant = ""
        Vault.save()
    }
}
