package app.ocmobile

import app.ocmobile.data.SiuBus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SiuBusTest {
    @Test fun haversineZeroAndKnownDistance() {
        assertEquals(0.0, SiuBus.haversine(-5.0907, -42.8105, -5.0907, -42.8105), 0.001)
        // ~1.11 km for 0.01 degree of latitude
        val d = SiuBus.haversine(-5.0907, -42.8105, -5.0807, -42.8105)
        assertTrue(d in 1000.0..1200.0)
    }
}
