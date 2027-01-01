package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.*
import org.junit.Test

/** Your own mistake as a question: which moves count, what is said, and the finger on the board. */
class SecondTryTest {
    /** Worth is material after [deep] more moves of both sides. */
    private object Deep : Judge {
        override val name = "deep"; var asked = 0
        private fun worth(p: ChessPosition, deep: Int): Pair<Float, ChessMove?> {
            if (p.isCheckmate) return 0f to null; if (p.legalMoves.isEmpty()) return .5f to null
            if (deep == 0) return (.5f + .05f * (Tactics.material(p.board, p.sideToMove) - Tactics.material(p.board, p.sideToMove.opposite))).coerceIn(.02f, .98f) to null
            return p.legalMoves.map { 1 - worth(p.play(it), deep - 1).first to it }.maxByOrNull { it.first }!! }
        override fun look(p: ChessPosition, nodes: Int): Judge.Look { asked++; val (s, m) = worth(p, 2); return Judge.Look(s, listOfNotNull(m)) }
        override fun close() {}
    }
    // White's bishop went to c4, where the knight on e5 takes it; the queen on g4 would be lost as well.
    private val p = ChessPosition.fromFen("r1bqkbnr/pppp1ppp/8/4n3/4P3/8/PPPP1PPP/RNBQKB1R w KQkq - 0 4")
    private fun m(u: String, q: ChessPosition = p) = q.move(u)!!
    private val ask = SecondTry(p, m("f1c4"), m("d2d4"), null, listOf(m("d2d4"), p.play(m("d2d4")).move("e5g6")!!))

    @Test fun everyClearlyBetterMoveCounts() {
        ask.answer(m("d2d4"), Deep).let { assertTrue(it.good); assertNull("a threat is no reason after the game", it.why); assertEquals(listOf("d2d4", "e5g6"), it.line.map { x -> x.uci }); assertNull(it.reply) }
        ask.answer(m("b1c3"), Deep).let { assertTrue("as good here", it.good); assertEquals("b1c3", it.line.first().uci); assertNull(it.reply) }
        ask.answer(m("d1g4"), Deep).let { assertFalse(it.good || it.nearly); assertEquals("bad:take:q", it.why); assertEquals("e5g4", it.reply!!.uci) }
        ask.answer(m("f1c4"), Deep).let { assertFalse("the same mistake again", it.good || it.nearly); assertEquals("bad:take:b", it.why); assertEquals("e5c4", it.reply!!.uci) }
    }
    /** Nearly lost, every move costs little: only what keeps as much as the best is called much better. */
    @Test fun aUselessMoveIsNotMuchBetter() {
        fun with(top: Float, mine: Float, low: Float) = object : Judge { override val name = "fixed"; override fun close() {}
            override fun look(p: ChessPosition, nodes: Int) = Judge.Look(1 - when { p.board[8 * 4 + 3] == 'P' -> top; p.board[8 * 5] == 'P' -> mine; else -> low }, p.legalMoves.take(1)) }
        fun said(top: Float, mine: Float, low: Float) = SecondTry(p, m("f1c4"), m("d2d4")).answer(m("a2a3"), with(top, mine, low))
        said(.21f, .15f, .03f).let { assertTrue(it.good); assertTrue("one pawn less", it.more) }
        said(.21f, .19f, .03f).let { assertTrue(it.good); assertFalse("as good", it.more) }
        said(.55f, .52f, .2f).let { assertTrue(it.good); assertFalse("as good in an even game", it.more) }
    }
    /** The two ends are worked out once. */
    @Test fun itAsksNoMoreThanItNeeds() { Deep.asked = 0; val a = SecondTry(p, m("f1c4"), m("d2d4")); a.answer(m("d2d4"), Deep); assertEquals(0, Deep.asked); a.ready(Deep); a.answer(m("b1c3"), Deep); a.answer(m("d1g4"), Deep); assertEquals(4, Deep.asked) }

    @Test fun mateIsSaidAsMate() {
        val q = ChessPosition.fromFen("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2"); val a = SecondTry(q, m("a2a3", q), m("e2e4", q))
        a.answer(m("g2g4", q), Deep).let { assertFalse(it.good); assertEquals("bad:mate", it.why); assertEquals("d8h4", it.reply!!.uci) }
        val w = ChessPosition.fromFen("6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1"); SecondTry(w, m("a1a2", w), m("a1a8", w)).answer(m("a1a8", w), Deep).let { assertTrue(it.good); assertEquals("why:mate", it.why) }
    }
    /** An even trade is not told as a loss. */
    @Test fun aTradeIsNoLoss() {
        val q = ChessPosition.fromFen("4k3/2p5/3n4/8/5B2/8/8/4K3 w - - 0 1"); val a = SecondTry(q, m("f4g3", q), m("f4e5", q)).answer(m("f4d6", q), Deep)
        assertNotEquals("bad:take:b", a.why)
    }

    @Test fun aFingerMakesOneMove() {
        val h = TryHand(p); assertFalse("not his", h.down("e5")); assertFalse(h.down("e3")); assertNull(h.up("e3", false))
        assertTrue(h.down("d2")); assertEquals(' ', h.board[51]); assertEquals('P', h.piece); assertNull(h.up("d2", false)); assertNotNull("stays in the hand", h.held)
        assertTrue(h.down("d4")); assertEquals("d2d4", h.up("d4", false)!!.uci); assertNull(h.held); assertArrayEquals(p.board, h.board)
        assertTrue(h.down("d1")); assertEquals("d1g4", h.up("g4", true)!!.uci); assertTrue(h.down("d1")); assertNull("no such move", h.up("d5", true)); assertNull(h.held)
        assertTrue(h.down("a1")); assertNull(h.up("a1", false)); assertTrue("another piece", h.down("b1")); assertNull(h.up("b1", false)); assertTrue(h.down("b1")); assertNull("put down again", h.up("b1", false)); assertNull(h.held)
        assertTrue(h.down("b1")); assertNull("beside the board", h.up(null, true)); assertNull(h.held)
        val c = ChessPosition.fromFen("4k3/P7/8/8/8/8/8/4K2R w K - 0 1"); val k = TryHand(c); k.down("e1"); assertTrue(k.up("g1", true)!!.castle); k.down("a7"); assertEquals('q', k.up("a8", true)!!.promotion!!.lowercaseChar())
    }
}
