package app.ocmobile.data

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Looper
import android.provider.AlarmClock
import android.provider.MediaStore
import app.ocmobile.Graph
import app.ocmobile.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.coroutines.resume

/**
 * Bridge between the agent and the phone. The OpenCode server lives in the environment on this same phone,
 * so the app runs a small HTTP server on 127.0.0.1:
 *  - /mcp: the "phone" MCP server (Streamable HTTP, JSON responses only): notifications, reminders, alarm,
 *    clipboard, location, camera, "Downloads", links, previews, phone status;
 *  - /preview/<token>/<path>: serves project files for the site preview in the built-in browser;
 *  - /llm/<token>/<provider>/…: pass-through to Pollinations/Copilot that repairs their tool calls (ToolCallFix).
 * Other apps can see localhost too, so everything is locked with a random token.
 */
object PhoneBridge {
    // the debug build sits next to the release one, so it has its own ports
    val PORT = if (app.ocmobile.BuildConfig.DEBUG) 4197 else 4097
    const val NAME = "phone"

    @Volatile private var server: ServerSocket? = null

    val token: String
        get() = Graph.prefs.phoneToken.ifBlank {
            val b = ByteArray(18).also { SecureRandom().nextBytes(it) }
            b.joinToString("") { "%02x".format(it) }.also { Graph.prefs.phoneToken = it }
        }

    /**
     * The preview's own key, not [token]: a previewed page sees its address, and with the main token its scripts
     * (or a CDN's) could call the phone tools or the model pass-through. New on every app start.
     */
    private val viewToken: String by lazy { ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) } }

    fun previewUrl(guestPath: String) = "http://127.0.0.1:$PORT/preview/$viewToken/" + guestPath.trimStart('/')

    fun start() {
        if (server != null) return
        val s = runCatching { ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1")) }.getOrNull() ?: return
        server = s
        thread(name = "phone-bridge", isDaemon = true) {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: continue
                thread(isDaemon = true) { runCatching { c.use { serve(it) } } }
            }
        }
    }

    // ---------- registration in OpenCode ----------

    /** Syncs the mcp.phone entry in the global config with the setting. Writes only if something changed. */
    suspend fun register() {
        if (Graph.devices.isRemote) return
        val on = Graph.prefs.phoneTools
        val url = "http://127.0.0.1:$PORT/mcp"
        val cfgFile = Graph.paths.host("/root/.config/opencode/opencode.jsonc")
        val cur = runCatching { org.json.JSONObject(cfgFile.readText()).optJSONObject("mcp")?.optJSONObject(NAME) }.getOrNull()
        val same = cur != null && cur.optString("url") == url && cur.optBoolean("enabled", true) == on &&
            cur.optJSONObject("headers")?.optString("Authorization") == "Bearer $token"
        FreeModels.routeThroughFix()
        runCatching { FreeModels.retirePollinations() }
        runCatching { CustomProviders.markThinking() }
        // the agent learns the integration format before anyone asks it for a bot
        Integrations.installSkill()
        if (same || (cur == null && !on)) return
        val block = buildJsonObject {
            put("type", "remote"); put("url", url); put("enabled", on)
            putJsonObject("headers") { put("Authorization", "Bearer $token") }
        }
        runCatching { Graph.api.patchGlobalConfig(buildJsonObject { putJsonObject("mcp") { put(NAME, block) } }) }
        runCatching { if (on) Graph.api.mcpConnect(NAME) else Graph.api.mcpDisconnect(NAME) }
    }

    // ---------- HTTP ----------

    private fun serve(sock: Socket) {
        sock.soTimeout = 30_000
        val inp = BufferedInputStream(sock.getInputStream())
        val head = readHead(inp) ?: return
        val lines = head.split("\r\n")
        val (method, rawPath) = lines.first().split(" ").let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "/") }
        val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        if (len < 0 || len > 16 * 1024 * 1024) return respond(sock.getOutputStream(), 413, "text/plain", "too large".toByteArray())
        val body = ByteArray(len).also { var off = 0; while (off < len) { val n = inp.read(it, off, len - off); if (n < 0) break; off += n } }
        val out = sock.getOutputStream()
        val path = rawPath.substringBefore('?')
        when {
            path == "/mcp" && method == "POST" -> {
                if (headers["authorization"] != "Bearer $token") return respond(out, 401, "text/plain", "unauthorized".toByteArray())
                val reply = runCatching { handleRpc(String(body)) }.getOrElse { rpcError(JsonNull, -32700, it.message ?: "parse error") }
                if (reply == null) respond(out, 202, "text/plain", ByteArray(0))
                else respond(out, 200, "application/json", reply.toString().toByteArray())
            }
            path == "/mcp" -> respond(out, 405, "text/plain", ByteArray(0), "Allow: POST\r\n")
            path.startsWith("/llm/$token/") -> {
                val rest = rawPath.removePrefix("/llm/$token/")
                ToolCallFix.forward(out, method, rest.substringBefore('/'), "/" + rest.substringAfter('/', ""), headers, body)
            }
            path.startsWith("/preview/$viewToken/") && method == "GET" -> servePreview(out, Uri.decode(path.removePrefix("/preview/$viewToken")))
            else -> respond(out, 404, "text/plain", "not found".toByteArray())
        }
    }

    private fun readHead(inp: BufferedInputStream): String? {
        val buf = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = inp.read(); if (b < 0) return null
            buf.write(b); last4 = (last4 shl 8) or b
            if (last4 == 0x0d0a0d0a) return buf.toString(Charsets.ISO_8859_1.name()).trimEnd()
            if (buf.size() > 32_000) return null
        }
    }

    private fun respond(out: OutputStream, code: Int, type: String, body: ByteArray, extra: String = "") {
        val reason = mapOf(200 to "OK", 202 to "Accepted", 401 to "Unauthorized", 404 to "Not Found", 405 to "Method Not Allowed")[code] ?: "OK"
        out.write(("HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\n${extra}Connection: close\r\n\r\n").toByteArray())
        out.write(body); out.flush()
    }

    private val mime = mapOf(
        "html" to "text/html; charset=utf-8", "htm" to "text/html; charset=utf-8", "css" to "text/css; charset=utf-8",
        "js" to "text/javascript; charset=utf-8", "mjs" to "text/javascript; charset=utf-8", "json" to "application/json",
        "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif",
        "webp" to "image/webp", "ico" to "image/x-icon", "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf",
        "txt" to "text/plain; charset=utf-8", "md" to "text/plain; charset=utf-8", "mp3" to "audio/mpeg", "mp4" to "video/mp4",
    )

    private fun servePreview(out: OutputStream, guest: String) {
        // only projects and temp files, never hidden folders: ~/.local/share/opencode/auth.json holds the API keys
        // and any script on a previewed page can ask this server for files
        val segs = guest.split('/').filter { it.isNotEmpty() }
        if (segs.firstOrNull() !in setOf("root", "tmp") || segs.any { it.startsWith(".") }) return respond(out, 404, "text/plain", ByteArray(0))
        val root = Graph.paths.host("/").canonicalFile
        var f = Graph.paths.host(guest).canonicalFile
        if (!f.path.startsWith(root.path + File.separator)) return respond(out, 404, "text/plain", ByteArray(0))
        if (f.isDirectory) f = File(f, "index.html")
        if (!f.isFile) return respond(out, 404, "text/plain", "not found".toByteArray())
        respond(out, 200, mime[f.extension.lowercase()] ?: "application/octet-stream", f.readBytes())
    }

    // ---------- MCP ----------

    private fun rpcResult(id: JsonElement, result: JsonObject) = buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("result", result) }
    private fun rpcError(id: JsonElement, code: Int, msg: String) = buildJsonObject {
        put("jsonrpc", "2.0"); put("id", id); putJsonObject("error") { put("code", code); put("message", msg) }
    }

    private fun handleRpc(text: String): JsonElement? {
        val el = app.ocmobile.api.OcJson.parseToJsonElement(text)
        return if (el is JsonArray) el.mapNotNull { one(it.jsonObject) }.takeIf { it.isNotEmpty() }?.let(::JsonArray) else one(el.jsonObject)
    }

    private fun one(req: JsonObject): JsonObject? {
        val id = req["id"] ?: return null // notification: no response needed
        val params = req["params"] as? JsonObject ?: JsonObject(emptyMap())
        return when (req["method"]?.jsonPrimitive?.content) {
            "initialize" -> rpcResult(id, buildJsonObject {
                put("protocolVersion", params["protocolVersion"] ?: JsonPrimitive("2025-03-26"))
                putJsonObject("capabilities") { putJsonObject("tools") { put("listChanged", false) } }
                putJsonObject("serverInfo") { put("name", "opencode-mobile-phone"); put("version", "1.0") }
                put("instructions", "Tools that act on the user's Android phone, which also runs this OpenCode server. Use them when the user asks for something on the phone itself: notifications, the clipboard, photos, saving files to Downloads, opening links, previewing a site, or working in the one folder the user authorized via SAF (saf_* tools, relative paths only). PHONE CONTROL (phone_* tools, plugin off by default): when the user asks you to operate another app (open WhatsApp and find someone, tap, scroll, type), loop phone_screen -> one action -> phone_screen to verify, at most ~12 steps. Prefer phone_tap_text over coordinates. Sensitive actions (send/delete/buy/pay/bank/password/permissions/install) ask the user on an overlay and may be cancelled — never work around a cancellation. Password fields are masked; never ask for or type a password the user did not dictate in this task.")
            })
            "ping" -> rpcResult(id, JsonObject(emptyMap()))
            "tools/list" -> rpcResult(id, buildJsonObject {
                putJsonArray("tools") {
                    enabledTools().forEach { t -> add(buildJsonObject { put("name", t.name); put("description", t.desc); put("inputSchema", t.schema) }) }
                }
            })
            "tools/call" -> {
                val name = params["name"]?.jsonPrimitive?.content
                val t = enabledTools().firstOrNull { it.name == name } ?: return rpcError(id, -32602, "Unknown or disabled tool: $name")
                val args = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                val (text, err) = runCatching { runBlocking { t.run(args) } to false }.getOrElse { (it.message ?: it.toString()) to true }
                rpcResult(id, buildJsonObject {
                    putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", text) }) }
                    if (err) put("isError", true)
                })
            }
            else -> rpcError(id, -32601, "Method not found")
        }
    }

    // ---------- tools ----------

    class Tool(val name: String, val title: String, val desc: String, val schema: JsonObject, val run: suspend (JsonObject) -> String)

    private fun schema(required: List<String> = emptyList(), vararg props: Pair<String, Pair<String, String>>) = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { props.forEach { (k, v) -> putJsonObject(k) { put("type", v.first); put("description", v.second) } } }
        if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
    }

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content
    private fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: s(k)?.toDoubleOrNull()?.toInt()
    private fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull ?: s(k)?.toDoubleOrNull()

    private val ctx: Context get() = Graph.app

    private fun needOpen() { if (!Graph.chats.foreground) error("Android only allows this while OpenCode is open on the screen. Ask the user to open the app and try again.") }

    val all: List<Tool> by lazy {
        listOf(
            Tool("notify", "Notification", "Show a notification on the phone right now.",
                schema(listOf("text"), "title" to ("string" to "Short title"), "text" to ("string" to "The message"))) { a ->
                notify(a.s("title") ?: "OpenCode", a.s("text").orEmpty(), (System.nanoTime() and 0xffffff).toInt())
                "Shown."
            },
            Tool("clipboard_read", "Read clipboard", "Read the text currently on the phone's clipboard.", schema()) {
                needOpen()
                withContext(Dispatchers.Main) {
                    ctx.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
                }?.takeIf { it.isNotEmpty() } ?: "The clipboard is empty."
            },
            Tool("clipboard_write", "Copy to clipboard", "Put text on the phone's clipboard so the user can paste it anywhere.",
                schema(listOf("text"), "text" to ("string" to "Text to copy"))) { a ->
                withContext(Dispatchers.Main) { ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("OpenCode", a.s("text").orEmpty())) }
                "Copied."
            },
            Tool("take_photo", "Camera", "Open the camera so the user takes a photo; returns the path of the saved JPEG, which you can then read.",
                schema(emptyList(), "save_to" to ("string" to "Folder to save into (default /root/outbox/photos)"))) { a -> takePhoto(a.s("save_to") ?: "/root/outbox/photos") },
            Tool("save_to_downloads", "Downloads", "Copy a file from this environment into the phone's Downloads folder so the user can open or share it.",
                schema(listOf("path"), "path" to ("string" to "Absolute path of the file"))) { a -> saveToDownloads(a.s("path") ?: error("path is required")) },
            Tool("open_url", "Links", "Open a link on the phone (browser or the app that handles it).",
                schema(listOf("url"), "url" to ("string" to "http(s), tel:, mailto:, geo: …"))) { a ->
                needOpen()
                withContext(Dispatchers.Main) { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.s("url"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                "Opened."
            },
            Tool("preview", "Preview", "Show a web page you built in the app's preview with live reload: give a local dev server URL (http://localhost:5173) or the absolute path of an .html file.",
                schema(listOf("target"), "target" to ("string" to "URL or absolute path to an .html file"))) { a ->
                val t = a.s("target") ?: error("target is required")
                val url = if (t.startsWith("http")) t.replace("://localhost", "://127.0.0.1").replace("://0.0.0.0", "://127.0.0.1") else previewUrl(t)
                Graph.chats.openRequest.value = "route:preview:$url"
                "The preview is open in the app."
            },
            Tool("saf_list", "Authorized folder: list", "List the user-authorized SAF folder (relative path, empty = root). This is the ONLY phone folder you can see; never ask for absolute paths or other folders.",
                schema(emptyList(), "path" to ("string" to "Relative folder path inside the authorized folder"))) { a ->
                val rel = a.s("path").orEmpty()
                val entries = SafFiles.list(rel)
                if (entries.isEmpty()) "(empty folder)" else entries.joinToString("\n") {
                    (if (it.isDir) "[folder] " else "[file] ") + it.relPath + if (it.isDir) "" else " (${it.size} bytes)"
                }
            },
            Tool("saf_read", "Authorized folder: read", "Read a text file inside the user-authorized SAF folder by relative path (512 KB max, text types only).",
                schema(listOf("path"), "path" to ("string" to "Relative file path"))) { a ->
                SafFiles.readText(a.s("path") ?: error("path is required"))
            },
            Tool("saf_create", "Authorized folder: create", "Create a NEW text file inside the authorized SAF folder. Never overwrites: if it exists, use saf_edit (user confirms).",
                schema(listOf("path", "content"), "path" to ("string" to "Relative file path"), "content" to ("string" to "Text content"))) { a ->
                SafFiles.createText(a.s("path") ?: error("path is required"), a.s("content").orEmpty())
            },
            Tool("saf_mkdir", "Authorized folder: new folder", "Create a folder inside the authorized SAF folder.",
                schema(listOf("path"), "path" to ("string" to "Relative folder path"))) { a ->
                SafFiles.createDir(a.s("path") ?: error("path is required"))
            },
            Tool("saf_copy", "Authorized folder: copy", "Copy a file inside the authorized SAF folder. Never overwrites the destination.",
                schema(listOf("path", "dest"), "path" to ("string" to "Relative source path"), "dest" to ("string" to "Relative destination path"))) { a ->
                SafFiles.copy(a.s("path") ?: error("path is required"), a.s("dest") ?: error("dest is required"))
            },
            Tool("saf_edit", "Authorized folder: edit (confirm)", "Request overwriting a text file in the authorized SAF folder. Does NOT write yet: the user must confirm in Settings -> Arquivos autorizados. Tell the user it is waiting for confirmation.",
                schema(listOf("path", "content"), "path" to ("string" to "Relative file path"), "content" to ("string" to "New full text content"))) { a ->
                val p = SafFiles.queuePending("edit", a.s("path") ?: error("path is required"), content = a.s("content").orEmpty())
                "Waiting for user confirmation in the app (Settings -> Arquivos autorizados): ${p.describe()}. Nothing was changed yet."
            },
            Tool("saf_move", "Authorized folder: move (confirm)", "Request moving a file/folder inside the authorized SAF folder. Does NOT move yet: the user must confirm in the app.",
                schema(listOf("path", "dest"), "path" to ("string" to "Relative source path"), "dest" to ("string" to "Relative destination path"))) { a ->
                val p = SafFiles.queuePending("move", a.s("path") ?: error("path is required"), dest = a.s("dest") ?: error("dest is required"))
                "Waiting for user confirmation in the app (Settings -> Arquivos autorizados): ${p.describe()}. Nothing was changed yet."
            },
            Tool("saf_rename", "Authorized folder: rename (confirm)", "Request renaming inside the authorized SAF folder. Does NOT rename yet: the user must confirm in the app.",
                schema(listOf("path", "name"), "path" to ("string" to "Relative path"), "name" to ("string" to "New name only, no folders"))) { a ->
                val name = a.s("name") ?: error("name is required")
                require(SafFiles.validName(name)) { "Invalid name." }
                val p = SafFiles.queuePending("rename", a.s("path") ?: error("path is required"), dest = name)
                "Waiting for user confirmation in the app (Settings -> Arquivos autorizados): ${p.describe()}. Nothing was changed yet."
            },
            Tool("saf_delete", "Authorized folder: delete (confirm)", "Request deleting a file/folder inside the authorized SAF folder. Does NOT delete yet: the user must confirm in the app.",
                schema(listOf("path"), "path" to ("string" to "Relative path"))) { a ->
                val p = SafFiles.queuePending("delete", a.s("path") ?: error("path is required"))
                "Waiting for user confirmation in the app (Settings -> Arquivos autorizados): ${p.describe()}. Nothing was changed yet."
            },
            Tool("share", "Share", "Open Android's share sheet with text so the user can send it to any app (Telegram, mail…).",
                schema(listOf("text"), "text" to ("string" to "Text to share"))) { a ->
                needOpen()
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, a.s("text").orEmpty())
                withContext(Dispatchers.Main) { ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                "The share sheet is open."
            },
            Tool("location", "Location", "Get the phone's current location (latitude, longitude, accuracy and age).",
                schema()) { locationJson() },
            Tool("buses_nearby", "Nearby buses", "Find bus stops near the user in Teresina and the next buses arriving at each stop, using the live SIU/TACOM data.",
                schema(emptyList(),
                    "lat" to ("number" to "Latitude; omit both lat and lng to use the phone's current location"),
                    "lng" to ("number" to "Longitude; omit both lat and lng to use the phone's current location"),
                    "limit" to ("integer" to "How many of the closest stops to return, 1-10 (default 5)"),
                    "radius_m" to ("integer" to "Only stops within this distance in metres"),
                    "line" to ("string" to "Only show arrivals of this line number, e.g. 0519"),
                    "arrivals" to ("boolean" to "Include the next bus forecasts for each stop (default true)"),
                )) { a ->
                val latArg = a.d("lat")
                val lngArg = a.d("lng")
                val pos = if (latArg != null && lngArg != null) null else requireLocation()
                val lat = latArg ?: pos!!.latitude
                val lng = lngArg ?: pos!!.longitude
                val withArrivals = a.s("arrivals")?.lowercase() != "false"
                SiuBus.nearbyJson(
                    lat = lat, lng = lng,
                    limit = a.i("limit") ?: 5,
                    radiusM = a.i("radius_m"),
                    withArrivals = withArrivals,
                    lineFilter = a.s("line"),
                )
            },
            Tool("bus_stop_arrivals", "Bus stop arrivals", "Next buses arriving at a SIU bus stop in Teresina, and the lines that serve it.",
                schema(listOf("stop"),
                    "stop" to ("integer" to "SIU stop code, as returned by buses_nearby"),
                    "line" to ("string" to "Only show arrivals of this line number, e.g. 0519"),
                )) { a ->
                val stop = a.i("stop") ?: error("stop is required")
                SiuBus.stopJson(stop.toLong(), a.s("line"))
            },
            Tool("bus_line", "Bus line", "Where a bus line is near the user in Teresina: next arrivals at nearby stops, whether the bus is heading towards or away from downtown, stop street names, and live vehicle positions. Accepts a line number like 202 or 0202, or a name like Santa Maria. A forecast like SAÍDA: 13:40 with real_time=false is a scheduled departure, not a live bus; only real_time=true (X Minutos) is a bus actually being tracked.",
                schema(listOf("line"),
                    "line" to ("string" to "Line number (e.g. 0202) or line name (e.g. Santa Maria)"),
                    "lat" to ("number" to "Latitude; omit both lat and lng to use the phone's current location"),
                    "lng" to ("number" to "Longitude; omit both lat and lng to use the phone's current location"),
                    "limit" to ("integer" to "How many stop/arrival rows to return, 1-30 (default 12)"),
                )) { a ->
                val line = a.s("line")?.trim()?.takeIf { it.isNotEmpty() } ?: error("Informe a linha.")
                val latArg = a.d("lat")
                val lngArg = a.d("lng")
                val pos = if (latArg != null && lngArg != null) null else requireLocation()
                SiuBus.lineNearbyJson(line, latArg ?: pos!!.latitude, lngArg ?: pos!!.longitude, a.i("limit") ?: 12)
            },
            Tool("bus_to_destination", "Buses to a destination", "Which buses near the user go to a destination in Teresina (neighborhood, street, address or landmark such as INSS, Santa Maria or Centro). Checks each line's route to see if it passes near the destination ahead, and returns the best stop, ETA and direction. real_time=false (SAÍDA: HH:MM) is a scheduled departure, not a live bus. If the destination name is ambiguous (several INSS branches, shops), the result shows which address was used: tell the user the address or ask for the street/bairro to confirm.",
                schema(listOf("destination"),
                    "destination" to ("string" to "Destination name, address or landmark in Teresina"),
                    "lat" to ("number" to "Origin latitude; omit to use the phone's current location or origin"),
                    "lng" to ("number" to "Origin longitude; omit to use the phone's current location or origin"),
                    "origin" to ("string" to "Optional starting point name/address when not using the phone's location"),
                    "line" to ("string" to "Optional line number or name to restrict results"),
                    "max_walk_m" to ("integer" to "Search stops within this many metres of the origin (default 1000)"),
                    "dest_radius_m" to ("integer" to "How close the route must pass to the destination, in metres (default 800)"),
                )) { a ->
                val dest = a.s("destination")?.trim()?.takeIf { it.isNotEmpty() } ?: error("Informe o destino.")
                val latArg = a.d("lat")
                val lngArg = a.d("lng")
                val originQuery = a.s("origin")?.trim()?.takeIf { it.isNotEmpty() }
                val pos = if (latArg != null && lngArg != null) null else if (originQuery != null) null else requireLocation()
                SiuBus.toDestinationJson(
                    destination = dest, destLat = null, destLng = null,
                    originLat = latArg ?: pos?.latitude, originLng = lngArg ?: pos?.longitude,
                    originQuery = originQuery, lineQuery = a.s("line"),
                    maxWalkM = a.i("max_walk_m") ?: 1000, destRadiusM = a.i("dest_radius_m") ?: 800,
                    googleKey = Graph.prefs.googleMapsKey.trim(),
                )
            },
            Tool("bus_stop_search", "Find bus stop", "Find bus stops by street, avenue, landmark or place name in Teresina (Fripisa, INSS, Miguel Rosa), or by SIU stop code, with the lines that serve them and next arrivals. With no query, lists stops near the phone.",
                schema(emptyList(),
                    "query" to ("string" to "Street, avenue, landmark or place name"),
                    "stop" to ("integer" to "SIU stop code"),
                    "lat" to ("number" to "Latitude to look near; omit to use the phone's location"),
                    "lng" to ("number" to "Longitude to look near; omit to use the phone's location"),
                    "limit" to ("integer" to "How many stops to return, 1-10 (default 5)"),
                )) { a ->
                val query = a.s("query")?.trim()?.takeIf { it.isNotEmpty() }
                val stopArg = a.i("stop")?.toLong()
                val latArg = a.d("lat")
                val lngArg = a.d("lng")
                val needsLocation = query == null && stopArg == null
                val pos = if (!needsLocation || (latArg != null && lngArg != null)) null else requireLocation()
                SiuBus.stopLookupJson(
                    query = query, stopCode = stopArg,
                    lat = latArg ?: pos?.latitude, lng = lngArg ?: pos?.longitude,
                    googleKey = Graph.prefs.googleMapsKey.trim(), limit = a.i("limit") ?: 5,
                )
            },
            Tool("bus_alert_add", "Add bus alert", "Save a favourite stop (optionally for one line) and notify on the phone when the bus is close (within a few minutes) according to live SIU forecasts. Works with the app closed (light foreground service + alarm fallback, stops when no alert is enabled).",
                schema(emptyList(),
                    "stop" to ("integer" to "SIU stop code; if omitted, give query or let the phone's location pick the nearest stop"),
                    "query" to ("string" to "Street, avenue, landmark or place name (e.g. Fripisa, INSS) to pick the closest stop"),
                    "line" to ("string" to "Only alert for this line number or name; omit for any line"),
                    "threshold_min" to ("integer" to "Notify when the bus is this many minutes away or less, 1-60 (default 8)"),
                    "lat" to ("number" to "Optional latitude of a point to pick the nearest stop"),
                    "lng" to ("number" to "Optional longitude of a point to pick the nearest stop"),
                )) { a ->
                val key = Graph.prefs.googleMapsKey.trim()
                val stopArg = a.i("stop")?.toLong()
                val query = a.s("query")?.trim()?.takeIf { it.isNotEmpty() }
                val latArg = a.d("lat")
                val lngArg = a.d("lng")
                val stop = when {
                    stopArg != null -> SiuBus.stopByCode(stopArg) ?: error("Parada $stopArg não encontrada no SIU.")
                    query != null -> SiuBus.resolveStop(query, key, latArg, lngArg) ?: error("Não encontrei uma parada perto de \"$query\".")
                    else -> {
                        val pos = if (latArg != null && lngArg != null) null else requireLocation()
                        SiuBus.nearbyStops(latArg ?: pos!!.latitude, lngArg ?: pos!!.longitude).firstOrNull()
                            ?: error("Nenhuma parada encontrada perto de você.")
                    }
                }
                val alert = BusAlerts.add(stop.code, stop.name, a.s("line").orEmpty(), a.i("threshold_min") ?: 8)
                BusAlerts.addJson(alert)
            },
            Tool("bus_alert_list", "Bus alerts", "List the saved favourite stops/bus alerts and the next forecasts for each.",
                schema(emptyList(),
                    "forecast" to ("boolean" to "Include the next forecasts for each alert (default true)"),
                )) { a ->
                BusAlerts.listJson(a.s("forecast")?.lowercase() != "false")
            },
            Tool("bus_alert_remove", "Remove bus alert", "Remove a saved bus alert/favourite stop by its id.",
                schema(listOf("id"), "id" to ("string" to "Alert id, as returned by bus_alert_add or bus_alert_list"))) { a ->
                val id = a.s("id")?.trim()?.takeIf { it.isNotEmpty() } ?: error("Informe o id do alerta.")
                val exists = BusAlerts.list().any { it.id == id }
                if (!exists) error("Alerta \"$id\" não encontrado.")
                BusAlerts.remove(id)
                buildJsonObject { put("removed", id); put("ok", true) }.toString()
            },
            Tool("phone_screen", "Phone control: read screen", "Read the current screen of the phone (visible texts/buttons with tap coordinates, password fields masked). Part of Controle do celular: plugin off by default, needs the user to enable Eliane accessibility. Call before and after each phone_* action to verify.",
                schema()) { PhoneControl.screen() },
            Tool("phone_open_app", "Phone control: open app", "Open an installed app by its launcher name (e.g. WhatsApp) or package name. Bank/finance apps ask the user to confirm first.",
                schema(listOf("app"), "app" to ("string" to "App name as on the home screen, or package name"))) { a ->
                PhoneControl.openApp(a.s("app")?.trim()?.takeIf { it.isNotEmpty() } ?: error("Informe o app."))
            },
            Tool("phone_tap_text", "Phone control: tap text", "Tap the visible button/item with this text (preferred over coordinates). Sensitive targets (send/delete/buy/pay/password/permissions) ask the user to confirm on an overlay; a cancellation is final.",
                schema(listOf("text"), "text" to ("string" to "Exact visible text of the button/item"))) { a ->
                PhoneControl.tapText(a.s("text")?.trim()?.takeIf { it.isNotEmpty() } ?: error("Informe o texto."))
            },
            Tool("phone_tap_xy", "Phone control: tap point", "Tap screen coordinates from phone_screen. Prefer phone_tap_text; sensitive points ask the user to confirm.",
                schema(listOf("x", "y"), "x" to ("integer" to "X coordinate"), "y" to ("integer" to "Y coordinate"))) { a ->
                PhoneControl.tapXY(a.i("x") ?: error("Informe x."), a.i("y") ?: error("Informe y."))
            },
            Tool("phone_scroll", "Phone control: scroll", "Scroll the current screen down or up.",
                schema(emptyList(), "direction" to ("string" to "down (default) or up"))) { a ->
                PhoneControl.scroll(a.s("direction")?.lowercase() != "up")
            },
            Tool("phone_type", "Phone control: type", "Type text into the focused text field (tap the field first). Password fields ask the user to confirm and are never logged.",
                schema(listOf("text"), "text" to ("string" to "Text to type"),
                    "append" to ("boolean" to "Append to existing text instead of replacing (default false)"))) { a ->
                PhoneControl.type(a.s("text") ?: error("Informe o texto."), a.s("append")?.lowercase() == "true")
            },
            Tool("phone_global", "Phone control: back/home/recents", "Press back, home, recents or open notifications.",
                schema(listOf("action"), "action" to ("string" to "back | home | recents | notifications"))) { a ->
                PhoneControl.global(a.s("action")?.trim()?.lowercase() ?: error("Informe a ação."))
            },
            Tool("phone_screenshot", "Phone control: screenshot", "Take a screenshot (Android 11+). Always asks the user to confirm first; returns the saved path in this environment, which you can then read as an image.",
                schema()) { PhoneControl.screenshot() },
            Tool("phone_stop", "Phone control: stop", "Stop the phone-control session immediately (same as the floating Parar button).",
                schema()) { PhoneControl.stop(); "Controle parado." },
        )
    }

    fun enabledTools(): List<Tool> {
        val off = Graph.prefs.phoneToolsOff.split(',').filter { it.isNotBlank() }.toSet()
        // Independent modules: bus off hides only bus_* tools, screen-assistant
        // off hides only phone_* tools; neither toggle touches the other module.
        return all.filter { ElianeModules.toolAllowed(it.name, ElianeModules.busOn(), ElianeModules.screenOn(), off) }
    }

    // ---------- location ----------

    private fun hasLocationPermission() =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Current GPS for the natural bus answers, with a clear pt-BR error. */
    internal suspend fun busLocation(): Location {
        if (!hasLocationPermission()) error(
            "Preciso da sua localização para ver os ônibus perto de você. Permita em Configurações → Ferramentas do telefone → Localização e pergunte de novo."
        )
        return currentLocation() ?: error("Não consegui pegar sua localização agora. Veja se o GPS/localização do celular está ligado e tente de novo.")
    }

    /** GPS when already permitted (only to bias a named-stop search); never blocks it. */
    internal suspend fun busLocationOrNull(): Location? =
        if (!hasLocationPermission()) null
        else runCatching { lastKnownLocation() }.getOrNull()
            ?.takeIf { System.currentTimeMillis() - it.time < 5 * 60_000 }

    private suspend fun requireLocation(): Location {
        if (!hasLocationPermission()) error("Location permission is not granted. Ask the user to open the app, go to Settings → Phone tools → Location and allow it, then try again.")
        return currentLocation() ?: error("Could not get the phone's location. Make sure location (GPS) is on and try again.")
    }

    private fun lastKnownLocation(): Location? {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val all = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        return all.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }
    }

    /** Recent accurate fix wins; otherwise a SHORT fresh wait (GPS used to eat the whole 12 s bus budget). */
    private suspend fun currentLocation(): Location? = withContext(Dispatchers.Main) {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return@withContext null
        val last = lastKnownLocation()
        if (last != null && System.currentTimeMillis() - last.time < 180_000 &&
            (!last.hasAccuracy() || last.accuracy <= 120f)) return@withContext last
        val enabled = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }
        val fresh = if (enabled.isEmpty()) null else withTimeoutOrNull(if (last != null) 3_000 else 8_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { lm.removeUpdates(this) }
                        if (cont.isActive) cont.resume(location)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                var requested = false
                for (p in enabled) {
                    runCatching { lm.requestLocationUpdates(p, 0L, 0f, listener, Looper.getMainLooper()); requested = true }
                }
                if (!requested) {
                    if (cont.isActive) cont.resume(null)
                    return@suspendCancellableCoroutine
                }
                cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
            }
        }
        fresh ?: last?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000 }
    }

    private suspend fun locationJson(): String {
        val l = requireLocation()
        return buildJsonObject {
            put("lat", l.latitude)
            put("lng", l.longitude)
            if (l.hasAccuracy()) put("accuracy_m", l.accuracy.toDouble())
            put("provider", l.provider ?: "")
            put("age_s", ((System.currentTimeMillis() - l.time) / 1000).coerceAtLeast(0))
            put("time", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(l.time)))
        }.toString()
    }

    // ---------- implementations ----------

    fun notify(title: String, text: String, id: Int) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel("phone") == null) nm.createNotificationChannel(NotificationChannel("phone", I18n.t("From OpenCode"), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, app.ocmobile.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(id, Notification.Builder(ctx, "phone").setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build())
    }

    /** Waits for a photo from [PhotoActivity]. */
    @Volatile var photo: CompletableDeferred<File?>? = null

    private suspend fun takePhoto(dir: String): String {
        needOpen()
        val d = CompletableDeferred<File?>()
        photo = d
        withContext(Dispatchers.Main) { ctx.startActivity(Intent(ctx, PhotoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        val shot = withTimeoutOrNull(180_000) { d.await() } ?: error("No photo was taken.")
        val name = "photo-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".jpg"
        val dest = File(Graph.paths.host(dir), name).apply { parentFile?.mkdirs() }
        shot.copyTo(dest, overwrite = true); shot.delete()
        return "Saved ${dir.trimEnd('/')}/$name"
    }

    private fun saveToDownloads(guest: String): String {
        val f = Graph.paths.host(guest)
        if (!f.isFile) error("No such file: $guest")
        val mt = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, f.name); put(MediaStore.Downloads.MIME_TYPE, mt); put(MediaStore.Downloads.RELATIVE_PATH, "Download/OpenCode") }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("Android refused to create the file")
            ctx.contentResolver.openOutputStream(uri)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "OpenCode").apply { mkdirs() }
            f.copyTo(File(dir, f.name), overwrite = true)
        }
        return "Saved to Downloads/OpenCode/${f.name}"
    }
}
