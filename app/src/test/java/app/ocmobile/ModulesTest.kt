package app.ocmobile

import app.ocmobile.data.ElianeModules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ônibus and Assistente de tela are independent modules: routing and tools. */
class ModulesTest {
    private val bus = ElianeModules.Route.BUS
    private val screen = ElianeModules.Route.SCREEN
    private val none = ElianeModules.Route.NONE

    @Test fun busPhrasesGoToBusModule() {
        assertEquals(bus, ElianeModules.route("qual ônibus tá perto de mim?"))
        assertEquals(bus, ElianeModules.route("ônibus 202 tá onde?"))
        assertEquals(bus, ElianeModules.route("próximos ônibus na parada da Fripisa"))
        assertEquals(bus, ElianeModules.route("me avisa quando o ônibus 202 estiver perto da parada do Fripisa"))
        assertEquals(bus, ElianeModules.route("atualiza a previsão do ônibus"))
        assertEquals(bus, ElianeModules.route("abre no mapa a parada do Fripisa"))
        assertEquals(bus, ElianeModules.route("/onibus status"))
        assertEquals(bus, ElianeModules.route("/onibus desligar"))
    }

    @Test fun screenPhrasesGoToScreenModule() {
        assertEquals(screen, ElianeModules.route("o que tá na tela?"))
        assertEquals(screen, ElianeModules.route("abre o WhatsApp"))
        assertEquals(screen, ElianeModules.route("toca em Pesquisar"))
        assertEquals(screen, ElianeModules.route("rola pra baixo"))
        assertEquals(screen, ElianeModules.route("volta"))
        assertEquals(screen, ElianeModules.route("tira um print"))
        assertEquals(screen, ElianeModules.route("/controle ligar"))
        assertEquals(screen, ElianeModules.route("/tela status"))
    }

    @Test fun explicitScreenActionWinsEvenMentioningBus() {
        // Tapping/reading a screen element named "Ônibus" is screen work,
        // never a SIU query; the bus module must not steal it.
        assertEquals(screen, ElianeModules.route("toca em Ônibus"))
        assertEquals(screen, ElianeModules.route("o que tá na tela"))
        assertEquals(screen, ElianeModules.route("digita ônibus"))
    }

    @Test fun normalChatGoesToBrain() {
        assertEquals(none, ElianeModules.route("me conta a história do ônibus em Teresina"))
        assertEquals(none, ElianeModules.route("o código 123 está errado"))
        assertEquals(none, ElianeModules.route("qual meu nome?"))
        assertEquals(none, ElianeModules.route("oi"))
    }

    @Test fun toolsFollowOnlyTheirOwnModule() {
        val off = emptySet<String>()
        // Bus off: bus tools gone, screen tools untouched.
        assertFalse(ElianeModules.toolAllowed("buses_nearby", busOn = false, screenOn = true, off))
        assertFalse(ElianeModules.toolAllowed("bus_alert_add", busOn = false, screenOn = true, off))
        assertTrue(ElianeModules.toolAllowed("phone_screen", busOn = false, screenOn = true, off))
        assertTrue(ElianeModules.toolAllowed("phone_tap_text", busOn = false, screenOn = true, off))
        // Screen off: phone tools gone, bus tools untouched.
        assertFalse(ElianeModules.toolAllowed("phone_screen", busOn = true, screenOn = false, off))
        assertTrue(ElianeModules.toolAllowed("buses_nearby", busOn = true, screenOn = false, off))
        assertTrue(ElianeModules.toolAllowed("bus_line", busOn = true, screenOn = false, off))
        // General tools follow neither module, only their own off-list.
        assertTrue(ElianeModules.toolAllowed("location", busOn = false, screenOn = false, off))
        assertFalse(ElianeModules.toolAllowed("location", busOn = true, screenOn = true, setOf("location")))
        assertFalse(ElianeModules.toolAllowed("bus_line", busOn = true, screenOn = true, setOf("bus_line")))
    }
}
