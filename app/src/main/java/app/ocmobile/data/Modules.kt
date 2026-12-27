package app.ocmobile.data

import app.ocmobile.Graph
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Eliane's two independent direct-action modules. They share NOTHING but the
 * chat/voice entry point:
 *
 *  - [BUS_ID] "Ônibus Teresina": SIU live buses. Own toggle (on by default),
 *    own permissions (location/notifications, asked in context), own alerts,
 *    own log. Never reads the screen, never needs accessibility.
 *  - [SCREEN_ID] "Assistente de tela (Controle do celular)": reads/taps other
 *    apps via accessibility. Own toggle (OFF by default, two opt-ins), own
 *    log. Never uses GPS/SIU, never needs location.
 *
 * Turning one off must not change the other, and neither one is a "brain":
 * routing here only decides which module answers a direct phrase; everything
 * else still goes to the chosen local/online brain, untouched.
 */
object ElianeModules {
    const val BUS_ID = "onibus"
    const val SCREEN_ID = PhoneControl.PLUGIN_ID

    enum class Route { BUS, SCREEN, NONE }

    fun busOn(): Boolean = Plugins.enabled(BUS_ID)
    fun screenOn(): Boolean = Plugins.enabled(SCREEN_ID)

    /**
     * Which module a chat/voice phrase belongs to, regardless of toggles:
     * an explicit screen action ("toca em…", "o que tá na tela?", "rola",
     * "volta", print) is always the screen assistant, even when it mentions a
     * bus ("toca em Ônibus"); a live-bus question is always the bus module,
     * even phrased as opening something ("abre essa parada no mapa" is parsed
     * by BusIntent first). A disabled module still owns its phrase, so the
     * reply can say exactly which module to turn on instead of the phrase
     * silently falling into the other module or the brain.
     */
    fun route(text: String): Route {
        val t = text.trim().lowercase()
        if (t.startsWith("/onibus") || t.startsWith("/ônibus")) return Route.BUS
        if (t.startsWith("/controle") || t.startsWith("/tela")) return Route.SCREEN
        val bus = BusIntent.parse(text)
        val screen = PhoneIntent.parse(text)
        if (screen != null && screen.kind in SCREEN_EXPLICIT) return Route.SCREEN
        if (bus != null) return Route.BUS
        if (screen != null) return Route.SCREEN
        return Route.NONE
    }

    private val SCREEN_EXPLICIT = setOf(
        PhoneIntent.Kind.STATUS, PhoneIntent.Kind.STOP, PhoneIntent.Kind.SCREEN,
        PhoneIntent.Kind.SHOT, PhoneIntent.Kind.TAP, PhoneIntent.Kind.SCROLL_DOWN,
        PhoneIntent.Kind.SCROLL_UP, PhoneIntent.Kind.BACK, PhoneIntent.Kind.HOME,
        PhoneIntent.Kind.RECENTS, PhoneIntent.Kind.TYPE,
    )

    /** Which module an agent (MCP) tool belongs to; null = general phone tool. */
    fun toolModule(toolName: String): Route? = when {
        toolName.startsWith("bus_") || toolName == "buses_nearby" -> Route.BUS
        toolName.startsWith("phone_") -> Route.SCREEN
        else -> null
    }

    /**
     * A module's tools exist for the agent only while that module is on:
     * bus off hides bus_* (screen tools stay), screen off hides phone_*
     * (bus tools stay). General tools follow only their own off-list.
     */
    fun toolAllowed(toolName: String, busOn: Boolean, screenOn: Boolean, off: Set<String>): Boolean {
        if (toolName in off) return false
        return when (toolModule(toolName)) {
            Route.BUS -> busOn
            Route.SCREEN -> screenOn
            else -> true
        }
    }

    fun statusText(): String =
        "Módulos independentes da Eliane:\n" +
            "• Ônibus Teresina (SIU): ${if (busOn()) "ligado" else "desligado"} — /onibus ligar|desligar|status; " +
            "pergunte “qual ônibus tá perto de mim?”\n" +
            "• Assistente de tela (Controle do celular): ${if (screenOn()) "ligado" else "desligado"} — " +
            "/controle ligar|desligar|parar; peça “o que tá na tela?” ou “abre o WhatsApp”\n" +
            "Desligar um não afeta o outro."
}

/**
 * Bus module's own log: time + action kind + result only — never coordinates,
 * never screen text. Separate from the screen assistant's log by construction
 * (different pref, different writer).
 */
object BusModuleLog {
    fun log(action: String, result: String) {
        runCatching {
            val stamp = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(Date())
            val lines = (Graph.prefs.busLog.lines().filter { it.isNotBlank() } +
                "$stamp · $action · ${result.take(60)}").takeLast(40)
            Graph.prefs.busLog = lines.joinToString("\n")
        }
    }

    fun lines(): List<String> = Graph.prefs.busLog.lines().filter { it.isNotBlank() }.reversed()
}
