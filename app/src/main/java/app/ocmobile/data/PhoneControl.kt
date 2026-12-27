package app.ocmobile.data

import android.content.Intent
import app.ocmobile.Graph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Controle do celular": Eliane operates other apps through her own
 * AccessibilityService (inspired by phone-harness, implemented from scratch —
 * no ADB, no computer, no third-party code).
 *
 * Safety shape, non-negotiable:
 *  - OFF by default; the user turns the plugin on AND enables the
 *    accessibility service in Android settings (two explicit opt-ins).
 *  - Sensitive actions (send/delete/buy/pay/bank/password/permissions/
 *    install) always ask on an overlay the user taps; timeout = cancel.
 *  - A floating "■ Parar" overlay is visible while a control session runs.
 *  - Logs keep only time + action kind + result — never screen text,
 *    typed text or passwords. Password fields are masked in screen reads.
 */
object PhoneControl {
    const val PLUGIN_ID = "controle"

    @Volatile var service: ElianeAccessibilityService? = null

    private val _active = MutableStateFlow(false)
    /** True while a control session is running (stop overlay visible). */
    val active: StateFlow<Boolean> = _active

    private val _pendingConfirm = MutableStateFlow<String?>(null)
    /** Description of the confirmation waiting for the user, if any. */
    val pendingConfirm: StateFlow<String?> = _pendingConfirm

    @Volatile private var stopped = false
    @Volatile var sessionUntil: Long = 0L
        private set
    @Volatile private var confirmWaiter: CompletableDeferred<Boolean>? = null

    fun enabled(): Boolean = Graph.prefs.phoneControlOn
    fun serviceConnected(): Boolean = service != null
    fun ready(): Boolean = enabled() && serviceConnected()

    fun statusText(): String = when {
        !enabled() -> "Desligado. Ligue o plugin Controle do celular e ative a acessibilidade da Eliane para ela poder tocar, rolar, digitar e ler a tela dos outros apps."
        !serviceConnected() -> "Plugin ligado, mas a acessibilidade da Eliane ainda não está ativa. Ative em Configurações do Android → Acessibilidade → Eliane."
        else -> "Pronto: peça naturalmente, ex. “abre o WhatsApp”, “toca em Pesquisar”, “rola pra baixo”, “o que tá na tela?”. Ações sensíveis pedem sua confirmação e o botão Parar fica na tela."
    }

    private fun requireReady() {
        if (!enabled()) error("O Controle do celular está desligado. Ligue em Configurações → Controle do celular (plugin desligado por padrão) e peça de novo.")
        if (service == null) error("A acessibilidade da Eliane não está ativa. Ative em Configurações do Android → Acessibilidade → Eliane e peça de novo.")
    }

    fun beginSession() {
        stopped = false
        sessionUntil = System.currentTimeMillis() + SESSION_MS
        _active.value = true
        service?.showStopOverlay()
    }

    fun endSession() {
        _active.value = false
        sessionUntil = 0L
        service?.hideStopOverlay()
    }

    /** The floating Parar button (and "para de controlar"): cuts the session now. */
    fun stop() {
        stopped = true
        confirmWaiter?.complete(false)
        endSession()
        log("parar", "sessão interrompida pelo usuário")
    }

    fun checkStopped() {
        if (stopped) error("Controle interrompido por você (botão Parar).")
    }

    /** Called by the service when the idle session window lapses. */
    fun sessionIdleExpired() {
        if (_pendingConfirm.value == null && System.currentTimeMillis() > sessionUntil) endSession()
    }

    // ---------- log (no content, ever) ----------

    fun log(action: String, result: String) {
        runCatching {
            val stamp = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(Date())
            val lines = (Graph.prefs.phoneControlLog.lines().filter { it.isNotBlank() } +
                "$stamp · $action · ${result.take(60)}").takeLast(40)
            Graph.prefs.phoneControlLog = lines.joinToString("\n")
        }
    }

    fun logLines(): List<String> = Graph.prefs.phoneControlLog.lines().filter { it.isNotBlank() }.reversed()

    // ---------- sensitive-action gate ----------

    private val SENSITIVE = listOf(
        "enviar", "send", "apagar", "excluir", "delete", "remover", "comprar", "buy",
        "pagar", "pagamento", "pay", "pix", "transferir", "transferencia", "senha",
        "password", "permitir", "allow", "instalar", "install", "desinstalar",
        "uninstall", "confirmar compra", "finalizar compra", "checkout", "sacar",
        "deposito", "emprestimo", "cartao", "bank", "banco",
    )
    private val BANK_PKG = Regex("""(?i)(bank|banco|financeira|fintech|nubank|inter\.|c6bank|picpay|mercadopago|pagbank|santander|bradesco|itau|caixa|bb\.|sicoob|sicredi)""")

    /** Why this action needs the user's tap, or null when it is plain navigation. */
    fun sensitiveReason(targetText: String?, pkg: String?): String? {
        if (pkg != null && BANK_PKG.containsMatchIn(pkg)) return "app de banco/financeiro"
        val t = Conversations.fold(targetText.orEmpty())
        val hit = SENSITIVE.firstOrNull { Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(t) }
        return hit?.let { "ação sensível (“$it”)" }
    }

    /**
     * Asks the user on the accessibility overlay (visible over the other app).
     * No answer in 60 s = cancelled. Never auto-confirms.
     */
    suspend fun confirm(description: String): Boolean {
        val svc = service ?: return false
        beginSession()
        val waiter = CompletableDeferred<Boolean>()
        confirmWaiter = waiter
        _pendingConfirm.value = description
        withContext(Dispatchers.Main) { svc.showConfirmOverlay(description) { ok -> waiter.complete(ok) } }
        val ok = withTimeoutOrNull(60_000) { waiter.await() } ?: false
        _pendingConfirm.value = null
        confirmWaiter = null
        withContext(Dispatchers.Main) { svc.hideConfirmOverlay() }
        log("confirmacao", if (ok) "confirmada pelo usuário" else "cancelada/sem resposta")
        return ok
    }

    private suspend fun guard(description: String, targetText: String?, pkg: String?) {
        val reason = sensitiveReason(targetText, pkg) ?: return
        if (!confirm("$description\n\nMotivo: $reason. A Eliane só faz isso com o seu toque em Confirmar."))
            error("Você cancelou (ou não confirmou) a ação sensível. Nada foi feito.")
    }

    // ---------- actions (shared by natural commands, MCP tools and the online loop) ----------

    suspend fun screen(): String {
        requireReady(); beginSession(); checkStopped()
        val text = service!!.snapshot()
        log("ler_tela", "ok")
        return text
    }

    suspend fun openApp(name: String): String {
        requireReady(); beginSession(); checkStopped()
        val ctx = Graph.app
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = runCatching { pm.queryIntentActivities(launcher, 0) }.getOrDefault(emptyList())
        val wanted = Conversations.fold(name.trim())
        val match = apps.firstOrNull { Conversations.fold(it.loadLabel(pm).toString()) == wanted }
            ?: apps.firstOrNull { it.activityInfo.packageName.equals(name.trim(), true) }
            ?: apps.filter { Conversations.fold(it.loadLabel(pm).toString()).contains(wanted) }
                .minByOrNull { it.loadLabel(pm).length }
            ?: error("Não encontrei o app “$name” instalado. Confira o nome como aparece na tela inicial.")
        val label = match.loadLabel(pm).toString()
        val pkg = match.activityInfo.packageName
        guard("Abrir o app $label?", label, pkg)
        val intent = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: error("O Android não deixou abrir o $label.")
        withContext(Dispatchers.Main) { ctx.startActivity(intent) }
        delay(900)
        log("abrir_app", "ok")
        return "Abri o $label."
    }

    suspend fun tapText(text: String): String {
        requireReady(); beginSession(); checkStopped()
        val svc = service!!
        guard("Tocar em “${text.take(60)}”?", text, svc.currentPackage)
        val done = svc.tapText(text)
        if (!done) error("Não achei “$text” tocável na tela atual. Peça “o que tá na tela?” para ver os textos.")
        delay(600)
        log("tocar_texto", "ok")
        return "Toquei em “${text.take(60)}”."
    }

    suspend fun tapXY(x: Int, y: Int): String {
        requireReady(); beginSession(); checkStopped()
        val svc = service!!
        guard("Tocar no ponto $x,$y da tela?", svc.nodeTextAt(x, y), svc.currentPackage)
        if (!svc.tapXY(x, y)) error("O toque em $x,$y não foi aceito pelo Android.")
        delay(600)
        log("tocar_ponto", "ok")
        return "Toquei em $x,$y."
    }

    suspend fun scroll(down: Boolean): String {
        requireReady(); beginSession(); checkStopped()
        val done = service!!.scroll(down)
        delay(500)
        log("rolar", if (done) "ok" else "sem rolagem")
        return if (done) "Rolei para ${if (down) "baixo" else "cima"}." else "Não consegui rolar esta tela."
    }

    suspend fun type(text: String, append: Boolean = false): String {
        requireReady(); beginSession(); checkStopped()
        val svc = service!!
        val field = svc.focusedField()
        if (field?.isPassword == true) {
            if (!confirm("Digitar no campo de senha focado?\n\nO texto não fica registrado no log da Eliane."))
                error("Você cancelou digitar no campo de senha. Nada foi digitado.")
        } else {
            guard("Digitar texto no campo focado?", null, svc.currentPackage)
        }
        val done = svc.typeText(text, append)
        if (!done) error("Não há campo de texto focado. Toque no campo primeiro (ex.: “toca em Mensagem”) e peça de novo.")
        delay(400)
        log("digitar", "ok (${text.length} caracteres)")
        return "Digitei no campo focado."
    }

    suspend fun global(name: String): String {
        requireReady(); beginSession(); checkStopped()
        val done = service!!.global(name)
        delay(500)
        log("global_$name", if (done) "ok" else "recusado")
        return when (name) {
            "back" -> "Voltei."
            "home" -> "Fui para a tela inicial."
            "recents" -> "Abri os apps recentes."
            "notifications" -> "Abri as notificações."
            else -> if (done) "Feito." else "O Android recusou essa ação."
        }
    }

    suspend fun screenshot(): String {
        requireReady(); beginSession(); checkStopped()
        if (!confirm("Tirar um print da tela atual?\n\nEle fica salvo só neste aparelho, na pasta de saída da Eliane."))
            error("Você cancelou o print. Nada foi capturado.")
        val path = service!!.screenshot()
        log("print", "ok")
        return "Print salvo em $path (neste aparelho)."
    }

    private const val SESSION_MS = 120_000L
}

/** Natural pt-BR phone-control phrases, anchored so normal chat is not stolen. */
object PhoneIntent {
    enum class Kind { STATUS, STOP, SCREEN, SHOT, OPEN, TAP, SCROLL_DOWN, SCROLL_UP, BACK, HOME, RECENTS, TYPE, TASK }
    data class Intent(val kind: Kind, val arg: String = "")

    private fun fold(s: String) = Conversations.fold(s).trim().trim('.', '!', '?', ',')

    fun parse(raw: String): Intent? {
        val text = raw.trim()
        if (text.isBlank() || text.startsWith("/")) return null
        val t = fold(text)
        // No bus check here: ElianeModules.route decides which independent
        // module owns a phrase (explicit screen action wins, then bus).
        when {
            t in setOf("para de controlar", "parar controle", "para o controle", "para de mexer no celular",
                "para de controlar o celular", "solta o celular") -> return Intent(Kind.STOP)
            t in setOf("o que ta na tela", "o que esta na tela", "le a tela", "ler a tela",
                "descreve a tela", "o que tem na tela", "leia a tela") -> return Intent(Kind.SCREEN)
            t in setOf("tira print", "tira um print", "captura a tela", "screenshot", "print da tela") ->
                return Intent(Kind.SHOT)
            t in setOf("rola pra baixo", "rola para baixo", "desce a tela", "rola a tela pra baixo", "rola") ->
                return Intent(Kind.SCROLL_DOWN)
            t in setOf("rola pra cima", "rola para cima", "sobe a tela", "rola a tela pra cima") ->
                return Intent(Kind.SCROLL_UP)
            t in setOf("volta", "aperta voltar", "pressiona voltar", "botao voltar") -> return Intent(Kind.BACK)
            t in setOf("tela inicial", "vai pra tela inicial", "vai para a tela inicial", "aperta home", "botao home") ->
                return Intent(Kind.HOME)
            t in setOf("recentes", "apps recentes", "abre os recentes", "mostra os recentes") ->
                return Intent(Kind.RECENTS)
            t in setOf("controle do celular", "status do controle", "controla o celular") ->
                return Intent(Kind.STATUS)
        }
        // Multi-step / agent task: several actions chained, or search/send inside an app.
        val chained = Regex("""\b(abre|abrir|procura|procurar|encontra|manda|envia|digita|toca|clica|escreve)\b.*\be\b.*\b(procura|manda|envia|digita|toca|clica|escreve|abre|rola|volta)\b""")
        val inApp = Regex("""^(procura|encontra|manda|envia|escreve)\b.*\b(no|na|em)\b\s+\S+""")
        val explicit = t.startsWith("controla o celular e ") || t.startsWith("usa o celular para ") ||
            t.startsWith("mexe no celular e ")
        if (explicit || chained.containsMatchIn(t) || inApp.containsMatchIn(t)) return Intent(Kind.TASK, text)
        Regex("""(?i)^digita(?:r)?\s+(.+)$""").find(text)?.let {
            return Intent(Kind.TYPE, it.groupValues[1].trim().trim('"', '“', '”'))
        }
        Regex("""(?i)^(toca|clica|aperta|pressiona)\s+(?:em|no|na)\s+(?:o\s+|a\s+)?(?:botao\s+|botão\s+)?(.+)$""")
            .find(text)?.let { return Intent(Kind.TAP, it.groupValues[2].trim().trim('.', '"', '“', '”')) }
        Regex("""(?i)^(abre|abrir|abra)\s+(?:o\s+|a\s+)?(?:app\s+|aplicativo\s+)?(.+)$""").find(text)?.let {
            val app = it.groupValues[2].trim().trim('.')
            // "abre o jogo e me conta…" was already caught as TASK; a long tail is conversation.
            if (app.split(Regex("\\s+")).size <= 4 && !app.contains('?')) return Intent(Kind.OPEN, app)
        }
        return null
    }
}
