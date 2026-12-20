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
            setOf("/ajuda", "/help", "/comandos", "/trocar", "/conectar", "/provedor", "/online", "/local", "/auto", "/automatico", "/models", "/modelos", "/modelo")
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
            • "pede para a Muse …" — deixa um pedido para a sua Muse
            • "o que a Muse respondeu" — lê a última resposta da sua Muse

            Agora quem responde: $mode.
            Dica: os botões IA local / Online / Auto acima do campo de mensagem trocam de cérebro num toque, levando o contexto da conversa.
        """.trimIndent()
        return Hybrid.Reply(text, if (Graph.prefs.brainMode == "local") Hybrid.localLabel else Hybrid.onlineLabel)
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
        val mode = when (Graph.prefs.brainMode) {
            "local" -> "IA local"
            "online" -> "provedor online"
            else -> "automático"
        }
        val local = when {
            Graph.devices.isRemote -> "computador remoto"
            Graph.runtime.state.value is RuntimeState.Running && Graph.events.connected.value -> "conectada (servidor rodando)"
            Graph.runtime.state.value is RuntimeState.Running -> "servidor rodando, reconectando…"
            else -> "desconectada (servidor parado)"
        }
        val online = if (OpenRouter.connected) "conectado · ${OpenRouter.modelName}" else "não conectado (Configurações → OpenRouter)"
        val text = "Conexões da Eliane:\n" +
            "• IA local: $local\n" +
            "• Provedor online · OpenRouter: $online\n" +
            "• Quem responde agora: $mode\n" +
            "Para trocar manualmente: /conectar online, /conectar local ou /conectar auto."
        return Hybrid.Reply(text, if (Graph.prefs.brainMode == "local") Hybrid.localLabel else Hybrid.onlineLabel)
    }

    /**
     * /provedor: the simple switch. Bare, it swaps to the other connected provider
     * (local -> online when OpenRouter is connected, online/auto -> local); with an
     * argument it picks that provider. The conversation context travels (see Hybrid).
     */
    private fun provedor(arg: String): Hybrid.Reply = when {
        arg == "status" -> conectar("/conectar", "status")
        arg.isBlank() && Graph.prefs.brainMode == "local" -> trocar("/provedor", "online")
        arg.isBlank() -> trocar("/provedor", "local")
        else -> sideOf(arg)?.let { trocar("/provedor", it) }
            ?: invalido("/provedor, /provedor online, /provedor local, /provedor auto ou /provedor status")
    }

    private fun trocar(t: String, arg: String): Hybrid.Reply {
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
