package app.ocmobile.data

import app.ocmobile.Graph
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Integrations (issue #7): the plumbing for bots and bridges (Telegram, Discord, anything), not the bots
 * themselves. An integration is a folder in OpenCode's config, integrations/<name>, with integration.json:
 *   { "name": "...", "description": "...", "command": "python3 bot.py",
 *     "settings": [ { "key": "TELEGRAM_TOKEN", "label": "Bot token", "secret": true } ] }
 * Eliane lists them, keeps the settings you fill in (settings.json, next to it, never sent anywhere),
 * starts and stops the command with the settings and OPENCODE_URL / OPENCODE_SERVER_PASSWORD in its
 * environment. The bot talks to OpenCode's HTTP API itself, so its chats are ordinary sessions and show
 * in the chat list with their history. The agent can write new ones: the skill below describes the format.
 * The same on both apps.
 */
object Integrations {
    class Setting(val key: String, val label: String, val secret: Boolean)
    class Integration(val id: String, val name: String, val description: String, val command: String, val settings: List<Setting>, val dir: File)

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; prettyPrint = true }
    /** Running ones by id. */
    val running = mutableStateMapOf<String, Process>()

    val root: File get() = Graph.paths.host("/root/.config/opencode/integrations")

    fun all(): List<Integration> = root.listFiles()?.filter { it.isDirectory }?.mapNotNull { d ->
        val m = runCatching { json.parseToJsonElement(File(d, "integration.json").readText()) as JsonObject }.getOrNull() ?: return@mapNotNull null
        fun s(k: String) = (m[k] as? JsonPrimitive)?.content.orEmpty()
        val settings = (m["settings"] as? JsonArray)?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val key = (o["key"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            Setting(key, (o["label"] as? JsonPrimitive)?.content ?: key, (o["secret"] as? JsonPrimitive)?.content == "true")
        }.orEmpty()
        Integration(d.name, s("name").ifBlank { d.name }, s("description"), s("command"), settings, d)
    }?.sortedBy { it.name.lowercase() }.orEmpty()

    fun values(i: Integration): Map<String, String> = runCatching {
        (json.parseToJsonElement(File(i.dir, "settings.json").readText()) as JsonObject).mapValues { (it.value as? JsonPrimitive)?.content.orEmpty() }
    }.getOrDefault(emptyMap())

    fun saveValues(i: Integration, v: Map<String, String>) {
        val f = File(i.dir, "settings.json")
        f.writeText(json.encodeToString(JsonObject.serializer(), buildJsonObject { v.forEach { (k, x) -> put(k, x) } }))
        runCatching { f.setReadable(false, false); f.setReadable(true, true) }
    }

    fun isRunning(id: String) = running[id]?.isAlive == true

    fun start(i: Integration) {
        if (isRunning(i.id) || i.command.isBlank()) return
        val env = values(i) + mapOf("OPENCODE_URL" to "http://127.0.0.1:${Graph.prefs.serverPort}", "OPENCODE_SERVER_PASSWORD" to Graph.prefs.serverPassword, "ELIANE_INTEGRATION" to i.id)
        val log = File(i.dir, "integration.log").also { if (it.length() > 1_000_000) it.delete() }
        // inside Ubuntu, like the server: the bot sees the same files and tools as the agent
        running[i.id] = Graph.runtime.startGuest(listOf("/bin/bash", "-lc", i.command), "/root/.config/opencode/integrations/${i.id}", env, log)
    }

    fun stop(id: String) { running.remove(id)?.let { p -> p.destroy(); if (p.isAlive) p.destroyForcibly() } }

    fun log(i: Integration): String = runCatching { File(i.dir, "integration.log").readText().takeLast(4000) }.getOrDefault("")

    /** The skill that tells the agent how integrations look, so "make me a Telegram bot" ends in one that shows here. */
    fun installSkill() = runCatching {
        val f = File(Graph.paths.host("/root/.config/opencode/skill/eliane-integrations"), "SKILL.md") // i18n-ignore
        if (f.exists() && f.readText().contains("format: 1")) return@runCatching
        f.parentFile.mkdirs(); root.mkdirs()
        f.writeText(SKILL)
    }

    private val SKILL = """
---
name: eliane-integrations
description: Make an integration (Telegram bot, Discord bot, webhook bridge) that Eliane lists in Settings, starts and stops. Use when asked for a bot or a bridge to a chat service.
---
<!-- format: 1 -->
# Eliane integrations

An integration is a folder in OpenCode's config: `INTEGRATIONS_PATH/<id>/`.

1. `integration.json`:
   ```json
   { "name": "Telegram bot", "description": "Answers in Telegram with this agent",
     "command": "python3 bot.py",
     "settings": [ { "key": "TELEGRAM_TOKEN", "label": "Bot token", "secret": true } ] }
   ```
2. The program the command runs, in the same folder. Keep dependencies small (standard library or one package; install them in the command if needed, e.g. `pip install -q x && python3 bot.py`).

eliane starts the command in that folder with these environment variables:
- every setting by its key (the user fills them in eliane; never hard-code tokens),
- `OPENCODE_URL`: the OpenCode server, e.g. http://127.0.0.1:4096,
- `OPENCODE_SERVER_PASSWORD`: send it as HTTP basic auth, user `opencode`,
- `ELIANE_INTEGRATION`: the folder name.
Output goes to `integration.log` next to it, which Eliane shows.

Talking to the agent (OpenCode HTTP API):
- `POST /session` with `{"title": "Telegram: <user name>"}` creates a chat; keep one session per remote user or chat and remember its id in a file in the folder, so the history continues.
- `POST /session/<id>/message` with `{"parts": [{"type": "text", "text": "..."}]}` sends a message and waits; the reply's text is in the returned `parts` where `type` is `text`.
- `GET /event` is a server-sent event stream if you need live updates.
These sessions show in Eliane's chat list like any other, so the user can read and continue them.

Do not start the program yourself: write the folder, then tell the user to open Settings → Integrations, fill in the settings and press Start.
""".trimIndent().replace("INTEGRATIONS_PATH", "~/.config/opencode/integrations")
}
