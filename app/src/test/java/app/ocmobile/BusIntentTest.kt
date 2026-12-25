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

    @Test fun normalPhrasesAreNotStolen() {
        assertNull(BusIntent.parse("me conta a história do ônibus em Teresina"))
        assertNull(BusIntent.parse("comprei uma passagem de ônibus para amanhã"))
        assertNull(BusIntent.parse("o ônibus escolar passou mais cedo hoje"))
        assertNull(BusIntent.parse("me avisa quando chegar em casa de ônibus"))
        assertNull(BusIntent.parse("qual modelo de celular você recomenda?"))
        assertNull(BusIntent.parse("troca para a IA local"))
    }
}
