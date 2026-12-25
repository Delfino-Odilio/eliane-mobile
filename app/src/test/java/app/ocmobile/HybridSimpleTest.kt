package app.ocmobile

import app.ocmobile.data.Hybrid
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridSimpleTest {
    @Test fun conversationalStaysLight() {
        assertTrue(Hybrid.isSimple("oi"))
        assertTrue(Hybrid.isSimple("certo"))
        assertTrue(Hybrid.isSimple("obrigado"))
        assertFalse(Hybrid.isSimple("qual meu nome?"))
    }

    @Test fun taskWordsKeepFullAgent() {
        // Regression: TASKY once had a double-escaped word boundary and never matched,
        // so these took the light no-tools path and could not do the task.
        assertFalse(Hybrid.isSimple("resume isso pra mim"))
        assertFalse(Hybrid.isSimple("traduz essa frase"))
        assertFalse(Hybrid.isSimple("pesquisa o preço"))
        assertFalse(Hybrid.isSimple("corrige esse código"))
    }
}
