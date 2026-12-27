package app.ocmobile

import app.ocmobile.data.PhoneControl
import app.ocmobile.data.PhoneIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneControlTest {
    @Test fun oneStepNatural() {
        assertEquals(PhoneIntent.Kind.OPEN, PhoneIntent.parse("abre o WhatsApp")?.kind)
        assertEquals("WhatsApp", PhoneIntent.parse("abre o WhatsApp")?.arg)
        assertEquals(PhoneIntent.Kind.TAP, PhoneIntent.parse("toca em Pesquisar")?.kind)
        assertEquals(PhoneIntent.Kind.SCROLL_DOWN, PhoneIntent.parse("rola pra baixo")?.kind)
        assertEquals(PhoneIntent.Kind.SCREEN, PhoneIntent.parse("o que tá na tela?")?.kind)
        assertEquals(PhoneIntent.Kind.SHOT, PhoneIntent.parse("tira um print")?.kind)
        assertEquals(PhoneIntent.Kind.BACK, PhoneIntent.parse("volta")?.kind)
        assertEquals(PhoneIntent.Kind.TYPE, PhoneIntent.parse("digita oi, tudo bem?")?.kind)
        assertEquals(PhoneIntent.Kind.STOP, PhoneIntent.parse("para de controlar")?.kind)
    }

    @Test fun multiStepTask() {
        assertEquals(PhoneIntent.Kind.TASK,
            PhoneIntent.parse("abre o WhatsApp e procura a Maria")?.kind)
        assertEquals(PhoneIntent.Kind.TASK,
            PhoneIntent.parse("procura a Maria no WhatsApp")?.kind)
    }

    @Test fun normalChatNotStolen() {
        assertNull(PhoneIntent.parse("toca uma música pra mim"))
        assertNull(PhoneIntent.parse("escreve um poema sobre o mar"))
        assertNull(PhoneIntent.parse("qual ônibus tá perto de mim?"))
        assertNull(PhoneIntent.parse("me conta uma história"))
        assertNull(PhoneIntent.parse("/ajuda"))
    }

    @Test fun sensitiveGate() {
        assertNotNull(PhoneControl.sensitiveReason("Enviar", "com.whatsapp"))
        assertNotNull(PhoneControl.sensitiveReason("Excluir conversa", "com.whatsapp"))
        assertNotNull(PhoneControl.sensitiveReason("Pagar com Pix", "com.exemplo"))
        assertNotNull(PhoneControl.sensitiveReason("Permitir", "com.android.settings"))
        assertNotNull(PhoneControl.sensitiveReason("Entrar", "com.nubank.app"))
        assertNull(PhoneControl.sensitiveReason("Pesquisar", "com.whatsapp"))
        assertNull(PhoneControl.sensitiveReason("Maria", "com.whatsapp"))
    }
}
