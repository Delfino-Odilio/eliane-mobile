package app.ocmobile

import app.ocmobile.data.Chess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Move generation against the known perft counts, plus SAN, the end of the game and the engine. */
class ChessTest {
    private fun perft(p: Chess.Position, depth: Int): Long {
        if (depth == 0) return 1
        var n = 0L
        for (m in p.legal()) { p.make(m); n += perft(p, depth - 1); p.unmake() }
        return n
    }

    @Test fun start() = assertEquals(8902L, perft(Chess.Position(), 3))

    @Test fun startDeeper() = assertEquals(197281L, perft(Chess.Position(), 4))

    // "Kiwipete": castling, en passant, promotions and pins all at once
    @Test fun kiwipete() = assertEquals(97862L, perft(Chess.Position("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"), 3))

    @Test fun endgame() = assertEquals(43238L, perft(Chess.Position("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"), 4))

    @Test fun promotions() = assertEquals(62379L, perft(Chess.Position("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8"), 3))

    @Test fun sanAndMate() {
        val p = Chess.Position()
        for (u in listOf("f2f3", "e7e5", "g2g4")) p.play(p.parse(u)!!)
        val mate = p.parse("d8h4")!!
        assertEquals("Qh4#", p.san(mate))
        p.play(mate)
        assertEquals(Chess.End.Checkmate, p.end())
    }

    @Test fun fenRoundTrip() {
        val f = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"
        assertEquals(f, Chess.Position(f).fen())
    }

    @Test fun engineTakesTheQueen() {
        val p = Chess.Position("4k3/8/8/3q4/4P3/8/8/4K3 w - - 0 1")
        val m = Chess.Engine.best(p, 4)
        assertNotNull(m)
        assertEquals("e4d5", Chess.uci(m!!))
    }
}
