package app.ocmobile

import app.ocmobile.data.ElianeCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wake word: only the name goes — numbers, times and the rest of the phrase stay as said. */
class ElianeCommandsTest {
    @Test fun semNomePreservesNumbersAndText() {
        assertEquals("soma 2 + 2", ElianeCommands.semNome("Eliane, soma 2 + 2"))
        assertEquals("me ajuda às 15h30, por favor", ElianeCommands.semNome("Eliane, me ajuda às 15h30, por favor"))
        assertEquals("quanto é 10% de R$ 250?", ElianeCommands.semNome("Liane quanto é 10% de R$ 250?"))
        assertEquals("liga para o número 86 99463-4380", ElianeCommands.semNome("Oi, Eliane! liga para o número 86 99463-4380"))
        assertEquals("", ElianeCommands.semNome("Eliane"))
        assertEquals("", ElianeCommands.semNome("oi, Liane."))
    }

    @Test fun semNomeKeepsNameMidSentence() {
        assertEquals("fala com a Eliane amanhã às 9h", ElianeCommands.semNome("fala com a Eliane amanhã às 9h"))
    }

    @Test fun chamadaAndParar() {
        assertTrue(ElianeCommands.chamada("Eliane, soma 2 + 2"))
        assertFalse(ElianeCommands.chamada("soma 2 + 2"))
        assertTrue(ElianeCommands.parar("pode descansar"))
        assertFalse(ElianeCommands.parar("descansar 2 horas"))
    }
}
