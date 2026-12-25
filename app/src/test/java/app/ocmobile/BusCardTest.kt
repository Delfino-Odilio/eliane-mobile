package app.ocmobile

import app.ocmobile.data.BusCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BusCardTest {
    private fun sample() = BusCard.Data(
        updatedAt = 1_700_000_000_000L,
        queriedAt = "13:17",
        locationLabel = "Parada mais perto: Fripisa (120 m)",
        user = BusCard.Point(-5.0877, -42.8100, "Você está aqui"),
        stop = BusCard.Point(-5.0880, -42.8105, "Fripisa"),
        vehicles = listOf(BusCard.Point(-5.0890, -42.8120, "0202")),
        refreshText = "qual ônibus vai para santa maria?",
        rows = listOf(
            BusCard.Row(
                line = "0202", destination = "Centro", scheduled = "13:20", real = "ao vivo",
                status = "Vindo", location = "A 1,8 km de você", notes = "em 3 minutos · indo para o centro",
                stopCode = 2286L, stopName = "Fripisa", direction = "indo para o centro",
                vehicleId = "1234", vehicleLat = -5.0890, vehicleLng = -42.8120,
                stopLat = -5.0880, stopLng = -42.8105,
            ),
        ),
    )

    @Test fun embedParseRoundTrip() {
        val content = BusCard.embed("Ônibus perto de você agora:\n• 0202 — em 3 minutos", sample())
        val parsed = BusCard.parse(content)
        assertEquals("Ônibus perto de você agora:\n• 0202 — em 3 minutos", parsed.text)
        assertEquals("0202", parsed.card?.rows?.first()?.line)
        assertEquals("Vindo", parsed.card?.rows?.first()?.status)
        assertEquals(2286L, parsed.card?.rows?.first()?.stopCode)
        assertEquals("indo para o centro", parsed.card?.rows?.first()?.direction)
        assertEquals(-5.0890, parsed.card?.rows?.first()?.vehicleLat ?: 0.0, 0.0001)
        assertEquals(-5.0877, parsed.card?.user?.lat ?: 0.0, 0.0001)
        assertEquals("qual ônibus vai para santa maria?", parsed.card?.refreshText)
    }

    @Test fun stripRemovesPayloadForHistoryAndShare() {
        val content = BusCard.embed("Texto organizado", sample())
        assertEquals("Texto organizado", BusCard.strip(content))
        assertTrue(!BusCard.strip(content).contains("eliane-bus-card"))
    }

    @Test fun malformedPayloadFallsBackToText() {
        val parsed = BusCard.parse("Texto organizado\n\n<!--eliane-bus-card:v1:%%%-->")
        assertEquals("Texto organizado", parsed.text)
        assertNull(parsed.card)
        assertEquals("Sem cartão", BusCard.parse("Sem cartão").text)
        assertNull(BusCard.parse("Sem cartão").card)
    }
}
