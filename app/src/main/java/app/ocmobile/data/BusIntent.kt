package app.ocmobile.data

import java.text.Normalizer

/**
 * Natural-language bus intent for Teresina (SIU), parsed before either brain.
 *
 * Deliberately conservative: a phrase is only taken from the chosen brain when it clearly asks
 * for live bus information or a bus alert. Talking *about* buses ("história do ônibus",
 * "comprei uma passagem de ônibus") stays a normal question for local/online.
 */
object BusIntent {
    enum class Kind { NEARBY, LINE, DESTINATION, STOP, ALERT, ALERTS, REFRESH, FAVORITE, MAP, SHARE }

    data class Intent(
        val kind: Kind,
        val line: String? = null,
        val destination: String? = null,
        val stopQuery: String? = null,
        val thresholdMin: Int = 8,
    )

    private fun norm(s: String): String = Normalizer.normalize(s.lowercase().trim(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[¿?¡!.,;:]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun cleanPlace(s: String?): String? {
        var v = s?.trim().orEmpty()
        v = v.replace(Regex("^(o|a|os|as|um|uma)\\s+"), "")
        v = v.replace(Regex("\\s+(por favor|agora|hoje|ai|aí)$"), "")
        v = v.replace(Regex("\\s+de onibus$"), "")
        v = v.replace(Regex("\\s+(no mapa|nos favoritos|nas favoritas|na lista de favoritos)$"), "")
        if (v in setOf("no mapa", "nos favoritos", "nas favoritas", "essa", "esse", "esta", "este")) v = ""
        v = v.replace(Regex("\\s+(qual|quais|que)\\s+(onibus|linha).*$"), "")
        v = v.trim()
        return v.takeIf { it.length >= 2 && it !in setOf("mim", "aqui", "perto", "parada", "ponto", "onibus", "linha") }
    }

    private fun lineOf(t: String): String? {
        // "linha 202", "ônibus 0202", "202 tá onde", "quando passa o 202"
        val patterns = listOf(
            Regex("\\b(?:linha|onibus|bus)\\s+(?:numero\\s+)?(0?\\d{3,4})\\b"),
            // Bare number needs a strong bus cue: "202 tá onde", "104 esteve na avenida…".
            // "o código 123 está errado" / "tenho 202 reais na conta" stay with the brain.
            Regex("\\b(0?\\d{3,4})\\s+(?:ta onde|esta onde|onde ta|onde esta|demora|perto de mim|perto daqui)\\b"),
            Regex("\\b(0?\\d{3,4})\\s+(?:estive|esteve|estava|passou|passando|chegando)\\s+(?:na|no|em|perto\\s+d[aoe]|pel[ao])\\b"),
            Regex("^(?:o|a)\\s+(0?\\d{3,4})\\s+(?:na|no|em)\\s+(?:avenida|av|rua|praca|comercio|bairro|terminal|shopping|parada)\\b"),
            Regex("\\b(?:passa|chega|vem)\\s+(?:o\\s+)?(?:onibus\\s+|linha\\s+)?(0?\\d{3,4})\\b"),
        )
        for (p in patterns) p.find(t)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun stopOf(t: String): String? {
        val patterns = listOf(
            Regex("\\bparada\\s+(?:mais\\s+perto\\s+)?(?:da|do|de|em frente a|em frente ao|perto da|perto do|perto de)\\s+(.+)$"),
            Regex("\\bponto\\s+(?:da|do|de|em frente a|em frente ao|perto da|perto do|perto de)\\s+(.+)$"),
            Regex("\\b(?:na|no|em)\\s+parada\\s+(?:da|do|de)\\s+(.+)$"),
            Regex("\\bparada\\s+(?:fica\\s+)?(?:em frente a|em frente ao|perto da|perto do|perto de)\\s+(.+)$"),
            Regex("\\bparada\\s+(.+)$"),
        )
        for (p in patterns) {
            val v = cleanPlace(p.find(t)?.groupValues?.getOrNull(1))
            if (v != null && v !in setOf("mais perto", "mais perto de mim", "perto de mim", "perto daqui")) return v
        }
        return null
    }

    /** Place named with a line: "o 104 esteve na avenida Poty Velho, passando pelo comércio São Braz". */
    private fun placeOf(t: String): String? {
        val patterns = listOf(
            Regex("\\bpassando\\s+(?:pel[ao]|por)\\s+(.+)$"),
            Regex("\\b(?:estive|esteve|estava|esta|ta|passou|passando|chegando)\\s+(?:na|no|em|perto\\s+d[aoe])\\s+(.+)$"),
            Regex("\\b0?\\d{3,4}\\s+(?:na|no|em|perto\\s+d[aoe])\\s+(.+)$"),
            Regex("\\b(?:avenida|av|rua|praca|comercio|bairro|terminal|shopping|hospital|escola|mercado)\\s+(.+)$"),
        )
        for (p in patterns) {
            val raw = p.find(t)?.groupValues?.getOrNull(1) ?: continue
            // Keep the whole reference ("avenida poty velho passando pelo comercio sao braz")
            // only when it came from the location verb; a bare street word is the place itself.
            val v = cleanPlace(raw.replace(Regex("\\s+passando\\s+pel[ao]\\s+"), " perto de "))
            if (v != null && v !in setOf("centro", "bairro", "cidade")) return v
        }
        return null
    }

    private fun destinationOf(t: String): String? {
        val patterns = listOf(
            Regex("\\b(?:vai|vao|indo|passa|passam|leva|levam)\\s+(?:para|pra|pro|ao|a)\\s+(.+)$"),
            Regex("\\b(?:qual|quais|que)\\s+(?:onibus|linha)\\s+(?:eu\\s+)?(?:pego|pegar|tomo|tomar)\\s+(?:para|pra|pro|ao|a)\\s+(.+)$"),
            Regex("\\b(?:como|qual onibus|que onibus)\\s+(?:eu\\s+)?(?:vou|chego|ir)\\s+(?:de onibus\\s+)?(?:para|pra|pro|ao|a)\\s+(.+)$"),
            Regex("\\b(?:preciso|quero|vou)\\s+(?:ir\\s+)?(?:de onibus\\s+)?(?:para|pra|pro|ao|a)\\s+(.+)$"),
            Regex("\\bonibus\\s+(?:para|pra|pro|ao|a)\\s+(.+)$"),
            Regex("\\bpara\\s+(?:o|a)\\s+(.+)$"),
        )
        for (p in patterns) cleanPlace(p.find(t)?.groupValues?.getOrNull(1))?.let { return it }
        return null
    }

    fun parse(raw: String): Intent? {
        val t = norm(raw)
        if (t.isBlank() || t.startsWith("/")) return null
        val hasBus = Regex("\\b(onibus|linha|parada|ponto de onibus)\\b").containsMatchIn(t)
        val line = lineOf(t)
        val threshold = Regex("\\b(?:com|a|faltando|em)\\s+(\\d{1,2})\\s+minutos?\\b")
            .find(t)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 60) ?: 8

        // "atualiza a previsão", "atualiza os ônibus" — re-run the last bus question live.
        if (Regex("\\b(atualiza|atualizar|atualizou|recarrega|recarregar)\\b").containsMatchIn(t) &&
            Regex("\\b(onibus|previsao|previsoes|parada|linha)\\b").containsMatchIn(t)
        ) return Intent(Kind.REFRESH, line = line, stopQuery = stopOf(t))

        // "compartilha essa previsão de ônibus" — share the last bus answer.
        if (Regex("\\b(compartilha|compartilhar|compartilhe|manda pra|envia pra)\\b").containsMatchIn(t) &&
            Regex("\\b(onibus|previsao|parada)\\b").containsMatchIn(t)
        ) return Intent(Kind.SHARE)

        // "abre no mapa a parada do Fripisa", "mostra essa parada no mapa"
        if (Regex("\\b(mapa|maps)\\b").containsMatchIn(t) &&
            Regex("\\b(abre|abrir|mostra|mostrar|ver|ve)\\b").containsMatchIn(t) &&
            (Regex("\\b(parada|ponto|onibus)\\b").containsMatchIn(t) || stopOf(t) != null)
        ) return Intent(Kind.MAP, line = line, stopQuery = stopOf(t))

        // "favorita a parada do Fripisa", "salva essa parada nos favoritos", "favoritar linha 202"
        if (!Regex("\\b(minhas|meus|lista|listar|quais sao)\\b").containsMatchIn(t) &&
            Regex("\\b(favorita|favoritar|favorito|favoritos|salva|salvar|guarda|guardar)\\b").containsMatchIn(t) &&
            (Regex("\\b(parada|ponto|onibus)\\b").containsMatchIn(t) || line != null)
        ) return Intent(Kind.FAVORITE, line = line, stopQuery = stopOf(t), thresholdMin = threshold)

        // Saved favourites / alerts list.
        if (Regex("\\b(minhas|meus|lista|listar|quais sao)\\b.*\\b(paradas favoritas|alertas de onibus|alertas do onibus)\\b").containsMatchIn(t) ||
            t in setOf("paradas favoritas", "alertas de onibus", "meus alertas de onibus")
        ) return Intent(Kind.ALERTS)

        // "me avisa quando o ônibus 202 estiver perto da parada do Fripisa"
        val wantsAlert = Regex("\\b(me avisa|me avise|avisa|avise|notifica|notifique|me alerta|alerta quando)\\b").containsMatchIn(t)
        if (wantsAlert && (line != null || Regex("\\b(parada|ponto)\\b").containsMatchIn(t) || Regex("\\bonibus\\b.*\\b(perto|chegando|passando|chegar)\\b").containsMatchIn(t))) {
            return Intent(Kind.ALERT, line = line, stopQuery = stopOf(t), thresholdMin = threshold)
        }

        if (!hasBus && line == null) return null

        // Destination wins over nearby: "quais ônibus perto de mim vão para o Centro?"
        val destination = destinationOf(t)
        val destinationCue = Regex(
            "\\b(qual|quais|que onibus|pego|pegar|como vou|como chego|preciso|quero|perto de mim|perto daqui|passa aqui|passam aqui)\\b"
        ).containsMatchIn(t) || Regex("^onibus\\s+(para|pra|pro)\\b").containsMatchIn(t)
        if (destination != null && destinationCue && destination !in setOf("centro da cidade de onibus")) {
            return Intent(Kind.DESTINATION, line = line, destination = destination)
        }

        // A named line asked about directly: "ônibus 202 tá onde?", "quando passa a linha 0202?"
        val place = placeOf(t)
        val lineCue = Regex("\\b(ta onde|esta onde|onde esta|onde ta|quando passa|quando chega|que horas passa|perto de mim|perto daqui|proximo|proxima|chegando|passando|passou|estive|esteve|estava|esta|ta)\\b")
            .containsMatchIn(t)
        if (line != null && (lineCue || place != null || Regex("^(linha|onibus)\\s+0?\\d{3,4}$").containsMatchIn(t))) {
            return Intent(Kind.LINE, line = line, stopQuery = stopOf(t) ?: place)
        }
        // No line named, but a bus at a named place: "ônibus passando na avenida Poty Velho".
        if (hasBus && place != null &&
            Regex("\\b(passando|passou|chegando|perto|onde|qual|quais|cade)\\b").containsMatchIn(t)
        ) return Intent(Kind.STOP, stopQuery = place)

        // Named stop / landmark: "próximos ônibus na parada da Fripisa", "qual parada fica perto do INSS?"
        val stop = stopOf(t)
        val stopCue = Regex("\\b(parada|ponto)\\b").containsMatchIn(t) &&
            Regex("\\b(proximos|proximas|qual|onde|perto|chegando|passa|passam|tem|fica|em frente)\\b").containsMatchIn(t)
        if (stop != null && stopCue && !stop.startsWith("onibus")) return Intent(Kind.STOP, line = line, stopQuery = stop)

        // Nearby: "qual ônibus tá perto de mim?", "quais ônibus tem aqui?", "parada mais perto"
        val nearby = Regex(
            "\\b(perto de mim|perto daqui|perto da gente|aqui perto|mais perto|proximo de mim|proxima de mim|ta perto|esta perto|tem aqui|passa aqui|passam aqui|chegando aqui)\\b"
        ).containsMatchIn(t) || Regex("\\b(qual|quais)\\s+onibus\\b.*\\b(aqui|perto)\\b").containsMatchIn(t)
        if (nearby && hasBus) return Intent(Kind.NEARBY, line = line)

        // "próximos ônibus" with no place named means here.
        if (Regex("\\b(proximos|proximas)\\s+onibus\\b").containsMatchIn(t)) {
            return Intent(Kind.NEARBY, line = line, stopQuery = stop)
        }
        return null
    }
}
