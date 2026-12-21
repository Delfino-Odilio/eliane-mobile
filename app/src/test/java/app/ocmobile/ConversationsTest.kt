package app.ocmobile

import app.ocmobile.data.ConvTurn
import app.ocmobile.data.Conversation
import app.ocmobile.data.Conversations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure conversation logic: independent histories, no mixing, no duplicate retry. */
class ConversationsTest {
    private fun conv(id: String, updated: Long, vararg turns: ConvTurn) =
        Conversation(id, "t-$id", updated, updated, turns.toList())

    @Test fun titleComesFromFirstMessage() {
        assertEquals("Oi Eliane", Conversations.titleFor("  Oi   Eliane "))
        assertEquals("Nova conversa", Conversations.titleFor("   "))
        assertTrue(Conversations.titleFor("a".repeat(100)).endsWith("…"))
    }

    @Test fun appendGoesOnlyToItsOwnConversation() {
        val a = conv("conv-a", 1, ConvTurn("user", "pergunta A"))
        val b = conv("conv-b", 2, ConvTurn("user", "pergunta B"))
        val out = Conversations.appendTurn(listOf(b, a), "conv-a", ConvTurn("assistant", "resposta A", "online"), now = 3)
        assertEquals("conv-a", out.first().id) // newest first
        assertEquals(listOf("pergunta A", "resposta A"), out.first().turns.map { it.content })
        assertEquals(listOf("pergunta B"), out.last().turns.map { it.content })
    }

    @Test fun retryAfterErrorDoesNotDuplicate() {
        val a = conv("conv-a", 1, ConvTurn("user", "oi"))
        val out = Conversations.appendTurn(listOf(a), "conv-a", ConvTurn("user", "oi"), now = 2)
        assertEquals(1, out.first().turns.size)
    }

    @Test fun localSessionIdIsKeptPerConversation() {
        val a = conv("conv-a", 1, ConvTurn("user", "oi"))
        val out = Conversations.appendTurn(listOf(a), "conv-a", ConvTurn("assistant", "olá"), localSessionId = "ses_1", now = 2)
        assertEquals("ses_1", out.first().localSessionId)
        val out2 = Conversations.appendTurn(out, "conv-a", ConvTurn("user", "de novo"), now = 3)
        assertEquals("ses_1", out2.first().localSessionId)
    }

    @Test fun unknownConversationIsUntouched() {
        val a = conv("conv-a", 1, ConvTurn("user", "oi"))
        assertEquals(listOf(a), Conversations.appendTurn(listOf(a), "conv-x", ConvTurn("user", "oi")))
    }

    @Test fun conversationIdsAreRecognised() {
        assertTrue(Conversations.isConversationId(Conversations.newId()))
        assertTrue(!Conversations.isConversationId("ses_123"))
        assertTrue(!Conversations.isConversationId(null))
    }
}
