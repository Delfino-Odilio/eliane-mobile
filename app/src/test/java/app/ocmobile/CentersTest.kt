package app.ocmobile

import app.ocmobile.data.Centers
import app.ocmobile.data.Conversation
import app.ocmobile.data.ConvTurn
import app.ocmobile.data.Conversations
import app.ocmobile.data.Plugins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CentersTest {
    @Test fun parseReminderTomorrowAndRelative() {
        val now = 1_700_000_000_000L
        val a = Centers.parseReminder("me lembre amanhã às 8 de estudar", now)
        assertNotNull(a); assertTrue(a!!.second > now); assertTrue(a.first.contains("estudar"))
        val b = Centers.parseReminder("me lembre daqui a 2 horas de beber água", now)
        assertEquals(now + 2 * 3600_000L, b!!.second)
        assertNull(Centers.parseReminder("qual a capital do Brasil?", now))
        assertEquals("weekly", Centers.repeatOf("todo domingo me lembre de organizar"))
    }

    @Test fun pluginsHonestAboutPreparedConnectors() {
        assertTrue(Plugins.catalog.filter { !it.real }.all { it.needs.isNotBlank() })
        assertTrue(Plugins.catalog.any { it.id == "github" && it.real })
    }

    @Test fun trashFolderRoundTripAndExport() {
        val c = Conversation("conv-x", "Teste", 1, 2, listOf(ConvTurn("user", "oi")), folder = "Estudos", trashed = true)
        val back = Conversations.decode(Conversations.encode(listOf(c))).first()
        assertEquals("Estudos", back.folder); assertTrue(back.trashed)
        assertTrue(Conversations.exportText(listOf(c)).contains("Você: oi"))
    }
}
