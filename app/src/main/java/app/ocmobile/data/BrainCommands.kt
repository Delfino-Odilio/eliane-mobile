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

    /** True when [text] is one of these commands (so callers route it here even offline). */
    fun isCommand(text: String): Boolean {
        val t = norm(text)
        if (t.startsWith("/")) return t.split(Regex("\\s+")).first() in
            setOf("/ajuda", "/help", "/comandos", "/trocar", "/conectar", "/provedor", "/online", "/local", "/auto", "/automatico", "/models", "/modelos", "/modelo")
        if (Regex("""^(ajuda|help|comandos|quais (sao )?os comandos|lista(r)? (os )?comandos|me ajuda)$""").containsMatchIn(t)) return true
        return Regex("""^(conecta|conectar|conecte)(\s+(na|no|com|a|o))?\s*(ia local|local|online|provedor|openrouter|automatico|status)?$""").containsMatchIn(t) ||
            Regex("""^(troca|trocar|muda|mudar|usa|usar|ativa|ativar|volta|voltar)\b.*\b(ia local|local|online|provedor|openrouter|automatico)\b""").containsMatchIn(t) ||
            Regex("""^(lista|listar|mostra|mostrar|quais)\b.*\bmodelos?\b""").containsMatchIn(t) ||
            Regex("""^(troca|trocar|muda|mudar)\b.*\bmodelo\b""").containsMatchIn(t)
    }

    /** Runs the command, or null when [text] is not one. */
    suspend fun handle(text: String): Hybrid.Reply? {
        if (!isCommand(text)) return null
        val t = norm(text)
        val arg = t.substringAfter(' ', "").trim()
        return when {
            t.startsWith("/ajuda") || t.startsWith("/help") || t.startsWith("/comandos") ||
                Regex("""^(ajuda|help|comandos|quais (sao )?os comandos|lista(r)? (os )?comandos|me ajuda)$""").containsMatchIn(t) -> ajuda()
            t.startsWith("/models") || t.startsWith("/modelos") || t.startsWith("/modelo") -> models(arg)
            Regex("""^(lista|listar|mostra|mostrar|quais)\b.*\bmodelos?\b""").containsMatchIn(t) -> models("")
            Regex("""^(troca|trocar|muda|mudar)\b.*\bmodelo\b""").containsMatchIn(t) ->
                models(t.replace(Regex("""^.*\bmodelo\b\s*(para\s+|pra\s+)?"""), "").trim())
            t.startsWith("/provedor") || (Regex("""^(troca|trocar|muda|mudar)\b.*\bprovedor\b""").containsMatchIn(t) && !Regex("""\b(online|local)\b""").containsMatchIn(t)) -> provedor(arg)
            t.startsWith("/conectar") || Regex("""^(conecta|conectar|conecte)\b""").containsMatchIn(t) -> conectar(t, arg)
            else -> trocar(t, arg)
        }
    }

    /** /ajuda: every command, answered by the app itself in chat and voice alike. */
    private fun ajuda(): Hybrid.Reply {
        val mode = when (Graph.prefs.brainMode) {
            "local" -> "IA local"
            "online" -> "provedor online"
            else -> "automático (online principal, local no aparelho)"
        }
        val text = """
            Comandos da Eliane (chat e voz):
            • /ajuda — esta lista (por voz: "ajuda" ou "quais os comandos")
            • /conectar — mostra quem está conectado · /conectar online|local|auto troca manualmente
            • /provedor — troca para o outro provedor conectado (contexto vai junto) · /provedor online|local|auto|status
            • /trocar — alterna IA local ↔ provedor online
            • /online — só o provedor online · OpenRouter
            • /local — só a IA local, no aparelho (se demorar +15s, o online assume)
            • /auto — automático: online principal, local assume o que mexe no aparelho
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
        val want = when {
            arg.startsWith("online") || arg.startsWith("openrouter") || Regex("""\b(online|openrouter|provedor)\b""").containsMatchIn(t) && !t.startsWith("/conectar") -> "online"
            arg.startsWith("local") || Regex("""\b(ia local|local)\b""").containsMatchIn(t) && !t.startsWith("/conectar") -> "local"
            arg.startsWith("auto") || Regex("""\bautomatico\b""").containsMatchIn(t) && !t.startsWith("/conectar") -> "auto"
            else -> "status"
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
        arg.startsWith("status") -> conectar("/conectar", "status")
        arg.startsWith("online") || arg.startsWith("openrouter") -> trocar("/provedor", "online")
        arg.startsWith("local") -> trocar("/provedor", "local")
        arg.startsWith("auto") -> trocar("/provedor", "auto")
        Graph.prefs.brainMode == "local" -> trocar("/provedor", "online")
        else -> trocar("/provedor", "local")
    }

    private fun trocar(t: String, arg: String): Hybrid.Reply {
        val want = when {
            arg.startsWith("online") || arg.startsWith("openrouter") || t == "/online" ||
                Regex("""\b(online|provedor|openrouter)\b""").containsMatchIn(t) && !t.startsWith("/trocar") -> "online"
            arg.startsWith("local") || t == "/local" ||
                Regex("""\b(ia local|local)\b""").containsMatchIn(t) && !t.startsWith("/trocar") -> "local"
            arg.startsWith("auto") || t == "/auto" || t == "/automatico" ||
                Regex("""\bautomatico\b""").containsMatchIn(t) && !t.startsWith("/trocar") -> "auto"
            // plain /trocar (or "troca" with no side): alternate between the two brains
            Graph.prefs.brainMode == "local" -> "online"
            else -> "local"
        }
        if (want == "online" && !OpenRouter.connected) {
            return Hybrid.Reply(
                "O provedor online ainda não está conectado. Conecte na OpenRouter em Configurações → OpenRouter " +
                    "(abrir openrouter.ai/keys, criar a chave e colar no app) e depois diga /online.",
                Hybrid.localLabel,
            )
        }
        Graph.prefs.brainMode = want
        if (want == "online" || want == "auto") Graph.prefs.aiMode = "openrouter"
        if (want == "local") {
            Graph.prefs.aiMode = "local"
            // wake the local brain now so the next message doesn't wait for the start
            if (Graph.runtime.state.value !is RuntimeState.Running && !Graph.devices.isRemote) {
                Graph.scope.launch { runCatching { Graph.runtime.startServer() } }
            }
        }
        val localStatus = if (Graph.runtime.state.value is RuntimeState.Running) "servidor local rodando" else "servidor local iniciando"
        val msg = when (want) {
            "online" -> "Pronto: agora quem responde é o provedor online · OpenRouter (${OpenRouter.modelName}). " +
                "O contexto da conversa veio junto. Pedido que mexe no aparelho eu passo para a IA local assumir. Diga /provedor para voltar."
            "local" -> "Pronto: agora quem responde é a IA local, no aparelho ($localStatus). " +
                "O contexto da conversa veio junto. Se ela demorar mais de 15 segundos, o provedor online assume aquela resposta. Diga /provedor para voltar."
            else -> "Pronto: modo automático — o provedor online é o principal e a IA local assume o que mexe no aparelho."
        }
        return Hybrid.Reply(msg, if (want == "local") Hybrid.localLabel else Hybrid.onlineLabel)
    }

    private suspend fun models(arg: String): Hybrid.Reply {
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
            ?: list.firstOrNull { norm(it.id).contains(q) || norm(it.name).contains(q) }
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
            ?: all.firstOrNull { (p, m) -> norm("${p.id}/${m.id}").contains(q) || norm(m.name).contains(q) }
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
