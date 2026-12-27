package app.ocmobile.data

import app.ocmobile.Graph
import app.ocmobile.runtime.RuntimeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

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
    // Last live bus answer, for "atualiza", "compartilha", "essa parada" and a short
    // offline cache: if the SIU drops, the last forecast is shown with its time.
    @Volatile private var lastBusIntent: BusIntent.Intent? = null
    @Volatile private var lastBusAnswer: String = ""
    @Volatile private var lastBusAt: Long = 0L
    @Volatile private var lastBusStop: SiuBus.Stop? = null
    @Volatile private var lastBusCard: BusCard.Data? = null

    /** updatedAt of the newest bus card: only that one auto-refreshes on screen. */
    @Volatile var lastBusCardAt: Long = 0L
    @Volatile var focusBusLine: String = ""

    /** Re-asks the SIU for [refreshText] and returns the fresh card, or null. */
    suspend fun refreshBusCard(refreshText: String): BusCard.Data? {
        if (refreshText.isBlank()) return null
        val reply = handle(refreshText) ?: return null
        return BusCard.parse(reply.text).card
    }

    /**
     * Widget-only nearby card from an already-known fix. This deliberately skips
     * the chat permission/location flow: a home-screen broadcast must never wait
     * for a UI prompt or a fresh GPS fix before it can paint live SIU rows.
     */
    suspend fun widgetBusCard(lat: Double, lng: Double): BusCard.Data? {
        if (!ElianeModules.busOn()) return null
        val result = busNearbyText(lat, lng, null)
        val card = result.card?.copy(refreshText = "qual ônibus tá perto de mim?") ?: return null
        lastBusIntent = BusIntent.Intent(BusIntent.Kind.NEARBY)
        lastBusAnswer = result.text
        lastBusAt = System.currentTimeMillis()
        lastBusCard = card
        lastBusCardAt = card.updatedAt
        return card
    }

    /** Organized plain text plus the rich card payload (null = text only). */
    private data class BusResult(val text: String, val card: BusCard.Data? = null)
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
            setOf("/ajuda", "/help", "/comandos", "/trocar", "/conectar", "/provedor", "/online", "/local", "/auto", "/automatico", "/models", "/modelos", "/modelo", "/arquivos", "/onibus", "/tela", "/lembrete", "/lembretes", "/tarefa", "/tarefas", "/plugins", "/controle", "/codar", "/equipe")
        // Natural bus questions are answered by the app too (chat + voice), before either
        // brain: the UI uses this to show/save the turn like a command turn.
        return ElianeModules.route(text) != ElianeModules.Route.NONE || VOICE_AJUDA.matches(t) || VOICE_CONNECT.matches(t) ||
            VOICE_SWITCH.matches(t) || VOICE_SWAP_PROVIDER.matches(t) || VOICE_LIST_MODELS.matches(t) ||
            VOICE_MODEL_SWITCH.matches(t)
    }

    /** Runs the command, or null when [text] is not one. */
    suspend fun handle(text: String): Hybrid.Reply? {
        // Independent modules first, each owning only its own phrases:
        // bus questions never reach the screen assistant and explicit screen
        // actions never reach the bus module. Neither touches the brain.
        if (ElianeModules.route(text) == ElianeModules.Route.BUS)
            BusIntent.parse(text)?.let { return busNatural(it) }
        // Controle do celular: one-step actions run here (fast, no model);
        // a multi-step task on the local brain falls through to the agent,
        // which drives the phone_* MCP tools itself.
        // /codar on the local brain falls through to the OpenCode agent (team,
        // workspace, terminal/git, phone_* control); Hybrid adds the coding brief.
        if (norm(text).startsWith("/codar") && Hybrid.chosenBrain() == "local") return null
        if (ElianeModules.route(text) == ElianeModules.Route.SCREEN)
            PhoneIntent.parse(text)?.let { intent ->
                if (intent.kind == PhoneIntent.Kind.TASK && Hybrid.chosenBrain() == "local" &&
                    PhoneControl.ready()) return null
                return phoneNatural(intent)
            }
        if (!isCommand(text)) return null
        val t = norm(text)
        val cmd = t.substringBefore(' ')
        val arg = t.substringAfter(' ', "").trim()
        return when {
            cmd == "/lembrete" || cmd == "/lembretes" -> lembrete(text)
            cmd == "/tarefa" || cmd == "/tarefas" -> tarefa(text.trim().substringAfter(' ', "").trim())
            cmd == "/plugins" -> Hybrid.Reply(ElianeModules.statusText() + "\nCentral de Plugins em Configurações → Plugins, lembretes, tarefas e diagnóstico. Ativos: " +
                Plugins.catalog.filter { it.real && Plugins.enabled(it.id) }.joinToString(", ") { it.name } +
                ". Google/Telegram/WhatsApp aguardam OAuth/API oficial da sua conta — nada fingido como conectado.", Hybrid.onlineLabel)
            cmd == "/arquivos" -> arquivos(text.trim().substringAfter(' ', "").trim())
            cmd == "/onibus" -> onibus(text.trim().substringAfter(' ', "").trim())
            cmd == "/controle" || cmd == "/tela" -> controle(arg)
            cmd == "/codar" -> Hybrid.Reply(
                "Codar é com a IA local (OpenCode no aparelho: equipe de agentes, workspace, terminal, git e testes). " +
                    "Troque para ela em /provedor e mande de novo: /codar " + arg.ifBlank { "<tarefa>" } +
                    ". Compilar APK pesado no celular não é prometido: o agente prepara o código e o workflow do GitHub compila.",
                Hybrid.onlineLabel)
            cmd == "/equipe" -> {
                Graph.chats.openRequest.value = "route:team"
                Hybrid.Reply("Equipe de agentes: modo ${Graph.prefs.teamMode} (manual/auto/off em Configurações → Team). " +
                    "Com a IA local, peça /codar <tarefa> para codar no workspace com terminal, git e testes, " +
                    "e controlar apps pelas ferramentas phone_* com confirmação em ação sensível.", Hybrid.localLabel)
            }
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


    /** /controle: status, ligar, desligar, parar — the phone-control plugin switch. */
    private fun controle(arg: String): Hybrid.Reply {
        val label = "Assistente de tela · Controle do celular"
        return when (arg) {
            "ligar", "ativar", "on" -> {
                Plugins.setEnabled(PhoneControl.PLUGIN_ID, true)
                Graph.chats.openRequest.value = "route:phonecontrol"
                Hybrid.Reply("Plugin Controle do celular ligado. Falta ativar a acessibilidade da Eliane na tela que abri — depois peça “abre o WhatsApp” ou “o que tá na tela?”.", label)
            }
            "desligar", "desativar", "off" -> {
                Plugins.setEnabled(PhoneControl.PLUGIN_ID, false)
                Hybrid.Reply("Controle do celular desligado. Não leio nem toco em outros apps.", label)
            }
            "parar", "para" -> { PhoneControl.stop(); Hybrid.Reply("Controle parado.", label) }
            else -> Hybrid.Reply(PhoneControl.statusText() +
                "\nComandos: /controle ligar · /controle desligar · /controle parar. " +
                "Natural: “abre o WhatsApp”, “toca em Pesquisar”, “rola pra baixo”, “digita oi”, “volta”, “o que tá na tela?”, “tira um print”, “para de controlar”.", label)
        }
    }

    /**
     * Controle do celular por pergunta natural (chat e voz), antes dos cérebros:
     * passo único executa direto; tarefa completa online roda o loop PhoneAgent.
     * Desligado/sem acessibilidade vira instrução clara e abre a tela do plugin.
     */
    private suspend fun phoneNatural(intent: PhoneIntent.Intent): Hybrid.Reply {
        val label = "Assistente de tela · Controle do celular"
        if (intent.kind == PhoneIntent.Kind.STOP) {
            PhoneControl.stop()
            return Hybrid.Reply("Parei de controlar o celular.", label)
        }
        if (intent.kind == PhoneIntent.Kind.STATUS) return controle("")
        if (!PhoneControl.ready()) {
            Graph.chats.openRequest.value = "route:phonecontrol"
            return Hybrid.Reply(PhoneControl.statusText() + " Abri a tela do Controle do celular para você ativar.", label)
        }
        val text = runCatching {
            when (intent.kind) {
                PhoneIntent.Kind.SCREEN -> PhoneControl.screen()
                PhoneIntent.Kind.SHOT -> PhoneControl.screenshot()
                PhoneIntent.Kind.OPEN -> PhoneControl.openApp(intent.arg)
                PhoneIntent.Kind.TAP -> PhoneControl.tapText(intent.arg)
                PhoneIntent.Kind.SCROLL_DOWN -> PhoneControl.scroll(true)
                PhoneIntent.Kind.SCROLL_UP -> PhoneControl.scroll(false)
                PhoneIntent.Kind.BACK -> PhoneControl.global("back")
                PhoneIntent.Kind.HOME -> PhoneControl.global("home")
                PhoneIntent.Kind.RECENTS -> PhoneControl.global("recents")
                PhoneIntent.Kind.TYPE -> PhoneControl.type(intent.arg)
                PhoneIntent.Kind.TASK -> PhoneAgent.run(intent.arg)
                else -> PhoneControl.statusText()
            }
        }.getOrElse { it.message ?: "Não consegui controlar o celular agora." }
        val spoken = if (intent.kind == PhoneIntent.Kind.SCREEN)
            "Li a tela. Os textos e botões estão na conversa." else text.take(220)
        return Hybrid.Reply(text, label, spoken = spoken)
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
     * Ônibus Teresina (SIU ao vivo), ativo por padrão e por pergunta natural — sem comando:
     * "qual ônibus tá perto de mim?", "ônibus 202 tá onde?", "qual vai para o INSS?",
     * "próximos na parada da Fripisa", "me avisa quando o 202 estiver perto da parada…".
     * Answered here, before the local/online brain, in chat and voice alike. Any failure
     * (GPS off, permission denied, SIU down) becomes a clear message, never a stuck chat.
     */
    private suspend fun busNatural(intent: BusIntent.Intent): Hybrid.Reply {
        val label = "Ônibus Teresina · SIU ao vivo"
        if (!ElianeModules.busOn()) return Hybrid.Reply(
            "O módulo Ônibus Teresina está desligado (o Assistente de tela não é afetado). Ligue com /onibus ligar ou em Configurações → Ônibus Teresina e pergunte de novo.",
            label,
        )
        // "atualiza a previsão" re-runs the last bus question against the live SIU.
        val effective = if (intent.kind == BusIntent.Kind.REFRESH)
            lastBusIntent ?: BusIntent.Intent(BusIntent.Kind.NEARBY) else intent
        // Permission in context: nearby/line/destination (and an alert on the nearest stop)
        // need the phone location; a named stop does not, so it never asks.
        val needsLocation = effective.kind in setOf(
            BusIntent.Kind.NEARBY, BusIntent.Kind.LINE, BusIntent.Kind.DESTINATION,
        ) || ((effective.kind == BusIntent.Kind.ALERT || effective.kind == BusIntent.Kind.FAVORITE) &&
            effective.stopQuery == null && lastBusStop == null)
        if (needsLocation) BusPermissions.ensureLocation()?.let { return Hybrid.Reply(it, label) }
        val result = try {
            // Direct SIU answer in a few seconds: never let a slow endpoint hold chat/voice.
            withTimeoutOrNull(12_000) {
            when (effective.kind) {
                BusIntent.Kind.ALERTS -> BusResult(busAlertsText())
                BusIntent.Kind.SHARE -> BusResult(busShareText())
                BusIntent.Kind.MAP -> BusResult(busMapText(effective))
                BusIntent.Kind.FAVORITE -> BusResult(busFavoriteText(effective))
                BusIntent.Kind.NEARBY -> {
                    val pos = PhoneBridge.busLocation()
                    if (effective.stopQuery != null) busStopText(effective.stopQuery, effective.line, pos.latitude, pos.longitude)
                    else busNearbyText(pos.latitude, pos.longitude, effective.line)
                }
                BusIntent.Kind.LINE -> {
                    val pos = PhoneBridge.busLocation()
                    busLineText(effective.line.orEmpty(), pos.latitude, pos.longitude, effective.stopQuery)
                }
                BusIntent.Kind.DESTINATION -> {
                    val pos = PhoneBridge.busLocation()
                    busDestinationText(effective.destination.orEmpty(), effective.line, pos.latitude, pos.longitude)
                }
                BusIntent.Kind.STOP -> {
                    val pos = PhoneBridge.busLocationOrNull()
                    busStopText(effective.stopQuery.orEmpty(), effective.line, pos?.latitude, pos?.longitude)
                }
                BusIntent.Kind.ALERT -> BusResult(busAlertAddText(effective))
                BusIntent.Kind.REFRESH -> error("unreachable")
            }
            } ?: BusResult(
                if (effective == lastBusIntent && lastBusAnswer.isNotBlank() && System.currentTimeMillis() - lastBusAt < 30 * 60_000)
                    "O SIU demorou agora. Última previsão que peguei pode ter mudado:\n$lastBusAnswer"
                else "O SIU demorou para responder agora. Pergunte de novo em instantes que eu confiro ao vivo.",
                if (effective == lastBusIntent) lastBusCard else null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Short offline cache: the last live forecast, clearly dated, beats a dead end.
            if (effective == lastBusIntent && lastBusAnswer.isNotBlank() && System.currentTimeMillis() - lastBusAt < 30 * 60_000) {
                val whenTxt = java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR"))
                    .format(java.util.Date(lastBusAt))
                BusResult(
                    "Não consegui falar com o SIU agora. Última previsão que peguei, às $whenTxt (pode ter mudado):\n$lastBusAnswer",
                    lastBusCard?.copy(connection = "Última previsão salva", updatedAt = lastBusAt),
                )
            } else {
                BusResult(
                    e.message?.takeIf { it.isNotBlank() }
                        ?: "Não consegui falar com o SIU agora. Tente de novo em instantes.",
                )
            }
        }
        val text = result.text
        val stamped = result.card?.copy(
            refreshText = when (effective.kind) {
                BusIntent.Kind.DESTINATION -> "qual ônibus vai para ${effective.destination.orEmpty()}?"
                BusIntent.Kind.LINE -> "ônibus ${effective.line.orEmpty()} tá onde?"
                BusIntent.Kind.STOP -> "próximos ônibus na parada ${effective.stopQuery.orEmpty()}"
                else -> "qual ônibus tá perto de mim?"
            },
        )
        if (effective.kind in setOf(
                BusIntent.Kind.NEARBY, BusIntent.Kind.LINE, BusIntent.Kind.DESTINATION, BusIntent.Kind.STOP,
            ) && !text.startsWith("Não consegui falar com o SIU")
        ) {
            lastBusIntent = effective; lastBusAnswer = text; lastBusAt = System.currentTimeMillis()
            if (stamped != null) { lastBusCard = stamped; lastBusCardAt = stamped.updatedAt }
        }
        BusModuleLog.log(effective.kind.name.lowercase(),
            if (text.startsWith("Não consegui falar com o SIU")) "sem resposta do SIU" else "ok")
        // Voice gets the short version: title + first three arrivals, the rest stays on screen.
        val spoken = text.lines().filter { it.isNotBlank() }.take(4).joinToString(". ")
            .replace("•", "").replace(Regex("\\s+"), " ").trim()
        // Card above, organized text below; if the card payload ever fails to render,
        // the text alone is the fallback (see BusCard.parse / strip).
        return Hybrid.Reply(BusCard.embed(text, stamped), label, spoken = spoken.takeIf { it.isNotBlank() })
    }

    private fun busShareText(): String {
        if (lastBusAnswer.isBlank()) return "Ainda não tenho uma previsão para compartilhar. Pergunte “qual ônibus tá perto de mim?” primeiro."
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, lastBusAnswer)
        }
        runCatching {
            Graph.app.startActivity(
                android.content.Intent.createChooser(send, "Compartilhar previsão de ônibus")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { return "Não consegui abrir o compartilhamento agora." }
        return "Abrindo o compartilhamento com a última previsão."
    }

    private suspend fun busMapText(intent: BusIntent.Intent): String {
        val stop = if (intent.stopQuery != null) {
            val pos = PhoneBridge.busLocationOrNull()
            SiuBus.resolveStop(intent.stopQuery, Graph.prefs.googleMapsKey.trim(), pos?.latitude, pos?.longitude)
                ?: return "Não encontrei uma parada perto de \"${intent.stopQuery}\" no SIU para abrir no mapa."
        } else lastBusStop ?: return "Qual parada? Diga, por exemplo: “abre no mapa a parada do Fripisa”."
        lastBusStop = stop
        val geo = android.net.Uri.parse(
            "geo:${stop.lat},${stop.lng}?q=${stop.lat},${stop.lng}(${android.net.Uri.encode("Parada ${stop.name}")})"
        )
        runCatching {
            Graph.app.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, geo)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { return "Não consegui abrir o mapa agora. A parada é ${stop.name} (${stop.code})." }
        return "Abrindo no mapa a parada ${stop.name} (${stop.code})."
    }

    private suspend fun busFavoriteText(intent: BusIntent.Intent): String {
        val stop = when {
            intent.stopQuery != null -> {
                val pos = PhoneBridge.busLocationOrNull()
                SiuBus.resolveStop(intent.stopQuery, Graph.prefs.googleMapsKey.trim(), pos?.latitude, pos?.longitude)
                    ?: return "Não encontrei uma parada perto de \"${intent.stopQuery}\" no SIU para favoritar."
            }
            lastBusStop != null -> lastBusStop!!
            else -> {
                val pos = PhoneBridge.busLocation()
                SiuBus.nearbyStops(pos.latitude, pos.longitude).firstOrNull()
                    ?: return "Não encontrei parada perto de você no SIU agora."
            }
        }
        lastBusStop = stop
        val alert = BusAlerts.add(stop.code, stop.name, intent.line.orEmpty(), intent.thresholdMin)
        BusAlerts.start()
        val notif = BusPermissions.ensureNotifications()
        return "Parada favoritada: ${alert.stopName} (${alert.stopCode})" +
            (if (alert.line.isBlank()) "" else ", linha ${alert.line}") +
            ". Vou avisar quando o ônibus estiver a ${alert.thresholdMin} min ou menos, mesmo com o app fechado" +
            (if (notif) "." else " — mas as notificações estão desligadas, então o aviso não aparece até você permitir.")
    }

    /** /onibus: module switch/status, plus hidden compatibility for the old explicit form. */
    private suspend fun onibus(arg: String): Hybrid.Reply = when (arg.lowercase()) {
        "ligar", "ativar", "on" -> {
            Plugins.setEnabled(ElianeModules.BUS_ID, true)
            BusModuleLog.log("modulo", "ligado")
            Hybrid.Reply("Módulo Ônibus Teresina ligado. Pergunte “qual ônibus tá perto de mim?” — o Assistente de tela continua como estava.", "Ônibus Teresina · SIU ao vivo")
        }
        "desligar", "desativar", "off" -> {
            Plugins.setEnabled(ElianeModules.BUS_ID, false)
            BusModuleLog.log("modulo", "desligado")
            Hybrid.Reply("Módulo Ônibus Teresina desligado: sem perguntas de ônibus, widget nem alertas. O Assistente de tela não é afetado.", "Ônibus Teresina · SIU ao vivo")
        }
        "status" -> Hybrid.Reply(
            "Ônibus Teresina: ${if (ElianeModules.busOn()) "ligado" else "desligado"} · " +
                "${BusAlerts.list().count { it.enabled }} alerta(s) ativo(s) · " +
                "localização ${if (BusPermissions.hasLocation()) "permitida" else "não permitida"} · " +
                "notificações ${if (BusPermissions.hasNotifications()) "permitidas" else "desligadas"}.\n" +
                "Comandos: /onibus ligar · /onibus desligar · /onibus status. Natural: “qual ônibus tá perto de mim?”, “ônibus 202 tá onde?”.",
            "Ônibus Teresina · SIU ao vivo")
        else -> when {
        arg.isBlank() -> busNatural(BusIntent.Intent(BusIntent.Kind.NEARBY))
        arg.lowercase() in setOf("alertas", "favoritas", "favoritos") ->
            busNatural(BusIntent.Intent(BusIntent.Kind.ALERTS))
        else -> busNatural(BusIntent.Intent(BusIntent.Kind.STOP, stopQuery = arg))
        }
    }

    private fun busAlertsText(): String {
        val alerts = BusAlerts.list()
        if (alerts.isEmpty()) return "Nenhuma parada favorita ainda. Diga, por exemplo: “me avisa quando o ônibus 202 estiver perto da parada do Fripisa”."
        return "Paradas favoritas:\n" + alerts.joinToString("\n") {
            "• ${it.stopName} (parada ${it.stopCode})" +
                (if (it.line.isBlank()) " — qualquer linha" else " — linha ${it.line}") +
                " · alerta a ${it.thresholdMin} min" + (if (it.enabled) "" else " · desligado")
        }
    }

    private suspend fun busAlertAddText(intent: BusIntent.Intent): String {
        val key = Graph.prefs.googleMapsKey.trim()
        val stop = if (intent.stopQuery != null) {
            val pos = PhoneBridge.busLocationOrNull()
            SiuBus.resolveStop(intent.stopQuery, key, pos?.latitude, pos?.longitude)
                ?: return "Não encontrei uma parada perto de \"${intent.stopQuery}\" no SIU. Tente a rua, avenida ou um ponto de referência."
        } else {
            val pos = PhoneBridge.busLocation()
            SiuBus.nearbyStops(pos.latitude, pos.longitude).firstOrNull()
                ?: return "Não encontrei parada perto de você no SIU agora."
        }
        lastBusStop = stop
        val alert = BusAlerts.add(stop.code, stop.name, intent.line.orEmpty(), intent.thresholdMin)
        BusAlerts.start()
        val notif = BusPermissions.ensureNotifications()
        return "Pronto, vou te avisar quando " +
            (if (alert.line.isBlank()) "um ônibus" else "o ônibus ${alert.line}") +
            " estiver a ${alert.thresholdMin} min ou menos da parada ${alert.stopName} (${alert.stopCode}). " +
            "O alerta funciona mesmo com o app fechado: fica uma notificação discreta de alerta ativo, " +
            "usa pouca bateria e para sozinho ao desativar. Só não funciona se você forçar a parada do app " +
            "nas configurações do Android, até abrir a Eliane de novo." +
            (if (notif) "" else " Atenção: as notificações estão desligadas, então o aviso não aparece até você permitir.")
    }

    private fun forecastText(a: JSONObject): String {
        val forecast = a.optString("forecast")
        if (!a.optBoolean("real_time")) return "$forecast (horário programado)"
        val min = if (a.has("minutes")) a.optInt("minutes") else null
        return when {
            min == null -> forecast.ifBlank { "chegando" }
            min <= 0 -> "chegando agora"
            min == 1 -> "em 1 minuto"
            else -> "em $min minutos"
        }
    }

    private fun arrivalLine(a: JSONObject, stopName: String? = null, distanceM: Int? = null): String {
        val line = a.optString("line")
        val name = a.optString("line_name")
        val direction = a.optString("direction")
        return buildString {
            append("• ").append(line)
            if (name.isNotBlank()) append(" ").append(name)
            append(" — ").append(forecastText(a))
            if (direction.isNotBlank() && direction != "direção desconhecida") append(" · ").append(direction)
            if (!stopName.isNullOrBlank()) append(" · parada ").append(stopName)
            if (distanceM != null) {
                append(" (").append(distanceM).append(" m de você")
                if (distanceM >= 100) append(", ~").append((distanceM / 80).coerceAtLeast(1)).append(" min a pé, estimado")
                append(")")
            }
        }
    }

    private fun arrivalsOf(arr: JSONArray?): List<JSONObject> =
        if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }


    // ---------- rich bus card (Controle de Ônibus) ----------

    private fun fmtDist(m: Int): String =
        if (m < 1000) "$m m" else String.format(java.util.Locale("pt", "BR"), "%.1f km", m / 1000.0)

    private fun clockPlus(minutes: Int): String =
        java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR"))
            .format(java.util.Date(System.currentTimeMillis() + minutes * 60_000L))

    /** Horário Previsto: the SIU scheduled departure, or now + live minutes. Never invented. */
    private fun scheduledOf(a: JSONObject): String {
        val forecast = a.optString("forecast")
        Regex("""(\d{1,2}:\d{2})""").find(forecast)?.let { return it.groupValues[1] }
        if (a.optBoolean("real_time") && a.has("minutes")) return clockPlus(a.optInt("minutes"))
        return "—"
    }

    /** Horário Real: only what the live forecast actually says. */
    private fun realOf(a: JSONObject): String = when {
        !a.optBoolean("real_time") -> "—"
        a.has("minutes") && a.optInt("minutes") <= 0 -> "agora"
        else -> "ao vivo"
    }

    private fun statusOf(a: JSONObject): String = when {
        a.optBoolean("real_time") && a.has("minutes") && a.optInt("minutes") <= 0 -> "Chegou"
        a.optString("direction") == "saindo do centro" && a.optBoolean("real_time") -> "Voltando"
        a.optBoolean("real_time") -> "Vindo"
        a.optString("forecast").startsWith("SAÍDA", true) || a.optString("forecast").startsWith("SAIDA", true) -> "Saindo"
        else -> "—"
    }

    private fun destinationOf(a: JSONObject, fallback: String?): String = when {
        !fallback.isNullOrBlank() -> fallback
        a.optString("direction") == "indo para o centro" -> "Centro"
        a.optString("line_name").isNotBlank() -> a.optString("line_name")
        a.optString("direction").isNotBlank() && a.optString("direction") != "direção desconhecida" ->
            a.optString("direction").replaceFirstChar { it.uppercase() }
        else -> "—"
    }

    private data class CardInput(
        val a: JSONObject,
        val stopName: String?,
        val stopDistM: Int?,
        val stopCode: Long = 0L,
        val destinationFallback: String? = null,
        val extraNote: String? = null,
        val stopLat: Double = 0.0,
        val stopLng: Double = 0.0,
    )

    /**
     * Builds the card from live SIU rows: table fields derived from the forecast,
     * vehicle positions from V3/retornaVeiculosMapa and the route polyline from
     * V3/buscarItinerario (both best-effort — missing geometry just leaves the map
     * schematic). Fields the SIU did not provide stay "—".
     */
    private suspend fun buildCard(
        locationLabel: String,
        user: BusCard.Point?,
        stop: BusCard.Point?,
        destination: BusCard.Point?,
        inputs: List<CardInput>,
        queriedAt: String,
        emptyNote: String = "",
        prefetchedVehicles: List<SiuBus.Vehicle> = emptyList(),
    ): BusCard.Data {
        val anchor = user ?: stop
        // Vehicles + route in parallel with a ceiling: map extras never hold the table.
        val (vehicles, route) = kotlinx.coroutines.coroutineScope {
            val vehiclesJob = async {
                prefetchedVehicles.ifEmpty {
                    if (anchor == null) emptyList() else runCatching {
                        kotlinx.coroutines.withTimeoutOrNull(1_200) {
                            SiuBus.liveVehicles(
                                inputs.mapNotNull { it.a.optLong("itinerary").takeIf { id -> id > 0 } },
                                anchor.lat, anchor.lng,
                            )
                        }.orEmpty()
                    }.getOrDefault(emptyList())
                }
            }
            val routeJob = async {
                runCatching {
                    kotlinx.coroutines.withTimeoutOrNull(1_200) {
                        inputs.firstNotNullOfOrNull { it.a.optLong("itinerary").takeIf { id -> id > 0 } }
                            ?.let { SiuBus.routePoints(it) }
                    }
                }.getOrNull().orEmpty().map { BusCard.Point(it.first, it.second) }
            }
            vehiclesJob.await() to routeJob.await()
        }
        val unusedVehicles = vehicles.toMutableList()
        val rows = inputs.map { input ->
            val a = input.a
            val vehicle = (unusedVehicles.firstOrNull {
                it.vehicle.isNotBlank() && it.vehicle == a.optString("vehicle")
            } ?: unusedVehicles.firstOrNull {
                it.line.isNotBlank() && it.line.trimStart('0') == a.optString("line").trimStart('0') &&
                    (a.optLong("itinerary") == 0L || it.itinerary == 0L || it.itinerary == a.optLong("itinerary"))
            }).also { if (it != null) unusedVehicles.remove(it) }
            val location = when {
                a.optBoolean("real_time") && a.has("minutes") && a.optInt("minutes") <= 0 -> "No ponto"
                vehicle != null && user != null -> "A ${fmtDist(vehicle.distanceM)} de você"
                input.stopDistM != null -> "Parada a ${fmtDist(input.stopDistM)}"
                !input.stopName.isNullOrBlank() -> input.stopName
                else -> "—"
            }
            val notes = listOfNotNull(
                forecastText(a).takeIf { it.isNotBlank() },
                a.optString("direction").takeIf { it.isNotBlank() && it != "direção desconhecida" },
                input.stopName?.takeIf { it.isNotBlank() }?.let { "parada $it" },
                a.optString("vehicle").takeIf { it.isNotBlank() }?.let { "veículo $it" },
                if (a.optBoolean("accessible")) "acessível" else null,
                input.extraNote?.takeIf { it.isNotBlank() },
            ).joinToString(" · ").ifBlank { "—" }
            BusCard.Row(
                line = a.optString("line").ifBlank { "—" },
                destination = destinationOf(a, input.destinationFallback),
                scheduled = scheduledOf(a),
                real = realOf(a),
                status = statusOf(a),
                location = location,
                notes = notes,
                stopCode = input.stopCode,
                stopName = input.stopName.orEmpty(),
                direction = a.optString("direction"),
                vehicleId = vehicle?.vehicle ?: a.optString("vehicle"),
                vehicleLat = vehicle?.lat ?: 0.0,
                vehicleLng = vehicle?.lng ?: 0.0,
                stopLat = input.stopLat.takeIf { it != 0.0 } ?: a.optDouble("stop_lat"),
                stopLng = input.stopLng.takeIf { it != 0.0 } ?: a.optDouble("stop_lng"),
            )
        }
        // Pre-calculate routes seen here: next destination question is cache-fast.
        Graph.scope.launch {
            runCatching {
                SiuBus.warmRoutes(inputs.mapNotNull { it.a.optLong("itinerary").takeIf { id -> id > 0 } }.distinct().take(4))
            }
        }
        return BusCard.Data(
            updatedAt = System.currentTimeMillis(),
            queriedAt = queriedAt,
            connection = "SIU ao vivo",
            locationLabel = locationLabel,
            user = user,
            stop = stop,
            destination = destination,
            vehicles = vehicles.map { BusCard.Point(it.lat, it.lng, it.line) },
            route = route,
            rows = rows,
            emptyNote = emptyNote,
        )
    }

    private suspend fun busNearbyText(lat: Double, lng: Double, line: String?): BusResult {
        val root = JSONObject(SiuBus.nearbyJson(lat, lng, limit = 6, radiusM = null, withArrivals = true, lineFilter = line))
        val stops = arrivalsOf(root.optJSONArray("stops"))
        val user = BusCard.Point(lat, lng, "Você está aqui")
        if (stops.isEmpty()) return BusResult(
            "Não encontrei paradas perto de você no SIU agora.",
            buildCard("Sua localização", user, null, null, emptyList(), root.optString("queried_at"),
                "Nenhuma parada perto de você no SIU agora."),
        )
        data class Row(val a: JSONObject, val stop: String, val dist: Int, val code: Long,
                       val lat: Double, val lng: Double)
        // Complete list both ways: centro-bound first, then bairro-bound, each by
        // minutes. Card table scrolls; spoken/text answer stays the top few.
        val rows = stops.flatMap { st ->
            arrivalsOf(st.optJSONArray("arrivals")).map {
                Row(it, st.optString("name"), st.optInt("distance_m"), st.optLong("code"),
                    st.optDouble("lat"), st.optDouble("lng"))
            }
        }.distinctBy { "${it.a.optString("line")}|${it.stop}|${it.a.optString("direction")}|${it.a.optString("forecast")}|${it.a.optString("vehicle")}" }
            .sortedWith(compareBy(
                { if (it.a.optString("direction") == "indo para o centro") 0 else 1 },
                { if (it.a.optBoolean("real_time")) 0 else 1 },
                { if (it.a.has("minutes")) it.a.optInt("minutes") else Int.MAX_VALUE }, { it.dist }))
            .take(24)
        val nearest = stops.first()
        val stopPoint = if (nearest.has("lat") && nearest.has("lng"))
            BusCard.Point(nearest.optDouble("lat"), nearest.optDouble("lng"), nearest.optString("name")) else null
        if (stopPoint != null) lastBusStop = SiuBus.Stop(
            nearest.optLong("code"), nearest.optString("name"),
            nearest.optDouble("lat"), nearest.optDouble("lng"), nearest.optDouble("distance_m"),
        )
        val card = buildCard(
            locationLabel = "Parada mais perto: ${nearest.optString("name")} (${fmtDist(nearest.optInt("distance_m"))})",
            user = user, stop = stopPoint, destination = null,
            inputs = rows.map { CardInput(it.a, it.stop, it.dist, it.code, stopLat = it.lat, stopLng = it.lng) },
            queriedAt = root.optString("queried_at"),
            emptyNote = if (rows.isEmpty()) "Nenhuma previsão de ônibus agora no SIU." else "",
        )
        if (rows.isEmpty()) return BusResult(
            "Parada mais perto: ${nearest.optString("name")} (${nearest.optInt("distance_m")} m). " +
                "Nenhuma previsão de ônibus agora no SIU.", card,
        )
        return BusResult(
            "Ônibus perto de você agora (indo ao centro e voltando ao bairro; toque numa linha da tabela para ver onde está):\n" +
                rows.take(8).joinToString("\n") { arrivalLine(it.a, it.stop, it.dist) },
            card,
        )
    }

    private suspend fun busLineText(line: String, lat: Double, lng: Double, place: String? = null): BusResult {
        val root = JSONObject(SiuBus.lineNearbyJson(line, lat, lng, limit = 8))
        val rows = arrivalsOf(root.optJSONArray("arrivals"))
            .distinctBy { "${it.optString("stop_name")}|${it.optString("direction")}|${it.optString("forecast")}" }
            .take(12)
        val user = BusCard.Point(lat, lng, "Você está aqui")
        val first = rows.firstOrNull()
        val stopPoint = if (first != null && first.has("stop_lat") && first.has("stop_lng"))
            BusCard.Point(first.optDouble("stop_lat"), first.optDouble("stop_lng"), first.optString("stop_name")) else null
        val vehicles = arrivalsOf(root.optJSONArray("live_vehicles")).mapNotNull { v ->
            if (!v.has("lat") || !v.has("lng")) null else SiuBus.Vehicle(
                v.optString("line"), v.optString("vehicle"),
                v.optDouble("lat"), v.optDouble("lng"), v.optInt("distance_from_you_m"),
            )
        }
        val card = buildCard(
            locationLabel = first?.let { "Parada ${it.optString("stop_name")} (${fmtDist(it.optInt("stop_distance_m"))})" }
                ?: "Sua localização",
            user = user, stop = stopPoint, destination = null,
            inputs = rows.map {
                CardInput(it, it.optString("stop_name"), it.optInt("stop_distance_m"), it.optLong("stop"))
            },
            queriedAt = root.optString("queried_at"),
            emptyNote = if (rows.isEmpty()) root.optString("note")
                .ifBlank { "Nenhuma previsão da linha $line nas paradas próximas de você agora." } else "",
            prefetchedVehicles = vehicles,
        )
        val placeNote = place?.takeIf { it.isNotBlank() }?.let {
            "Você falou de $it. Não consigo confirmar uma passagem que já passou; conferindo a linha $line ao vivo no SIU agora:\n"
        }.orEmpty()
        if (rows.isEmpty()) return BusResult(placeNote + card.emptyNote, card)
        val title = rows.first().let { it.optString("line") + if (it.optString("line_name").isBlank()) "" else " " + it.optString("line_name") }
        val vehicleNote = vehicles.minByOrNull { it.distanceM }?.let {
            "Ônibus da linha mais perto de você agora: a ${fmtDist(it.distanceM)} (posição ao vivo do SIU).\n"
        }.orEmpty()
        return BusResult(
            placeNote + vehicleNote + "Linha $title perto de você:\n" + rows.joinToString("\n") {
                arrivalLine(it, it.optString("stop_name"), it.optInt("stop_distance_m"))
            }, card,
        )
    }

    private suspend fun busDestinationText(destination: String, line: String?, lat: Double, lng: Double): BusResult {
        val root = JSONObject(
            SiuBus.toDestinationJson(
                destination = destination, destLat = null, destLng = null,
                originLat = lat, originLng = lng, originQuery = null, lineQuery = line,
                maxWalkM = 1000, destRadiusM = 800, googleKey = Graph.prefs.googleMapsKey.trim(),
            )
        )
        val dest = root.optJSONObject("destination")
        val destName = dest?.optString("name")?.takeIf { it.isNotBlank() } ?: destination
        val destAddr = dest?.optString("address")?.takeIf { it.isNotBlank() }
        val options = arrivalsOf(root.optJSONArray("options")).take(12)
        val user = BusCard.Point(lat, lng, "Você está aqui")
        val destPoint = if (dest != null && dest.has("lat") && dest.has("lng"))
            BusCard.Point(dest.optDouble("lat"), dest.optDouble("lng"), destName) else null
        val first = options.firstOrNull()
        val stopPoint = if (first != null && first.has("stop_lat") && first.has("stop_lng"))
            BusCard.Point(first.optDouble("stop_lat"), first.optDouble("stop_lng"), first.optString("stop_name")) else null
        val card = buildCard(
            locationLabel = "Destino: $destName",
            user = user, stop = stopPoint, destination = destPoint,
            inputs = options.map { a ->
                CardInput(
                    a, a.optString("stop_name"), a.optInt("stop_distance_m"), a.optLong("stop"),
                    destinationFallback = destName,
                    extraNote = a.optString("near_destination_stop").takeIf { it.isNotBlank() }
                        ?.let { "desça perto de $it" },
                )
            },
            queriedAt = root.optString("queried_at"),
            emptyNote = if (options.isEmpty())
                "Nenhum ônibus perto de você com previsão agora passa por $destName." else "",
        )
        if (options.isEmpty()) return BusResult(
            "Nenhum ônibus perto de você com previsão agora passa por $destName" +
                (if (destAddr != null) " ($destAddr)" else "") + ". Tente de novo em alguns minutos.", card,
        )
        return BusResult(
            "Para $destName" + (if (destAddr != null) " ($destAddr)" else "") + ", perto de você:\n" +
                options.joinToString("\n") { a ->
                    arrivalLine(a, a.optString("stop_name"), a.optInt("stop_distance_m")) +
                        a.optString("near_destination_stop").takeIf { it.isNotBlank() }
                            ?.let { " · desça perto de $it" }.orEmpty()
                }, card,
        )
    }

    private suspend fun busStopText(query: String, line: String?, lat: Double?, lng: Double?): BusResult {
        val root = JSONObject(
            SiuBus.stopLookupJson(query, null, lat, lng, Graph.prefs.googleMapsKey.trim(), limit = 3)
        )
        val single = root.optJSONObject("stop")
        val stops = if (single != null) listOf(single) else arrivalsOf(root.optJSONArray("stops"))
        val user = if (lat != null && lng != null) BusCard.Point(lat, lng, "Você está aqui") else null
        if (stops.isEmpty()) return BusResult(
            "Não encontrei uma parada perto de \"$query\" no SIU. Tente a rua, avenida ou um ponto de referência.",
            buildCard("Parada: $query", user, null, null, emptyList(), "",
                "Não encontrei uma parada perto de \"$query\" no SIU."),
        )
        val st = stops.first()
        var arrivals = arrivalsOf(st.optJSONArray("arrivals"))
        if (!line.isNullOrBlank()) {
            val wanted = line.trimStart('0')
            arrivals = arrivals.filter { it.optString("line").trimStart('0') == wanted }
        }
        val dist = if (st.has("distance_m")) " (${st.optInt("distance_m")} m)" else ""
        val stopPoint = if (st.has("lat") && st.has("lng"))
            BusCard.Point(st.optDouble("lat"), st.optDouble("lng"), st.optString("name")) else null
        if (stopPoint != null) lastBusStop = SiuBus.Stop(
            st.optLong("code"), st.optString("name"), st.optDouble("lat"), st.optDouble("lng"),
            if (st.has("distance_m")) st.optDouble("distance_m") else 0.0,
        )
        val shown = arrivals.take(16)
        val card = buildCard(
            locationLabel = "Parada ${st.optString("name")} (${st.optLong("code")})$dist",
            user = user, stop = stopPoint, destination = null,
            inputs = shown.map {
                CardInput(it, st.optString("name"),
                    if (st.has("distance_m")) st.optInt("distance_m") else null, st.optLong("code"))
            },
            queriedAt = st.optString("queried_at"),
            emptyNote = if (shown.isEmpty()) "Nenhuma previsão" +
                (if (line.isNullOrBlank()) "" else " da linha $line") + " agora no SIU." else "",
        )
        val head = "Parada ${st.optString("name")} (${st.optLong("code")})$dist"
        if (arrivals.isEmpty()) return BusResult(
            "$head: nenhuma previsão" + (if (line.isNullOrBlank()) "" else " da linha $line") + " agora no SIU.",
            card,
        )
        val alt = stops.drop(1).take(2).map { it.optString("name") }.filter { it.isNotBlank() }
        return BusResult(
            head + ":\n" + shown.joinToString("\n") { arrivalLine(it) } +
                (if (alt.isEmpty()) "" else "\nOutras paradas perto: " + alt.joinToString(" · ")),
            card,
        )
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
            Módulos independentes (desligar um não afeta o outro; nenhum é o cérebro):
            • Ônibus Teresina (SIU) — /onibus ligar|desligar|status; natural, sem comando:
              "qual ônibus tá perto de mim?", "ônibus 202 tá onde?", "qual ônibus vai para o INSS?",
              "próximos na parada da Fripisa", "me avisa quando o 202 estiver perto da parada do Fripisa",
              "atualiza a previsão", "favorita essa parada", "abre essa parada no mapa", "compartilha essa previsão"
            • Assistente de tela / Controle do celular (desligado por padrão) — /controle ligar|desligar|parar;
              natural: "abre o WhatsApp", "toca em Pesquisar", "rola pra baixo", "digita oi", "o que tá na tela?",
              "tira um print", "para de controlar" — ação sensível pede sua confirmação
            • /codar <tarefa> — IA local coda no aparelho (equipe, workspace, terminal, git, testes; APK compila no workflow do GitHub)
            • /equipe — equipe de agentes que codam e controlam o celular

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
