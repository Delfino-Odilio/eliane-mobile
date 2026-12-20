package app.ocmobile.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ocmobile.Graph
import kotlinx.coroutines.flow.MutableSharedFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.Semaphore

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

    private var servers: List<ServerSocket> = emptyList()
    private var threads: List<Thread> = emptyList()
    /** Endereços onde a ponte está realmente escutando agora (para a tela mostrar). */
    var boundAddresses by mutableStateOf<List<String>>(emptyList()); private set

    // hard caps so a stray/hostile client on the private network can't exhaust the phone:
    // at most this many connections handled at once (extras are closed at once), and the
    // request line + headers together may not exceed this many bytes / header lines
    private const val MAX_CONNECTIONS = 8
    private const val MAX_HEADER_BYTES = 16_384
    private const val MAX_HEADERS = 64
    private const val MAX_BODY_BYTES = 65_536
    private val slots = Semaphore(MAX_CONNECTIONS)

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

    /** 100.64.0.0/10 é a faixa do Tailscale (CGNAT): só ela e o loopback podem falar com a ponte. */
    fun isTailscale(ip: String): Boolean {
        val p = ip.split('.').mapNotNull { it.toIntOrNull() }
        return p.size == 4 && p[0] == 100 && p[1] in 64..127
    }

    /** IPs Tailscale (100.x) deste celular agora; vazio se o Tailscale não está ligado. */
    private fun tailscaleIps(): List<String> {
        val found = mutableListOf<String>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val ni = ifaces.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress) a.hostAddress?.takeIf { isTailscale(it) }?.let { found.add(it) }
                }
            }
        }
        return found.distinct()
    }

    /**
     * Endereços onde a ponte escuta: SÓ o Tailscale (100.x) e o próprio aparelho
     * (127.0.0.1) — nunca todas as interfaces, nunca o Wi-Fi/rede local inteira.
     */
    fun addresses(): List<String> = (tailscaleIps() + "127.0.0.1").map { "$it:$PORT" }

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
        // bind explícito por endereço: Tailscale (100.x) + loopback. Sem Tailscale ligado,
        // só o loopback — a ponte nunca abre para a rede local/Wi-Fi inteira.
        val tailscale = tailscaleIps()
        val bindIps = tailscale + "127.0.0.1"
        val opened = mutableListOf<ServerSocket>()
        for (ip in bindIps) {
            runCatching { ServerSocket(PORT, 8, InetAddress.getByName(ip)) }
                .onSuccess { opened += it }
                .onFailure { if (on && error.isBlank()) error = "Não consegui abrir a porta $PORT em $ip: ${it.message}" }
        }
        if (opened.isEmpty()) {
            if (on && error.isBlank()) error = "Não consegui abrir a porta $PORT"
            running = false
            boundAddresses = emptyList()
            return
        }
        if (tailscale.isEmpty() && on) {
            error = "Tailscale não detectado: a ponte só está ouvindo neste aparelho (127.0.0.1). " +
                "Ligue o Tailscale e desligue/ligue a conexão para a sua Muse alcançar pelo 100.x."
        }
        servers = opened
        boundAddresses = opened.map { "${it.inetAddress.hostAddress}:$PORT" }
        running = true
        threads = opened.map { ss ->
            Thread {
                while (!ss.isClosed) {
                    val socket = runCatching { ss.accept() }.getOrNull() ?: break
                    if (!slots.tryAcquire()) { runCatching { socket.close() }; continue }
                    Thread {
                        try { runCatching { handle(socket) } } finally { slots.release() }
                    }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true; name = "muse-bridge"; start() }
        }
    }

    @Synchronized
    fun stop() {
        servers.forEach { runCatching { it.close() } }
        servers = emptyList()
        threads = emptyList()
        boundAddresses = emptyList()
        running = false
    }

    private fun authorized(headers: Map<String, String>): Boolean {
        val given = headers["x-muse-token"] ?: headers["authorization"]?.removePrefix("Bearer ")?.trim() ?: return false
        return MessageDigest.isEqual(given.toByteArray(Charsets.UTF_8), token().toByteArray(Charsets.UTF_8))
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            // defesa em profundidade além do bind: só loopback ou Tailscale (100.x) entra
            val remote = s.inetAddress
            val remoteIp = remote?.hostAddress.orEmpty()
            if (remote == null || !(remote.isLoopbackAddress || isTailscale(remoteIp))) return
            s.soTimeout = 15_000
            val input = s.getInputStream()
            // Read the header block as raw bytes, capped: Content-Length counts BYTES, so the
            // body must be read as bytes and only then decoded as UTF-8 — reading that many
            // *chars* through a Reader blocks/truncates on any multibyte text (ç, ã, emoji…)
            val head = java.io.ByteArrayOutputStream()
            val tail = mutableListOf<Int>() // last bytes seen, to spot the blank line ending the headers
            while (head.size() <= MAX_HEADER_BYTES) {
                val b = input.read()
                if (b < 0) break
                head.write(b)
                tail.add(b); if (tail.size > 4) tail.removeAt(0)
                val t = tail.toList()
                if (t == listOf('\r'.code, '\n'.code, '\r'.code, '\n'.code) ||
                    t.takeLast(2) == listOf('\n'.code, '\n'.code)) break
            }
            if (head.size() > MAX_HEADER_BYTES)
                return respond(s, 431, JSONObject().put("erro", "cabeçalhos grandes demais"))
            val lines = head.toString(Charsets.UTF_8.name()).split("\r\n", "\n")
            val parts = lines.firstOrNull().orEmpty().split(' ')
            if (parts.size < 2) return respond(s, 400, JSONObject().put("erro", "pedido inválido"))
            val method = parts[0].uppercase()
            val target = parts[1]
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")
            val headers = mutableMapOf<String, String>()
            for (h in lines.drop(1)) {
                if (h.isBlank()) break
                if (headers.size >= MAX_HEADERS)
                    return respond(s, 431, JSONObject().put("erro", "cabeçalhos demais"))
                val i = h.indexOf(':')
                if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            }
            val lengthRaw = headers["content-length"]
            val length = lengthRaw?.toLongOrNull()
            if (lengthRaw != null && (length == null || length < 0))
                return respond(s, 400, JSONObject().put("erro", "Content-Length inválido"))
            if ((length ?: 0) > MAX_BODY_BYTES)
                return respond(s, 413, JSONObject().put("erro", "corpo grande demais"))
            val bodyBytes = ByteArray((length ?: 0).toInt())
            var read = 0
            while (read < bodyBytes.size) {
                val n = input.read(bodyBytes, read, bodyBytes.size - read)
                if (n < 0) break
                read += n
            }
            val body = String(bodyBytes, 0, read, Charsets.UTF_8)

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
        val reason = when (code) { 200 -> "OK"; 201 -> "Created"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 404 -> "Not Found"; 413 -> "Payload Too Large"; 431 -> "Request Header Fields Too Large"; else -> "Error" }
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(head.toByteArray(Charsets.UTF_8))
            write(body)
            flush()
        }
    }
}
