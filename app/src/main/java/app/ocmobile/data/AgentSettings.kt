package app.ocmobile.data

import app.ocmobile.Graph
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * One agent's own settings, kept in OpenCode's global config (agent.<name>): its model, its instructions,
 * temperature and what it may do without asking. Empty fields keep OpenCode's defaults. Same on both apps.
 */
object AgentSettings {
    class Agent(
        val name: String,
        val description: String = "",
        /** "provider/model", or "" for the one picked in the chat. */
        val model: String = "",
        val prompt: String = "",
        val temperature: String = "",
        /** allow | ask | deny, or "" to leave it to the chat's permission mode. */
        val edit: String = "",
        val bash: String = "",
        val webfetch: String = "",
    )

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.content.orEmpty()

    suspend fun read(name: String): Agent {
        val a = ((runCatching { Graph.api.config() }.getOrNull()?.get("agent") as? JsonObject)?.get(name) as? JsonObject) ?: return Agent(name)
        val perm = a["permission"] as? JsonObject
        return Agent(
            name, a.s("description"), a.s("model"), a.s("prompt"), a.s("temperature"),
            perm?.s("edit").orEmpty(), (perm?.get("bash") as? JsonPrimitive)?.content.orEmpty(), perm?.s("webfetch").orEmpty(),
        )
    }

    /** Agent names are what OpenCode calls them by: lowercase, no spaces. */
    fun slug(name: String) = name.trim().lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-')

    /** Writes the agent; [new] makes it a main agent you can pick in the chat. */
    suspend fun save(a: Agent, new: Boolean = false) {
        Graph.api.patchGlobalConfig(buildJsonObject {
            putJsonObject("agent") {
                putJsonObject(a.name) {
                    if (new) put("mode", "primary")
                    if (a.description.isNotBlank()) put("description", a.description.trim())
                    if (a.model.isNotBlank()) put("model", a.model)
                    if (a.prompt.isNotBlank()) put("prompt", a.prompt.trim())
                    a.temperature.toDoubleOrNull()?.let { put("temperature", it.coerceIn(0.0, 2.0)) }
                    if (a.edit.isNotBlank() || a.bash.isNotBlank() || a.webfetch.isNotBlank()) putJsonObject("permission") {
                        if (a.edit.isNotBlank()) put("edit", a.edit)
                        if (a.bash.isNotBlank()) put("bash", a.bash)
                        if (a.webfetch.isNotBlank()) put("webfetch", a.webfetch)
                    }
                }
            }
        })
        runCatching { Graph.api.disposeAll() }
        runCatching { Graph.catalog.refresh() }
    }
}

/**
 * Profiles: a model, an agent and a permission mode saved under a name ("Code", "Quick", "Offline")
 * and switched in one tap from the model menu. Kept in the app's settings, one per line.
 */
object Profiles {
    class Profile(val name: String, val provider: String, val model: String, val variant: String, val agent: String, val perm: String)

    fun all(): List<Profile> = Graph.prefs.profiles.lines().mapNotNull { l ->
        val f = l.split('\t'); if (f.size < 6) null else Profile(f[0], f[1], f[2], f[3], f[4], f[5])
    }

    private fun store(list: List<Profile>) {
        Graph.prefs.profiles = list.joinToString("\n") { listOf(it.name, it.provider, it.model, it.variant, it.agent, it.perm).joinToString("\t") { s -> s.replace('\t', ' ').replace('\n', ' ') } }
    }

    /** The current model, agent and permission mode under [name] (replaces one with the same name). */
    fun saveCurrent(name: String) {
        val p = Graph.prefs
        store(all().filter { it.name != name.trim() } + Profile(name.trim(), p.providerId, p.modelId, p.variant, p.agent, p.permissionMode))
    }

    fun remove(name: String) = store(all().filter { it.name != name })

    fun apply(pr: Profile) {
        val p = Graph.prefs
        if (pr.provider.isNotBlank()) { p.providerId = pr.provider; p.modelId = pr.model; p.variant = pr.variant }
        if (pr.agent.isNotBlank()) p.agent = pr.agent
        if (pr.perm.isNotBlank()) p.permissionMode = pr.perm
    }

    /** Whether the current setup is this profile (the menu marks it). */
    fun isCurrent(pr: Profile): Boolean {
        val p = Graph.prefs
        return pr.provider == p.providerId && pr.model == p.modelId && pr.agent == p.agent && pr.perm == p.permissionMode
    }
}
