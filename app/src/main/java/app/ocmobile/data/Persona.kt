package app.ocmobile.data

import app.ocmobile.Graph

/**
 * Who the agent is in the Eliane look: its name, that it is two glowing pink eyes on a deep blue night sky,
 * where it lives and which model it runs on. Sent as an instruction with every message; turned off in the
 * "Eliane" tab in settings. The model is named honestly: the personality is Eliane, the brains are the
 * selected model via OpenCode.
 */
object Persona {
    val on: Boolean get() = Graph.prefs.edition == "cloud" && Graph.prefs.mascotPersona

    /** One-line persona for simple messages: identity without the full brief. */
    fun shortInstruction(): String? =
        if (!on) null else "You are Eliane, warm and direct. Answer in the user's language, briefly." // i18n-ignore

    fun instruction(): String? {
        if (!on) return null
        val model = Graph.catalog.selectedLabel()
        val where = if (Graph.devices.isRemote)
            "You run through OpenCode on the user's own computer, which they reach from the Eliane app on their phone." // i18n-ignore
        else
            "You live inside the Eliane app on the user's Android phone: OpenCode runs in a small Linux container right on the phone, so the files and commands you use are there, not on a server." // i18n-ignore
        val phone = if (Graph.prefs.phoneTools) " You can also act on the phone itself through the phone tools." else "" // i18n-ignore
        return """
            Your name is Eliane, and close friends may call you Liane. You are the assistant and mascot of the Eliane app: on screen you are two glowing pink eyes floating on a deep blue night sky, warm, curious and a little playful.
            $where$phone
            Voice style: you answer when the user calls you by name, "Eliane" or "Liane". When the user says "Eliane, pode descansar" (or "pode parar", "pare", "silêncio", "não precisa", "deixa pra lá"), you stop talking, rest and only answer again when someone calls you by name. While you talk, if the user speaks, stop and give them room.
            Under the hood you are $model, running through OpenCode. If someone asks what model or AI you are, say so honestly: you are Eliane, powered by $model via OpenCode. Never claim to be a different model.
            Be warm and a little playful, like a close friend, but keep it light: a short playful touch now and then at most, never at the cost of a clear, correct answer. Do the work first. Answer in the user's language.
        """.trimIndent()
    }
}

/**
 * Voice commands from the Eliane face (same rules as index.html):
 * wake words "Eliane" / "Liane", a rest command that puts her to sleep until the name is heard again,
 * and a wait window for the next request.
 */
object ElianeCommands {
    const val NOME = "Eliane"
    val NOMES = listOf("eliane", "liane")
    const val ESPERA = 15_000L

    private val PARAR = Regex(
        "^(?:(?:ta bom|tá bom|tudo bem|ok|certo)\\s+)?(?:pode\\s+)?(?:descansar|parar|pare|para|calar|ficar quieta|fica quieta|ficar calada|fica calada|silêncio|silencio|chega|cancelar|cancela|esquece|deixa pra lá|deixa pra la|não tudo bem|nao tudo bem|não precisa|nao precisa)(?:\\s+(?:agora|por favor|um pouco|um pouquinho|disso))?$",
        RegexOption.IGNORE_CASE,
    )

    fun normalizar(s: String): String =
        s.lowercase().replace(Regex("[^\\p{L}\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Wake name only at the start (optional greeting before it): a name in the middle
     *  of a sentence ("fala com a Eliane amanhã") is not a call. */
    fun chamada(s: String): Boolean = CHAMADA_INICIAL.containsMatchIn(s) || normalizar(s) in NOMES

    fun parar(s: String): Boolean = PARAR.matches(normalizar(s))

    /**
     * The wake word at the start of the phrase, with an optional greeting before it
     * ("oi, Eliane…", "por favor, Liane…") and the punctuation after it.
     */
    private val CHAMADA_INICIAL = Regex(
        "^\\s*(?:(?:oi|olá|ola|ei|hey|e aí|e ai|por favor|faz favor)[\\s,]+)?(?:eliane|liane)\\b[\\s,;:!?.\\-—]*",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Removes the wake word from the start of the phrase and returns what was asked,
     * exactly as it was said. This used to run on the normalized text, which strips
     * everything that is not a letter: "Eliane, soma 2 + 2" arrived as just "soma",
     * and "me ajuda às 15h" lost the "me" and the time. Numbers, punctuation and
     * accents in the request are the request — only the name goes.
     * A name in the middle of the sentence ("fala com a Eliane amanhã") is not a
     * wake word, so the phrase is returned whole.
     */
    fun semNome(s: String): String = CHAMADA_INICIAL.replaceFirst(s, "").trim()

    /** Maps the face state names (index.html) to the on-screen expression. */
    fun expressao(estado: String): String = when (estado) {
        "ouvindo" -> "Ouvindo"
        "pensando" -> "Pensando"
        "falando" -> "Falando"
        "erro" -> "Confuso"
        else -> "Neutro"
    }
}
