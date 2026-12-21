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

    @Test fun sameSessionMergesIntoOneConversationWithoutLosingTurns() {
        val a = Conversation("conv-a", "Oi", 1, 2, listOf(ConvTurn("user", "oi")), "ses_1")
        val b = Conversation("conv-b", "Oi de novo", 3, 4, listOf(ConvTurn("user", "oi"), ConvTurn("assistant", "olá")), "ses_1")
        val out = Conversations.dedupe(listOf(b, a))
        assertEquals(1, out.size)
        assertEquals("conv-a", out.first().id)
        assertEquals(listOf("oi", "olá"), out.first().turns.map { it.content })
        assertEquals(setOf("ses_1"), Conversations.linkedSessionIds(out))
    }

    @Test fun unlinkedAndDifferentSessionsAreNeverMerged() {
        val a = conv("conv-a", 1, ConvTurn("user", "oi"))
        val b = conv("conv-b", 2, ConvTurn("user", "oi"))
        val c = Conversation("conv-c", "t", 3, 3, listOf(ConvTurn("user", "oi")), "ses_9")
        assertEquals(3, Conversations.dedupe(listOf(a, b, c)).size)
        assertEquals(setOf("ses_9"), Conversations.linkedSessionIds(listOf(a, b, c)))
    }

    @Test fun appendLinkingAnOwnedSessionMergesKeepingOpenId() {
        val old = Conversation("conv-old", "Oi", 1, 2, listOf(ConvTurn("user", "oi")), "ses_1")
        val open = conv("conv-open", 3, ConvTurn("user", "continua"))
        val out = Conversations.appendTurn(listOf(open, old), "conv-open", ConvTurn("assistant", "claro"), localSessionId = "ses_1", now = 4)
        assertEquals(1, out.size)
        assertEquals("conv-open", out.first().id)
        assertEquals(listOf("oi", "continua", "claro"), out.first().turns.map { it.content })
    }

    @Test fun conversationIdsAreRecognised() {
        assertTrue(Conversations.isConversationId(Conversations.newId()))
        assertTrue(!Conversations.isConversationId("ses_123"))
        assertTrue(!Conversations.isConversationId(null))
    }
}
