package app.ocmobile

import app.ocmobile.data.BusIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusIntentTest {
    @Test fun nearbyNatural() {
        assertEquals(BusIntent.Kind.NEARBY, BusIntent.parse("qual ônibus tá perto de mim?")?.kind)
        assertEquals(BusIntent.Kind.NEARBY, BusIntent.parse("quais ônibus tem aqui perto?")?.kind)
        assertEquals(BusIntent.Kind.NEARBY, BusIntent.parse("próximos ônibus")?.kind)
    }

    @Test fun lineNatural() {
        val a = BusIntent.parse("ônibus 202 tá onde?")
        assertEquals(BusIntent.Kind.LINE, a?.kind)
        assertEquals("202", a?.line)
        assertEquals("0202", BusIntent.parse("quando passa a linha 0202?")?.line)
    }

    @Test fun lineAtPlaceNatural() {
        val a = BusIntent.parse("o 104 estive na avenida poty Velho passando pelo comércio sao braz")
        assertEquals(BusIntent.Kind.LINE, a?.kind)
        assertEquals("104", a?.line)
        assertEquals(BusIntent.Kind.LINE, BusIntent.parse("104 passando pelo comércio São Braz")?.kind)
        assertEquals(BusIntent.Kind.LINE, BusIntent.parse("o 204 está perto da Fripisa?")?.kind)
        assertEquals(BusIntent.Kind.STOP, BusIntent.parse("ônibus passando na avenida Poty Velho")?.kind)
    }

    @Test fun destinationNatural() {
        val a = BusIntent.parse("qual ônibus perto de mim vai para o INSS da zona leste?")
        assertEquals(BusIntent.Kind.DESTINATION, a?.kind)
        assertEquals("inss da zona leste", a?.destination)
        assertEquals("santa maria", BusIntent.parse("qual ônibus pego para Santa Maria?")?.destination)
        assertEquals("centro", BusIntent.parse("quais ônibus perto de mim vão para o Centro?")?.destination)
    }

    @Test fun stopNatural() {
        val a = BusIntent.parse("próximos ônibus na parada da Fripisa")
        assertEquals(BusIntent.Kind.STOP, a?.kind)
        assertEquals("fripisa", a?.stopQuery)
        assertEquals("inss", BusIntent.parse("qual parada fica em frente ao INSS?")?.stopQuery)
    }

    @Test fun alertNatural() {
        val a = BusIntent.parse("me avisa quando o ônibus 202 estiver perto da parada do Fripisa")
        assertEquals(BusIntent.Kind.ALERT, a?.kind)
        assertEquals("202", a?.line)
        assertEquals("fripisa", a?.stopQuery)
        assertEquals(5, BusIntent.parse("me avise com 5 minutos quando o 0202 passar perto da parada do Fripisa")?.thresholdMin)
        assertEquals(BusIntent.Kind.ALERTS, BusIntent.parse("minhas paradas favoritas")?.kind)
    }

    @Test fun improvementsNatural() {
        assertEquals(BusIntent.Kind.REFRESH, BusIntent.parse("atualiza a previsão do ônibus")?.kind)
        assertEquals(BusIntent.Kind.SHARE, BusIntent.parse("compartilha essa previsão de ônibus")?.kind)
        val map = BusIntent.parse("abre no mapa a parada do Fripisa")
        assertEquals(BusIntent.Kind.MAP, map?.kind)
        assertEquals("fripisa", map?.stopQuery)
        assertEquals(BusIntent.Kind.MAP, BusIntent.parse("mostra essa parada no mapa")?.kind)
        val fav = BusIntent.parse("favorita a parada do Fripisa")
        assertEquals(BusIntent.Kind.FAVORITE, fav?.kind)
        assertEquals("fripisa", fav?.stopQuery)
        assertEquals(BusIntent.Kind.FAVORITE, BusIntent.parse("salva essa parada nos favoritos")?.kind)
        assertEquals(BusIntent.Kind.ALERTS, BusIntent.parse("minhas paradas favoritas")?.kind)
    }

    @Test fun normalPhrasesAreNotStolen() {
        assertNull(BusIntent.parse("me conta a história do ônibus em Teresina"))
        assertNull(BusIntent.parse("comprei uma passagem de ônibus para amanhã"))
        assertNull(BusIntent.parse("o ônibus escolar passou mais cedo hoje"))
        assertNull(BusIntent.parse("me avisa quando chegar em casa de ônibus"))
        assertNull(BusIntent.parse("qual modelo de celular você recomenda?"))
        assertNull(BusIntent.parse("troca para a IA local"))
        assertNull(BusIntent.parse("atualiza o aplicativo"))
        assertNull(BusIntent.parse("salva esse arquivo nos favoritos"))
        assertNull(BusIntent.parse("compartilha essa foto"))
        assertNull(BusIntent.parse("o 104 é o número da minha casa"))
        assertNull(BusIntent.parse("passei pela avenida Poty Velho hoje"))
        assertNull(BusIntent.parse("o código 123 está errado"))
        assertNull(BusIntent.parse("minha senha 1234 está certa?"))
        assertNull(BusIntent.parse("2024 na escola foi difícil"))
        assertNull(BusIntent.parse("tenho 202 reais na conta"))
        assertNull(BusIntent.parse("salva essa linha de código"))
    }
}
