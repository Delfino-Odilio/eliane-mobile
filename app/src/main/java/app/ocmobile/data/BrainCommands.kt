package app.ocmobile.data

import app.ocmobile.Graph
import app.ocmobile.runtime.RuntimeState
import kotlinx.coroutines.launch

/**
 * Chat/voice commands for Eliane's two brains, answered by the app itself (no model call):
 *
 * - `/trocar` alternates online <-> local; `/trocar online|local|auto`, `/online`, `/local`,
 *   `/auto` pick one. By voice: "troca para a IA local", "usa o provedor online"…
 * - `/models` (or `/modelos`) lists the current online and local models and the free online
 *   ones; `/models online <nome ou id>` and `/models local <nome ou provedor/modelo>` switch.
 *   By voice: "lista os modelos", "troca o modelo para …".
 *
 * Every command replies with a confirmation carrying the brain label, like any other reply.
 */
object BrainCommands {
    private fun norm(s: String): String = java.text.Normalizer.normalize(s.lowercase().trim(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace(Regex("[.!?]+$"), "").trim()

    // Voice forms are anchored to the WHOLE utterance: "usa o modo online para pesquisar",
    // "quais modelos de celular…", "troca o modelo do carro", "me ajuda com isso" are normal
    // requests for the brain, not commands — a loose "verb … keyword" match stole them.
    private val VOICE_AJUDA = Regex("""^(ajuda|help|comandos|quais (sao )?os comandos|lista(r)? (os )?comandos)$""")
    private val VOICE_SWITCH = Regex(
        """^(troca|trocar|muda|mudar|usa|usar|ativa|ativar|volta|voltar)(\s+(para|pra)(\s+(a|o))?|\s+(pro|ao|a|o|na|no))?\s+(ia local|modo local|local|ia online|modo online|online|provedor online|openrouter|modo automatico|automatico)(\s+por favor)?$"""
    )
    private val VOICE_SWAP_PROVIDER = Regex("""^(troca|trocar|muda|mudar)(\s+(de|o))?\s+provedor(\s+por favor)?$""")
    private val VOICE_CONNECT = Regex(
        """^(conecta|conectar|conecte)(\s+(na|no|com|a|o))?\s+(ia local|local|online|provedor online|provedor|openrouter|automatico|status)(\s+por favor)?$"""
    )
    private val VOICE_LIST_MODELS = Regex(
        """^(lista|listar|mostra|mostrar|quais sao|quais)(\s+(os|as))?\s+modelos(\s+(disponiveis|da eliane|online|locais|online e locais))?(\s+por favor)?$"""
    )
    private val VOICE_MODEL_SWITCH = Regex("""^(troca|trocar|muda|mudar)(\s+o)?\s+modelo\s+(para|pra)\s+\S.*$""")

    /** True when [text] is one of these commands (so callers route it here even offline). */
    fun isCommand(text: String): Boolean {
        val t = norm(text)
        if (t.startsWith("/")) return t.split(Regex("\\s+")).first() in
            setOf("/ajuda", "/help", "/comandos", "/trocar", "/conectar", "/provedor", "/online", "/local", "/auto", "/automatico", "/models", "/modelos", "/modelo", "/arquivos", "/onibus", "/lembrete", "/lembretes", "/tarefa", "/tarefas", "/plugins")
        return VOICE_AJUDA.matches(t) || VOICE_CONNECT.matches(t) || VOICE_SWITCH.matches(t) ||
            VOICE_SWAP_PROVIDER.matches(t) || VOICE_LIST_MODELS.matches(t) || VOICE_MODEL_SWITCH.matches(t)
    }

    /** Runs the command, or null when [text] is not one. */
    suspend fun handle(text: String): Hybrid.Reply? {
        if (!isCommand(text)) return null
        val t = norm(text)
        val cmd = t.substringBefore(' ')
        val arg = t.substringAfter(' ', "").trim()
        return when {
            cmd == "/lembrete" || cmd == "/lembretes" -> lembrete(text)
            cmd == "/tarefa" || cmd == "/tarefas" -> tarefa(text.trim().substringAfter(' ', "").trim())
            cmd == "/plugins" -> Hybrid.Reply("Central de Plugins em Configurações → Plugins, lembretes, tarefas e diagnóstico. Ativos: " +
                Plugins.catalog.filter { it.real && Plugins.enabled(it.id) }.joinToString(", ") { it.name } +
                ". Google/Telegram/WhatsApp aguardam OAuth/API oficial da sua conta — nada fingido como conectado.", Hybrid.onlineLabel)
            cmd == "/arquivos" -> arquivos(text.trim().substringAfter(' ', "").trim())
            cmd == "/onibus" -> onibus(text.trim().substringAfter(' ', "").trim())
            cmd in setOf("/ajuda", "/help", "/comandos") || VOICE_AJUDA.matches(t) -> ajuda()
            cmd in setOf("/models", "/modelos", "/modelo") -> models(arg)
            VOICE_LIST_MODELS.matches(t) -> models("")
            VOICE_MODEL_SWITCH.matches(t) ->
                models(t.replace(Regex("""^.*\bmodelo\s+(para|pra)\s+"""), "").trim())
            cmd == "/provedor" || VOICE_SWAP_PROVIDER.matches(t) -> provedor(if (cmd == "/provedor") arg else "")
            cmd == "/conectar" || VOICE_CONNECT.matches(t) -> conectar(t, arg)
            else -> trocar(t, arg)
        }
    }


    /**
     * /arquivos: a pasta autorizada via SAF, só com a IA local escolhida — o conteúdo
     * de arquivo nunca vai para o provedor online por este caminho. Listar/ler aqui;
     * criar/editar/mover/excluir pela tela ou pelas ferramentas saf_* da IA local
     * (destrutivas aguardam confirmação em Configurações → Arquivos autorizados).
     */
    private suspend fun arquivos(arg: String): Hybrid.Reply {
        if (Hybrid.chosenBrain() != "local") return Hybrid.Reply(
            "A pasta autorizada é da IA local, para o conteúdo dos seus arquivos não ir para o provedor online. " +
                "Troque para a local no botão de cérebro ou diga /provedor, e peça de novo.",
            Hybrid.onlineLabel,
        )
        val sub = arg.substringBefore(' ').lowercase()
        val rest = arg.substringAfter(' ', "").trim()
        val text = runCatching {
            when {
                arg.isBlank() || sub in setOf("status", "ajuda") ->
                    if (!SafFiles.authorized())
                        "Nenhuma pasta autorizada ainda. Escolha uma em Configurações → Arquivos autorizados — só ela fica visível para a IA local."
                    else "Pasta autorizada: ${SafFiles.rootName() ?: "(pasta)"}\n" +
                        "• /arquivos listar [pasta] — lista o conteúdo\n" +
                        "• /arquivos ler <arquivo> — lê um arquivo de texto\n" +
                        "Criar, editar, copiar, mover e excluir: peça à IA local ou use a tela em Configurações → Arquivos autorizados. " +
                        "Editar, mover, renomear e excluir pedem sua confirmação lá."
                sub in setOf("listar", "lista", "ls") -> {
                    val entries = SafFiles.list(rest)
                    if (entries.isEmpty()) "Pasta vazia: ${rest.ifBlank { "(raiz autorizada)" }}"
                    else entries.joinToString("\n") { (if (it.isDir) "📁 " else "📄 ") + it.relPath }
                }
                sub in setOf("ler", "le", "cat") -> {
                    require(rest.isNotBlank()) { "Use /arquivos ler <arquivo>." }
                    val content = SafFiles.readText(rest)
                    if (content.length > 12_000) content.take(12_000) + "\n… (cortado aqui no chat; o arquivo inteiro está na tela de arquivos)"
                    else content.ifBlank { "(arquivo vazio)" }
                }
                else -> "Não entendi. Use /arquivos, /arquivos listar [pasta] ou /arquivos ler <arquivo>."
            }
        }.getOrElse { it.message ?: "Algo deu errado nos arquivos." }
        return Hybrid.Reply(text, Hybrid.localLabel)
    }

    private fun currentLabel(): String =
        if (Graph.prefs.brainMode == "local") Hybrid.localLabel else Hybrid.onlineLabel

    /** An argument we don't recognize: say so and change NOTHING (never alternate brains). */
    private fun invalido(uso: String): Hybrid.Reply =
        Hybrid.Reply("Não entendi esse comando — nada foi trocado. Use $uso.", currentLabel())

    /** Exact side named by an argument, or null when it names none. */
    private fun sideOf(arg: String): String? = when (arg) {
        "online", "openrouter", "provedor", "provedor online", "ia online", "modo online" -> "online"
        "local", "ia local", "modo local" -> "local"
        "auto", "automatico", "modo automatico" -> "auto"
        else -> null
    }

    /** /ajuda: every command, answered by the app itself in chat and voice alike. */
    private fun lembrete(text: String): Hybrid.Reply {
        val parsed = Centers.parseReminder(text) ?: return Hybrid.Reply(
            "Diga assim: me lembre amanhã às 8 de estudar, ou daqui a 2 horas de beber água.", Hybrid.onlineLabel)
        val (what, at) = parsed
        Centers.addReminder(Graph.app, what, at, Centers.repeatOf(text))
        val whenTxt = java.text.SimpleDateFormat("dd/MM 'às' HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(at))
        return Hybrid.Reply("Lembrete criado: $what — $whenTxt. Ele avisa mesmo com o app fechado.", Hybrid.onlineLabel)
    }
    private fun tarefa(arg: String): Hybrid.Reply {
        if (arg.isBlank() || arg == "listar") {
            val open = Centers.tasks().filter { !it.done }
            return Hybrid.Reply(if (open.isEmpty()) "Nenhuma tarefa aberta." else
                "Tarefas abertas:\n" + open.joinToString("\n") { "• " + it.text }, Hybrid.onlineLabel)
        }
        Centers.addTask(arg)
        return Hybrid.Reply("Tarefa criada: $arg", Hybrid.onlineLabel)
    }
    /**
     * /onibus: SIU Teresina sem passar pelo cérebro — busca a parada pelo nome/rua/referência
     * e mostra as próximas previsões. Só o comando explícito entra aqui; frase normal sobre
     * ônibus continua indo para a IA (que, na local, tem as ferramentas bus_* do telefone).
     * Qualquer falha vira mensagem clara, nunca trava o chat.
     */
    private suspend fun onibus(arg: String): Hybrid.Reply {
        val label = "SIU Teresina · ônibus ao vivo"
        if (arg.isBlank()) return Hybrid.Reply(
            "Ônibus de Teresina (SIU ao vivo): /onibus <rua, ponto ou referência> — ex.: /onibus Fripisa, /onibus INSS. " +
                "/onibus alertas lista suas paradas favoritas. Com a IA local, peça em frase normal: “quais ônibus perto de mim vão para o Centro?”",
            label,
        )
        if (arg.lowercase() in setOf("alertas", "favoritas", "favoritos")) {
            val alerts = BusAlerts.list()
            if (alerts.isEmpty()) return Hybrid.Reply("Nenhuma parada favorita ainda. Peça à IA local: “me avisa quando o ônibus estiver chegando na parada da Fripisa”.", label)
            return Hybrid.Reply("Paradas favoritas:\n" + alerts.joinToString("\n") {
                "• ${it.stopName} (parada ${it.stopCode})" + (if (it.line.isBlank()) " — qualquer linha" else " — linha ${it.line}") +
                    " · alerta a ${it.thresholdMin} min" + (if (it.enabled) "" else " · desligado")
            }, label)
        }
        val text = runCatching {
            val stop = SiuBus.resolveStop(arg, Graph.prefs.googleMapsKey.trim())
                ?: return@runCatching "Não encontrei uma parada perto de \"$arg\" no SIU. Tente a rua, avenida ou um ponto de referência."
            val fc = SiuBus.arrivals(stop.code)
            if (fc.arrivals.isEmpty()) return@runCatching "Parada ${stop.name} (${stop.code}): nenhuma previsão agora no SIU."
            val lines = fc.arrivals.take(10).joinToString("\n") { a ->
                "• ${a.line}" + (if (a.lineName.isBlank()) "" else " ${a.lineName}") + " — ${a.forecast}" +
                    (if (a.realtime) " (ao vivo)" else " (horário programado)")
            }
            "Próximos ônibus — ${stop.name} (parada ${stop.code}):\n$lines"
        }.getOrElse { "Não consegui falar com o SIU agora (${it.message ?: "sem conexão"}). Tente de novo em instantes." }
        return Hybrid.Reply(text, label)
    }

    private fun ajuda(): Hybrid.Reply {
        val mode = when (Graph.prefs.brainMode) {
            "local" -> "IA local"
            "online" -> "provedor online"
            else -> "automático (um por vez: online se conectado, senão local)"
        }
        val text = """
            Comandos da Eliane (chat e voz):
            • /ajuda — esta lista (por voz: "ajuda" ou "quais os comandos")
            • /conectar — mostra quem está conectado · /conectar online|local|auto troca manualmente
            • /provedor — troca para o outro provedor conectado (contexto vai junto) · /provedor online|local|auto|status
            • /trocar — alterna IA local ↔ provedor online
            • /online — só o provedor online · OpenRouter
            • /local — só a IA local, no aparelho, um cérebro por vez
            • /auto — automático: um cérebro por vez, online se conectado, senão local
            • /models — lista os modelos online e locais
            • /models online <nome> — troca o modelo online
            • /models local <nome> — troca o modelo local
            • /arquivos — pasta autorizada (SAF) · /arquivos listar [pasta] · /arquivos ler <arquivo>
            • /onibus <rua, ponto ou referência> — próximos ônibus do SIU Teresina na parada · /onibus alertas lista as favoritas

            Agora quem responde: $mode.
            Dica: os botões IA local / Online / Auto acima do campo de mensagem trocam de cérebro num toque, levando o contexto da conversa.
        """.trimIndent()
        return Hybrid.Reply(text, if (Graph.prefs.brainMode == "local") Hybrid.localLabel else Hybrid.onlineLabel)
    }


    private fun modeText(): String = when (Graph.prefs.brainMode) {
        "local" -> "IA local"
        "online" -> "provedor online"
        else -> "automático"
    }

    private fun localStatusText(): String = when {
        Graph.devices.isRemote -> "computador remoto"
        Graph.runtime.state.value is RuntimeState.Running && Graph.events.connected.value -> "conectada (servidor rodando)"
        Graph.runtime.state.value is RuntimeState.Running -> "servidor rodando, reconectando…"
        else -> "desconectada (servidor parado)"
    }

    private fun onlineStatusText(): String =
        if (OpenRouter.connected) "conectado · ${OpenRouter.modelName}" else "não conectado (Configurações → OpenRouter)"

    /**
     * /provedor as a pretty text box, in the same spirit as /ajuda: what each brain
     * does, who is connected, how to switch, and the origin label under replies.
     * Plain text on purpose — it renders identically in chat, home and voice.
     */
    private fun provedorBox(action: String): Hybrid.Reply {
        val text = """
            ╭━━ 🧠 Provedor da Eliane ━━
            ┃ $action
            ┃ Agora quem responde: ${modeText()}
            ┃
            ┃ 🌐 ONLINE · OpenRouter — ${onlineStatusText()}
            ┃ • Responde pela internet, no chat atual, com o prompt da Eliane.
            ┃ • Bom para conversa e perguntas gerais; a IA local fica desligada.
            ┃ • Não mexe no aparelho: arquivo, terminal e offline são da local.
            ┃
            ┃ 📱 IA LOCAL · OpenCode no aparelho — ${localStatusText()}
            ┃ • Roda no próprio celular, mesmo sem internet.
            ┃ • Faz o que mexe no dispositivo e responde a mensagem inteira.
            ┃ • Pode demorar para acordar; ela espera sem trocar sozinha.
            ┃
            ┃ ⚙️ AUTOMÁTICO — um cérebro por vez
            ┃ • Escolhe uma vez antes da mensagem: online se conectado,
            ┃   senão local. Nunca mistura nem troca no meio da resposta.
            ┃
            ┃ 🔀 Como trocar
            ┃ • /provedor — troca para o outro provedor conectado
            ┃ • /provedor online · /provedor local · /provedor auto
            ┃ • /provedor status — só mostra esta caixa, sem trocar
            ┃ • Ou toque no botão de cérebro no topo do chat.
            ┃ • O contexto da conversa vai junto na troca.
            ┃
            ┃ 🏷️ Embaixo de cada resposta aparece a origem:
            ┃ “Cérebro online · OpenRouter” ou “Cérebro local · no aparelho”.
            ╰━━━━━━━━━━━━━━━━━━━━━━
        """.trimIndent()
        return Hybrid.Reply(text, currentLabel())
    }

    /** /conectar [online|local|auto|status]: manual switch + connection status, chat and voice. */
    private fun conectar(t: String, arg: String): Hybrid.Reply {
        val want = if (t.startsWith("/")) {
            if (arg.isBlank() || arg == "status") "status"
            else sideOf(arg) ?: return invalido("/conectar online, /conectar local, /conectar auto ou /conectar status")
        } else when { // strict voice form: exactly one target is named
            t.contains("automatico") -> "auto"
            t.contains("local") -> "local"
            t.contains("status") -> "status"
            else -> "online"
        }
        if (want != "status") return trocar("/conectar", want)
        val text = "Conexões da Eliane:\n" +
            "• IA local: ${localStatusText()}\n" +
            "• Provedor online · OpenRouter: ${onlineStatusText()}\n" +
            "• Quem responde agora: ${modeText()}\n" +
            "Para trocar manualmente: /conectar online, /conectar local ou /conectar auto."
        return Hybrid.Reply(text, if (Graph.prefs.brainMode == "local") Hybrid.localLabel else Hybrid.onlineLabel)
    }

    /**
     * /provedor: the simple switch. Bare, it swaps to the other connected provider
     * (local -> online when OpenRouter is connected, online/auto -> local); with an
     * argument it picks that provider. The conversation context travels (see Hybrid).
     */
    private fun provedor(arg: String): Hybrid.Reply = when {
        arg == "status" -> provedorBox("Só mostrando, sem trocar nada. 👇")
        arg.isBlank() && Graph.prefs.brainMode == "local" -> trocar("/provedor", "online", box = true)
        arg.isBlank() -> trocar("/provedor", "local", box = true)
        else -> sideOf(arg)?.let { trocar("/provedor", it, box = true) }
            ?: invalido("/provedor, /provedor online, /provedor local, /provedor auto ou /provedor status")
    }

    private fun trocar(t: String, arg: String, box: Boolean = false): Hybrid.Reply {
        val cmd = t.substringBefore(' ')
        val want = when {
            cmd in setOf("/online", "/local", "/auto", "/automatico") ->
                if (arg.isNotBlank()) return invalido("$cmd sem argumento, ou /trocar online|local|auto")
                else sideOf(cmd.removePrefix("/"))!!
            cmd in setOf("/trocar", "/conectar", "/provedor") ->
                // plain /trocar alternates; a named side must be exact — an unknown
                // argument ("/trocar banana") changes nothing instead of alternating
                if (arg.isBlank()) (if (Graph.prefs.brainMode == "local") "online" else "local")
                else sideOf(arg) ?: return invalido("/trocar, /trocar online, /trocar local ou /trocar auto")
            VOICE_SWITCH.matches(t) -> when {
                t.contains("automatico") -> "auto"
                t.contains("local") -> "local"
                else -> "online"
            }
            else -> return invalido("/trocar online, /trocar local ou /trocar auto")
        }
        if (want == "online" && !OpenRouter.connected) {
            if (box) return provedorBox("⚠️ O online ainda não está conectado, então nada foi trocado. Conecte em Configurações → OpenRouter e tente de novo.")
            return Hybrid.Reply(
                "O provedor online ainda não está conectado. Conecte na OpenRouter em Configurações → OpenRouter " +
                    "(abrir openrouter.ai/keys, criar a chave e colar no app) e depois diga /online.",
                Hybrid.localLabel,
            )
        }
        // exclusive switch through the one path (button/ring/commands): online on =
        // local server off, local on = online off; never a restart loop
        Hybrid.switchBrain(want)
        val localStatus = if (Graph.runtime.state.value is RuntimeState.Running) "servidor local rodando" else "servidor local iniciando"
        val msg = when (want) {
            "online" -> "Pronto: agora quem responde é o provedor online · OpenRouter (${OpenRouter.modelName}). " +
                "A IA local foi desligada. O contexto da conversa veio junto. Pedido que mexe no aparelho: troque para a local no botão de cérebro ou diga /provedor."
            "local" -> "Pronto: agora quem responde é a IA local, no aparelho ($localStatus). " +
                "O contexto da conversa veio junto. Ela responde a mensagem inteira, sem troca automática. Diga /provedor para voltar."
            else -> "Pronto: modo automático — um cérebro por vez: online se conectado, senão local. Sem troca no meio da mensagem."
        }
        if (box) return provedorBox("✅ $msg")
        return Hybrid.Reply(msg, if (want == "local") Hybrid.localLabel else Hybrid.onlineLabel)
    }

    private suspend fun models(arg: String): Hybrid.Reply {
        if (arg in setOf("online", "openrouter", "local"))
            return invalido("/models para listar, /models online <nome> ou /models local <nome>")
        val prefs = Graph.prefs
        // switch: "/models online <x>", "/models local <x>", or just "/models <x>" (online first)
        val side = when {
            arg.startsWith("online ") || arg.startsWith("openrouter ") -> "online"
            arg.startsWith("local ") -> "local"
            else -> null
        }
        val query = if (side != null) arg.substringAfter(' ').trim() else arg
        if (query.isNotBlank()) {
            if (side != "local") switchOnline(query)?.let { return it }
            if (side != "online") switchLocal(query)?.let { return it }
            return Hybrid.Reply(
                "Não achei o modelo \"$query\". Diga /models para ver a lista, ou /models online <nome> / /models local <nome>.",
                if (Graph.prefs.brainMode == "local") Hybrid.localLabel else Hybrid.onlineLabel,
            )
        }
        val localNow = if (prefs.hasModel) "${prefs.providerId}/${prefs.modelId}" else "nenhum escolhido"
        val onlineList = if (OpenRouter.connected) OpenRouter.models() else emptyList()
        val free = onlineList.filter { it.free }.take(12)
        val localList = Graph.catalog.providers.value.flatMap { p -> p.models.values.map { "${p.id}/${it.id}" } }.take(12)
        val sb = StringBuilder()
        sb.append("Modelos da Eliane:\n")
        sb.append("• Online (OpenRouter): ${OpenRouter.modelName} (${OpenRouter.model})")
        sb.append(if (OpenRouter.connected) " — conectado\n" else " — não conectado (Configurações → OpenRouter)\n")
        sb.append("• Local (no aparelho): $localNow\n")
        if (free.isNotEmpty()) {
            sb.append("\nGratuitos online (diga /models online <nome>):\n")
            free.forEach { sb.append("• ${it.name} (${it.id})\n") }
        }
        if (localList.isNotEmpty()) {
            sb.append("\nLocais disponíveis (diga /models local <nome>):\n")
            localList.forEach { sb.append("• $it\n") }
        } else {
            sb.append("\nModelos locais aparecem aqui quando o servidor local estiver rodando (diga /local).")
        }
        sb.append("\nPara trocar de cérebro: /trocar, /online ou /local.")
        return Hybrid.Reply(sb.toString().trim(), if (prefs.brainMode == "local") Hybrid.localLabel else Hybrid.onlineLabel)
    }

    private suspend fun switchOnline(query: String): Hybrid.Reply? {
        if (!OpenRouter.connected) return null
        val list = OpenRouter.models()
        val q = norm(query)
        val hit = list.firstOrNull { norm(it.id) == q || norm(it.name) == q }
            ?: list.firstOrNull { q.length >= 3 && (norm(it.id).contains(q) || norm(it.name).contains(q)) }
            ?: return null
        Graph.prefs.openRouterModel = hit.id
        Graph.prefs.openRouterModelName = hit.name
        return Hybrid.Reply(
            "Pronto: modelo online agora é ${hit.name} (${hit.id})${if (hit.free) ", gratuito" else ""}.",
            Hybrid.onlineLabel,
        )
    }

    private fun switchLocal(query: String): Hybrid.Reply? {
        val q = norm(query)
        val all = Graph.catalog.providers.value.flatMap { p -> p.models.values.map { p to it } }
        val hit = all.firstOrNull { (p, m) -> norm("${p.id}/${m.id}") == q || norm(m.id) == q || norm(m.name) == q }
            ?: all.firstOrNull { (p, m) -> q.length >= 3 && (norm("${p.id}/${m.id}").contains(q) || norm(m.name).contains(q)) }
            ?: return null
        Graph.prefs.providerId = hit.first.id
        Graph.prefs.modelId = hit.second.id
        Graph.prefs.variant = ""
        return Hybrid.Reply(
            "Pronto: modelo local agora é ${hit.first.id}/${hit.second.id}. Diga /local para a IA local responder.",
            Hybrid.localLabel,
        )
    }
}
