package app.ocmobile.data

import org.json.JSONObject

/**
 * Agent loop for the ONLINE brain: the model picks ONE phone action at a time
 * as JSON, the app executes it through [PhoneControl] (same confirmation gate
 * and Parar overlay as every other path), feeds the fresh screen back, and
 * repeats — at most [MAX_STEPS] steps. The local brain does the same loop
 * natively through the phone_* MCP tools instead.
 *
 * Privacy: screen text goes to the online provider, so the first step asks
 * the user on the overlay. Password fields are masked before anything is sent.
 */
object PhoneAgent {
    private const val MAX_STEPS = 12

    private val SYSTEM = """
        Você é a Eliane controlando o celular Android do usuário, um passo por vez.
        Responda SOMENTE com um objeto JSON, sem texto fora dele:
        {"action":"screen|open_app|tap_text|tap_xy|scroll|type|global|screenshot|done","arg":"texto/app/direção","x":0,"y":0,"append":false,"message":"resposta final curta"}
        Regras:
        - open_app: arg = nome do app como na tela inicial.
        - tap_text: arg = texto exato visível do botão/item. Prefira tap_text a tap_xy.
        - scroll: arg = "baixo" ou "cima". type: arg = texto a digitar no campo focado (toque no campo antes).
        - global: arg = "back", "home", "recents" ou "notifications".
        - Depois de cada ação você recebe a tela nova; confira antes do próximo passo.
        - Enviar, apagar, comprar, pagar, banco, senha e permissões pedem confirmação do usuário no aparelho: não tente contornar; se ele cancelar, pare e explique em done.
        - Nunca peça nem digite senha que o usuário não tenha ditado nesta tarefa.
        - Termine com done e message curta em pt-BR dizendo o que foi feito ou o que faltou.
    """.trimIndent()

    suspend fun run(task: String, onDelta: (String) -> Unit = {}): String {
        if (!PhoneControl.confirm(
                "Controlar o celular com o cérebro online?\n\n" +
                    "A Eliane lê a tela e envia os textos visíveis ao provedor online para decidir cada passo " +
                    "(campos de senha vão mascarados). O botão Parar fica na tela e ações sensíveis pedem confirmação."))
            return "Você cancelou o controle com o cérebro online. Nada foi feito."
        PhoneControl.beginSession()
        val history = mutableListOf("user" to "Tarefa: $task\n\n${PhoneControl.screen().take(3_500)}")
        var lastError = ""
        for (step in 1..MAX_STEPS) {
            PhoneControl.checkStopped()
            onDelta("Controlando o celular… passo $step de no máximo $MAX_STEPS. Toque em ■ Parar para interromper.")
            val raw = OpenRouter.chat(history, system = SYSTEM)
            val json = extractJson(raw)
                ?: return "O cérebro online não devolveu uma ação válida e parei por segurança. Tente de novo ou peça um passo de cada vez (ex.: “abre o WhatsApp”)."
            val action = json.optString("action").trim().lowercase()
            val arg = json.optString("arg")
            if (action == "done") {
                PhoneControl.log("agente_online", "concluído em $step passo(s)")
                return json.optString("message").ifBlank { "Pronto." }
            }
            val outcome = runCatching {
                when (action) {
                    "screen" -> "Tela relida."
                    "open_app" -> PhoneControl.openApp(arg)
                    "tap_text" -> PhoneControl.tapText(arg)
                    "tap_xy" -> PhoneControl.tapXY(json.optInt("x"), json.optInt("y"))
                    "scroll" -> PhoneControl.scroll(!arg.contains("cima", true))
                    "type" -> PhoneControl.type(arg, json.optBoolean("append"))
                    "global" -> PhoneControl.global(arg.trim().lowercase())
                    "screenshot" -> PhoneControl.screenshot()
                    else -> error("Ação desconhecida: $action")
                }
            }.getOrElse { e ->
                if ((e.message ?: "").contains("interrompido")) throw e
                lastError = e.message ?: "erro"
                "Não deu: $lastError"
            }
            history.add("assistant" to raw.take(600))
            val screen = runCatching { PhoneControl.screen() }.getOrElse { "Tela indisponível: ${it.message}" }
            history.add("user" to "Resultado do passo $step: $outcome\n\n${screen.take(3_500)}\n\nPróxima ação em JSON (ou done).")
            // Keep the loop context bounded; the newest screens matter most.
            while (history.size > 14) history.removeAt(1)
        }
        PhoneControl.log("agente_online", "limite de passos")
        return "Parei no limite de $MAX_STEPS passos para não ficar mexendo sem fim." +
            if (lastError.isNotBlank()) " Último problema: $lastError" else " Me diga o próximo passo ou peça de novo."
    }

    private fun extractJson(raw: String): JSONObject? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull()
    }
}
