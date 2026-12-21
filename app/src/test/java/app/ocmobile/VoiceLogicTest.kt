package app.ocmobile

import app.ocmobile.data.ElevenLabs
import app.ocmobile.data.OpenRouter
import app.ocmobile.data.ElianeCommands
import app.ocmobile.data.Speech
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure voice logic: speakable text, chunking without silent truncation, partial
 *  ElevenLabs remainder, watchdog estimate, wake/stop commands. */
class VoiceLogicTest {
    @Test fun speakableStripsCodeUrlsMarkdown() {
        val out = Speech.speakable("Veja **isso**:\n```kotlin\nval x = 1\n```\n[site](https://exemplo.com/a) e https://exemplo.com/b fim")
        assertTrue(out.contains("Veja isso"))
        assertTrue(out.contains("código omitido"))
        assertFalse(out.contains("val x"))
        assertFalse(out.contains("https://"))
        assertTrue(out.contains("site"))
    }

    @Test fun longReplyIsChunkedWholeNotTruncated() {
        val text = (1..200).joinToString(" ") { "Frase número $it da resposta longa." }
        val parts = Speech.chunks(Speech.speakable(text))
        assertTrue(parts.size > 7) // beyond the old silent 2500-char cut
        assertTrue(parts.joinToString(" ").contains("Frase número 200"))
        assertTrue(parts.all { it.length <= 350 })
    }

    @Test fun remainingPartsAfterPartialElevenLabs() {
        val parts = listOf("um", "dois", "três", "quatro")
        assertEquals(parts, ElevenLabs.remainingParts(parts, 0))
        assertEquals(listOf("três", "quatro"), ElevenLabs.remainingParts(parts, 2))
        assertEquals(emptyList<String>(), ElevenLabs.remainingParts(parts, 4))
        assertEquals(emptyList<String>(), ElevenLabs.remainingParts(parts, 99))
    }

    @Test fun watchdogEstimateGrowsWithText() {
        assertTrue(Speech.ttsWatchdogMs(0) >= 10_000)
        assertTrue(Speech.ttsWatchdogMs(1000) > Speech.ttsWatchdogMs(100))
    }

    @Test fun rememberedRecognizerGoesFirst() {
        val items = listOf("google", "samsung", "ondevice")
        assertEquals(listOf("samsung", "google", "ondevice"),
            Speech.rememberedFirst(items, { it }, "samsung"))
        assertEquals(items, Speech.rememberedFirst(items, { it }, ""))
        assertEquals(items, Speech.rememberedFirst(items, { it }, "desconhecido"))
    }

    @Test fun watchdogDetectsDeadRecognizerFastButSparesSpeech() {
        assertTrue(Speech.recWatchdogMs(false) <= 8_000)
        assertTrue(Speech.recWatchdogMs(true) > Speech.recWatchdogMs(false))
    }

    @Test fun firstStableChunkOnlyWhenItCannotGrow() {
        assertEquals(null, Speech.firstStableChunk("Resposta curta."))
        val long = (1..60).joinToString(" ") { "Frase número $it da resposta." }
        val first = Speech.firstStableChunk(long)
        assertTrue(first != null && first.length <= 350)
        // same first chunk the final reply will speak: prefetch cannot miss on growth
        assertEquals(Speech.chunks(Speech.speakable(long)).first(), first)
    }

    @Test fun trimHistoryKeepsNewestWithinBudget() {
        val history = (1..40).map { "user" to "mensagem $it " + "x".repeat(500) }
        val kept = OpenRouter.trimHistory(history, maxChars = 2_000, maxMessages = 24)
        assertTrue(kept.size < history.size)
        assertEquals(history.last(), kept.last())
        assertTrue(kept.sumOf { it.second.length } <= 2_000 + history.last().second.length)
        // the new question always goes, however long
        val huge = listOf("user" to "oi", "user" to "y".repeat(50_000))
        assertEquals(listOf(huge.last()), OpenRouter.trimHistory(huge, maxChars = 100))
    }

    @Test fun timingLabelFormatsStages() {
        val label = Speech.timingLabel(450, 2_300, -1, 900)
        assertTrue(label.contains("conectar 450ms"))
        assertTrue(label.contains("ouvir 2.3s"))
        assertTrue(label.contains("IA —"))
        assertTrue(label.contains("voz 900ms"))
    }

    @Test fun wakeNameOnlyAtStartAndStopWithName() {
        assertTrue(ElianeCommands.chamada("Eliane, soma 2 + 2"))
        assertTrue(ElianeCommands.chamada("oi Liane"))
        assertTrue(ElianeCommands.chamada("Eliane"))
        assertFalse(ElianeCommands.chamada("fala com a Eliane amanhã"))
        assertTrue(ElianeCommands.parar(ElianeCommands.semNome("Eliane, pode descansar")))
        assertTrue(ElianeCommands.parar(ElianeCommands.semNome("Liane, para")))
    }
}
