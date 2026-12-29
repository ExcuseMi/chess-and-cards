package io.github.excusemi.evo.chesscore

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RulesTest {
    private fun play(vararg uci: String, from: ChessPosition = ChessPosition.START): Pair<ChessPosition, List<String>> {
        var p = from
        val sans = mutableListOf<String>()
        for (u in uci) { val m = p.move(u)!!; sans.add(p.san(m)); p = p.play(m) }
        return p to sans
    }

    @Test fun `start position has 20 moves`() {
        assertEquals(20, ChessPosition.START.legalMoves.size)
        assertEquals(PieceColor.WHITE, ChessPosition.START.sideToMove)
    }

    @Test fun `san for common moves castling and check`() {
        val (_, sans) = play("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "g8f6", "e1g1", "f6e4", "c4f7")
        assertEquals(listOf("e4", "e5", "Nf3", "Nc6", "Bc4", "Nf6", "O-O", "Nxe4", "Bxf7+"), sans)
    }

    @Test fun `san disambiguation by file rank and both`() {
        val p = ChessPosition.fromFen("4k3/8/8/8/8/8/8/R4RK1 w - - 0 1")
        assertEquals("Rad1", p.san(p.move("a1d1")!!))
        val q = ChessPosition.fromFen("4k3/8/8/R7/8/8/8/R3K3 w - - 0 1")
        assertEquals("R1a3", q.san(q.move("a1a3")!!))
        val r = ChessPosition.fromFen("4k3/8/8/8/8/Q1Q5/8/Q3K3 w - - 0 1")
        assertEquals("Qa3b2", r.san(r.move("a3b2")!!))
    }

    @Test fun `en passant long castling and promotion san`() {
        val (p, sans) = play("e2e4", "a7a6", "e4e5", "d7d5", "e5d6")
        assertEquals("exd6", sans.last())
        val m = ChessPosition.fromFen(play("e2e4", "a7a6", "e4e5", "d7d5").first.fen).move("e5d6")!!
        assertTrue(m.enPassant)
        assertEquals("d5", m.captureSquare)
        assertEquals('p', m.captured)
        assertEquals(' ', p.board[BoardFen.index("d5")])
        val c = ChessPosition.fromFen("r3k3/8/8/8/8/8/8/4K3 b q - 0 1")
        assertEquals("O-O-O", c.san(c.move("e8c8")!!))
        val pr = ChessPosition.fromFen("1n2k3/P7/8/8/8/8/8/4K3 w - - 0 1")
        assertEquals("a8=Q", pr.san(pr.move("a7a8q")!!))
        assertEquals("axb8=N", pr.san(pr.move("a7b8n")!!))
    }

    @Test fun `checkmate and stalemate`() {
        val (p, sans) = play("f2f3", "e7e5", "g2g4", "d8h4")
        assertEquals("Qh4#", sans.last())
        assertTrue(p.isCheckmate)
        assertEquals(GameResult(GameEndReason.CHECKMATE, PieceColor.BLACK), gameEnd(listOf(p)))
        assertEquals("0-1", gameEnd(listOf(p))!!.pgn)
        val s = ChessPosition.fromFen("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1")
        assertTrue(s.isStalemate)
        assertEquals(GameEndReason.STALEMATE, gameEnd(listOf(s))!!.reason)
    }

    @Test fun `insufficient material like dartchess`() {
        fun ins(fen: String) = ChessPosition.fromFen(fen).isInsufficientMaterial
        assertTrue(ins("4k3/8/8/8/8/8/8/4K3 w - - 0 1"))
        assertTrue(ins("4k3/8/8/8/8/8/8/3NK3 w - - 0 1"))
        assertTrue(ins("4k3/8/8/8/8/8/8/3BK3 w - - 0 1"))
        assertTrue(ins("4kb2/8/8/8/8/8/8/2B1K3 w - - 0 1"), "bishops on same colour")
        assertFalse(ins("4k1b1/8/8/8/8/8/8/2B1K3 w - - 0 1"), "bishops on opposite colours")
        assertFalse(ins("4k3/8/8/8/8/8/8/2NNK3 w - - 0 1"))
        assertFalse(ins("4k3/8/8/8/8/8/4P3/4K3 w - - 0 1"))
        assertEquals(GameEndReason.INSUFFICIENT_MATERIAL, gameEnd(listOf(ChessPosition.fromFen("4k3/8/8/8/8/8/8/4K3 w - - 0 1")))!!.reason)
    }

    @Test fun `threefold repetition and fifty move rule`() {
        val hist = mutableListOf(ChessPosition.START)
        for (u in listOf("g1f3", "g8f6", "f3g1", "f6g8", "g1f3", "g8f6", "f3g1")) {
            hist.add(hist.last().play(u)); assertNull(gameEnd(hist), "not yet after $u")
        }
        hist.add(hist.last().play("f6g8"))
        assertEquals(GameEndReason.THREEFOLD_REPETITION, gameEnd(hist)!!.reason)
        val f = ChessPosition.fromFen("4k3/8/8/8/8/8/R7/4K3 w - - 99 80")
        assertNull(gameEnd(listOf(f)))
        val after = f.play("a2a3")
        assertEquals(100, after.halfmoveClock)
        assertEquals(GameEndReason.FIFTY_MOVE_RULE, gameEnd(listOf(after))!!.reason)
    }

    @Test fun `repetition key ignores a non-capturable en passant square`() {
        val a = ChessPosition.START.play("e2e4")
        val b = ChessPosition.fromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
        assertEquals(b.repetitionKey, a.repetitionKey)
    }

    @Test fun `placements validate and infer castling`() {
        val p = ChessPosition.fromPlacement("r3k3/8/8/8/8/8/8/4K2R", PieceColor.BLACK)
        assertEquals("Kq", p.castling)
        assertFailsWith<IllegalArgumentException> { ChessPosition.fromPlacement("8/8/8/8/8/8/8/4K3") }
        assertFailsWith<IllegalArgumentException> { ChessPosition.fromPlacement("P3k3/8/8/8/8/8/8/4K3") }
        assertFailsWith<IllegalArgumentException> { ChessPosition.fromFen("4k3/4R3/8/8/8/8/8/4K3 w - - 0 1") }
    }
}

class ThreatsTest {
    @Test fun `hanging pieces and attacks by lower value`() {
        // White knight on e5 attacked by the d6 pawn; white rook a4 attacked by the black bishop on b5? no: bishop attacks a4.
        val p = ChessPosition.fromFen("4k3/8/3p4/1b2N3/R7/8/8/4K3 w - - 0 1")
        val t = Threats.analyze(p)
        val white = t.white
        assertEquals(setOf("e5", "a4"), white.hanging.map { it.square }.toSet())
        assertEquals(setOf("e5", "a4"), white.attackedByLower.map { it.square }.toSet())
        assertEquals(listOf("d6"), white.attackedByLower.first { it.square == "e5" }.attackers)
        // Black: d6 pawn attacked by e5 knight? Knight on e5 attacks d7,f7,c6,g6,c4,g4,d3,f3: not d6. Bishop b5 attacked by rook? No (a4 rook on rank 4/file a).
        assertTrue(t.black.hanging.isEmpty())
    }

    @Test fun `defended piece attacked by a pawn is reported once as attacked by lower`() {
        val p = ChessPosition.fromFen("4k3/8/8/3p4/4N3/5P2/8/4K3 b - - 0 1")
        val t = Threats.analyze(p)
        assertTrue(t.white.hanging.isEmpty())
        assertEquals(listOf("e4"), t.white.attackedByLower.map { it.square })
        assertEquals(listOf("f3"), t.white.attackedByLower[0].defenders)
    }

    @Test fun `free captures for the side to move`() {
        // White to move: Rxd5 wins an undefended knight; Nxe7?? none. Queen takes defended pawn is not free.
        val p = ChessPosition.fromFen("4k3/2p5/3p4/3n4/8/8/3R4/3QK3 w - - 0 1")
        // d5 knight is defended by... c7? no, c6 would. d6 pawn does not defend d5. So Rxd5 is free.
        val free = Threats.analyze(p).freeCaptures
        assertEquals(listOf("d2d5"), free.map { it.move.uci })
        assertEquals(3, free[0].gain)
        val q = ChessPosition.fromFen("4k3/8/2p5/3n4/8/8/3Q4/4K3 w - - 0 1")
        assertTrue(Threats.analyze(q).freeCaptures.isEmpty(), "queen for a defended knight is not free")
        val r = ChessPosition.fromFen("4k3/8/2p5/3q4/4P3/8/8/4K3 w - - 0 1")
        assertEquals(listOf("e4d5" to 8), Threats.analyze(r).freeCaptures.map { it.move.uci to it.gain })
    }

    @Test fun `pawn attack directions`() {
        val b = BoardFen.expand("4k3/8/8/3p4/4P3/8/8/4K3")!!
        assertEquals(listOf(BoardFen.index("e4")), Threats.attackers(b, BoardFen.index("d5"), PieceColor.WHITE))
        assertEquals(listOf(BoardFen.index("d5")), Threats.attackers(b, BoardFen.index("e4"), PieceColor.BLACK))
        assertTrue(Threats.attackers(b, BoardFen.index("e5"), PieceColor.WHITE).isEmpty())
    }
}
