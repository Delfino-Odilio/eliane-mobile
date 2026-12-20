package app.ocmobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ocmobile.Graph
import kotlinx.coroutines.flow.MutableSharedFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Ponte com a Muse DE QUEM INSTALOU o app: cada usuário conecta a Eliane dele com a Muse dele.
 * Nada de conta ou credencial de ninguém embutida: o token é gerado neste aparelho, o endereço é
 * o deste celular na rede privada (Tailscale) e o usuário passa os dois para a Muse dele no chat.
 *
 * A Eliane deixa pedidos numa fila persistida aqui; a Muse do usuário consulta a fila pela rede
 * privada, executa e devolve o resultado. Pedidos são recados: ações sensíveis (enviar mensagem
 * em nome do usuário, gastar, apagar) exigem aprovação dele no chat da Muse dele.
 *
 * Servidor HTTP simples, só escuta enquanto o usuário deixa a conexão ligada nas Configurações,
 * e toda rota exige o token (header X-Muse-Token ou Authorization: Bearer). Nenhuma chave
 * (OpenRouter, ElevenLabs, GitHub) é exposta por aqui.
 *
 * Rotas (porta [PORT]):
 *   GET  /health    -> {"ok":true,...}
 *   GET  /estado    -> conexão, pedidos pendentes, último acesso
 *   GET  /pedidos   -> fila (use ?status=pendente para só os aguardando)
 *   POST /pedidos   -> {"texto":"..."} cria um pedido
 *   POST /resultado -> {"id":"...","resultado":"...","status":"concluido"} devolve o resultado
 */
object MuseBridge {
    const val PORT = 8765

    data class Pedido(
        val id: String,
        val texto: String,
        val origem: String,
        val criadoEm: Long,
        var status: String, // pendente | concluido | erro
        var resultado: String = "",
        var atualizadoEm: Long = criadoEm,
    ) {
        fun json(): JSONObject = JSONObject()
            .put("id", id).put("texto", texto).put("origem", origem)
            .put("criadoEm", criadoEm).put("status", status)
            .put("resultado", resultado).put("atualizadoEm", atualizadoEm)
    }

    var running by mutableStateOf(false); private set
    var error by mutableStateOf(""); private set
    var lastAccess by mutableStateOf(0L); private set
    /** Bump para a tela de configuração reler a fila quando algo muda. */
    var version by mutableStateOf(0); private set

    /** Resultados que a Muse do usuário devolveu, para a Eliane mostrar/falar. */
    val results = MutableSharedFlow<Pedido>(extraBufferCapacity = 16)

    private var server: ServerSocket? = null
    private var thread: Thread? = null

    val on: Boolean get() = Graph.prefs.museOn

    /** Token deste aparelho, gerado aqui na primeira vez. Só fica neste celular. */
    fun token(): String {
        var t = Graph.prefs.museToken
        if (t.isBlank()) {
            val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            t = "eliane-" + bytes.joinToString("") { "%02x".format(it) }
            Graph.prefs.museToken = t
        }
        return t
    }

    fun regenerateToken(): String {
        Graph.prefs.museToken = ""
        return token()
    }

    /** Endereços deste celular para a Muse do usuário alcançar: Tailscale (100.x) primeiro. */
    fun addresses(): List<String> {
        val found = mutableListOf<String>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val ni = ifaces.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress) found.add(a.hostAddress ?: continue)
                }
            }
        }
        fun tailscale(ip: String): Boolean {
            val p = ip.split('.').mapNotNull { it.toIntOrNull() }
            return p.size == 4 && p[0] == 100 && p[1] in 64..127
        }
        return found.distinct().sortedByDescending { tailscale(it) }.map { "$it:$PORT" }
    }

    fun tailscaleAddress(): String? = addresses().firstOrNull { it.startsWith("100.") }

    // ---------- fila persistida ----------

    @Synchronized
    fun pedidos(): List<Pedido> {
        val raw = Graph.prefs.museQueue
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Pedido(
                    id = o.optString("id"), texto = o.optString("texto"), origem = o.optString("origem"),
                    criadoEm = o.optLong("criadoEm"), status = o.optString("status", "pendente"),
                    resultado = o.optString("resultado"), atualizadoEm = o.optLong("atualizadoEm"),
                )
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun save(list: List<Pedido>) {
        val arr = JSONArray()
        list.takeLast(50).forEach { arr.put(it.json()) }
        Graph.prefs.museQueue = arr.toString()
        version++
    }

    @Synchronized
    fun addPedido(texto: String, origem: String): Pedido {
        val p = Pedido(UUID.randomUUID().toString(), texto.trim(), origem, System.currentTimeMillis(), "pendente")
        save(pedidos() + p)
        return p
    }

    @Synchronized
    fun complete(id: String, resultado: String, status: String): Pedido? {
        val list = pedidos().toMutableList()
        val p = list.firstOrNull { it.id == id } ?: return null
        p.resultado = resultado
        p.status = if (status == "erro") "erro" else "concluido"
        p.atualizadoEm = System.currentTimeMillis()
        save(list)
        results.tryEmit(p)
        if (Graph.isPrefsReady()) runCatching { Graph.chats.toasts.tryEmit("Sua Muse respondeu: " + resultado.take(120)) }
        return p
    }

    fun pending(): List<Pedido> = pedidos().filter { it.status == "pendente" }
    fun latestResult(): Pedido? = pedidos().lastOrNull { it.resultado.isNotBlank() }

    // ---------- comando por voz/chat ----------

    private fun norm(s: String): String = s.lowercase()
        .replace(Regex("[áàâã]"), "a").replace(Regex("[éê]"), "e").replace(Regex("[í]"), "i")
        .replace(Regex("[óôõ]"), "o").replace(Regex("[ú]"), "u").replace(Regex("[ç]"), "c")
        .replace(Regex("\\s+"), " ").trim()

    /**
     * "pede para a Muse …", "manda para a Muse …", "pergunta para a Muse …" e
     * "o que a Muse respondeu" viram pedido/consulta na fila. Devolve a resposta para
     * a Eliane falar/mostrar, ou null se a frase não é para a Muse do usuário.
     */
    fun command(raw: String): String? {
        val t = norm(raw)
        if (Regex("^(o que|qual).*(muse).*(respondeu|disse|falou)").containsMatchIn(t) ||
            t == "resultado da muse" || t == "resposta da muse"
        ) {
            val last = latestResult()
            return when {
                last != null -> "Sua Muse respondeu: ${last.resultado}"
                pending().isNotEmpty() -> "Sua Muse ainda não respondeu. Tem ${pending().size} pedido(s) aguardando ela consultar."
                else -> "Ainda não tem nenhum pedido para a sua Muse. Diga: pede para a Muse, e o que você quer."
            }
        }
        val m = Regex("^(?:eliane[, ]*)?(?:pede|manda|pergunta|fala|avisa)\\s+(?:pra|para)\\s+(?:a\\s+)?muse\\b[: ,]*(.+)$").find(t)
            ?: Regex("^(?:eliane[, ]*)?muse\\b[: ,]+(.+)$").takeIf { on }?.find(t)
            ?: return null
        val texto = m.groupValues[1].trim()
        if (texto.isBlank()) return "O que você quer pedir para a sua Muse?"
        if (!on) return "A conexão com a sua Muse está desligada. Ligue em Configurações, em Conectar com a Muse, e me peça de novo."
        addPedido(texto, "voz/chat")
        return "Pedido anotado para a sua Muse: $texto. Quando ela consultar a fila e responder, eu te mostro e falo o resultado."
    }

    // ---------- servidor ----------

    /** Liga/desliga conforme a preferência do usuário. Chamado ao abrir o app e ao mexer no interruptor. */
    @Synchronized
    fun sync() {
        if (on) start() else stop()
    }

    @Synchronized
    fun start() {
        if (running) return
        token()
        error = ""
        thread = Thread {
            try {
                val ss = ServerSocket(PORT, 8)
                server = ss
                running = true
                while (!ss.isClosed) {
                    val socket = runCatching { ss.accept() }.getOrNull() ?: break
                    Thread { runCatching { handle(socket) } }.apply { isDaemon = true }.start()
                }
            } catch (e: Exception) {
                if (on) error = e.message ?: "Não consegui abrir a porta $PORT"
            } finally {
                running = false
            }
        }.apply { isDaemon = true; name = "muse-bridge"; start() }
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        thread = null
        running = false
    }

    private fun authorized(headers: Map<String, String>): Boolean {
        val given = headers["x-muse-token"] ?: headers["authorization"]?.removePrefix("Bearer ")?.trim() ?: return false
        return MessageDigest.isEqual(given.toByteArray(Charsets.UTF_8), token().toByteArray(Charsets.UTF_8))
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val line = reader.readLine() ?: return
            val parts = line.split(' ')
            if (parts.size < 2) return respond(s, 400, JSONObject().put("erro", "pedido inválido"))
            val method = parts[0].uppercase()
            val target = parts[1]
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")
            val headers = mutableMapOf<String, String>()
            while (true) {
                val h = reader.readLine() ?: break
                if (h.isBlank()) break
                val i = h.indexOf(':')
                if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            }
            val length = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, 65_536)
            val body = if (length > 0) {
                val buf = CharArray(length)
                var read = 0
                while (read < length) {
                    val n = reader.read(buf, read, length - read)
                    if (n < 0) break
                    read += n
                }
                String(buf, 0, read)
            } else ""

            if (!authorized(headers)) return respond(s, 401, JSONObject().put("erro", "token inválido"))
            lastAccess = System.currentTimeMillis()

            when {
                method == "GET" && path == "/health" ->
                    respond(s, 200, JSONObject().put("ok", true).put("app", "Eliane").put("ponte", "muse").put("porta", PORT))
                method == "GET" && path == "/estado" ->
                    respond(s, 200, JSONObject()
                        .put("conectado", true).put("pendentes", pending().size)
                        .put("pedidos", pedidos().size).put("ultimoAcesso", lastAccess)
                        .put("enderecos", JSONArray(addresses())))
                method == "GET" && path == "/pedidos" -> {
                    val onlyPending = query.split('&').any { it == "status=pendente" }
                    val list = if (onlyPending) pending() else pedidos()
                    val arr = JSONArray()
                    list.forEach { arr.put(it.json()) }
                    respond(s, 200, JSONObject().put("pedidos", arr))
                }
                method == "POST" && path == "/pedidos" -> {
                    val o = runCatching { JSONObject(body) }.getOrNull()
                        ?: return respond(s, 400, JSONObject().put("erro", "JSON inválido"))
                    val texto = o.optString("texto").ifBlank { o.optString("text") }.ifBlank { o.optString("pedido") }
                    if (texto.isBlank()) return respond(s, 400, JSONObject().put("erro", "campo texto vazio"))
                    val p = addPedido(texto, o.optString("origem", "api"))
                    respond(s, 201, JSONObject().put("ok", true).put("pedido", p.json()))
                }
                method == "POST" && path == "/resultado" -> {
                    val o = runCatching { JSONObject(body) }.getOrNull()
                        ?: return respond(s, 400, JSONObject().put("erro", "JSON inválido"))
                    val id = o.optString("id")
                    val resultado = o.optString("resultado").ifBlank { o.optString("result") }
                    if (id.isBlank() || resultado.isBlank())
                        return respond(s, 400, JSONObject().put("erro", "campos id e resultado são obrigatórios"))
                    val p = complete(id, resultado, o.optString("status", "concluido"))
                        ?: return respond(s, 404, JSONObject().put("erro", "pedido não encontrado"))
                    respond(s, 200, JSONObject().put("ok", true).put("pedido", p.json()))
                }
                else -> respond(s, 404, JSONObject().put("erro", "rota não encontrada"))
            }
        }
    }

    private fun respond(socket: Socket, code: Int, json: JSONObject) {
        val body = json.toString().toByteArray(Charsets.UTF_8)
        val reason = when (code) { 200 -> "OK"; 201 -> "Created"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 404 -> "Not Found"; else -> "Error" }
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(head.toByteArray(Charsets.UTF_8))
            write(body)
            flush()
        }
    }
}
