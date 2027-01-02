package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A puzzle on the real board: put up with the lights, answered with the piece itself. */
class RealHandTest {
    private val start = ChessPosition.fromFen("4k3/P7/8/8/8/2N5/8/4K2R w K - 0 1"); private var t = 0L
    private fun fen(p: ChessPosition) = BoardFen.boardOnly(p.fen)
    private fun RealHand.hold(s: String, ms: Long): String? { var got: String? = null; val end = t + ms; while (t < end) { read(s, t); tick(t)?.let { got = it.uci }; t += 100 }; return got }

    @Test fun putUpThenAnswered() {
        val h = RealHand(); h.ask(start, null, t); assertNull(h.hold("8/8/8/8/8/8/8/8", 2000)); assertNotNull("says what to put", h.step); assertTrue(h.lights(t).any { it != 0 })
        assertNull("it stands right, no answer yet", h.hold(fen(start), 2000)); assertNull(h.step); assertTrue("dark while he thinks", h.lights(t).all { it == 0 })
        assertNull("the piece is in his hand", h.hold("4k3/P7/8/8/8/8/8/4K2R", 8000)); assertNull(h.step)
        assertNull("pushed past another square", h.hold(fen(start.play(start.move("c3e4")!!)), 300))
        assertEquals("c3d5", h.hold(fen(start.play(start.move("c3d5")!!)), 1500)); assertNull("only once", h.hold(fen(start.play(start.move("c3d5")!!)), 1500))
    }
    @Test fun theOtherSideMovesOnTheBoardToo() {
        val h = RealHand(); h.ask(start, null, t); h.hold(fen(start), 2000); val a = start.play(start.move("c3d5")!!); assertEquals("c3d5", h.hold(fen(a), 1500))
        val r = a.move("e8f7")!!; val b = a.play(r); h.ask(b, r, t); assertNull("no set-up, one move", h.step); val l = h.lights(t); assertEquals(setOf("e8", "f7"), (0 until 64).filter { l[it] != 0 }.map(BoardFen::square).toSet())
        assertNull(h.hold(fen(b), 1500)); assertTrue(h.lights(t).all { it == 0 }); assertEquals("d5e3", h.hold(fen(b.play(b.move("d5e3")!!)), 1500))
    }
    @Test fun castlingAndAQueenThatIsStillAPawn() {
        val c = start.play(start.legalMoves.first { it.castle }); assertTrue(RealHand.made(start, fen(c))!!.castle); assertNull("the rook comes later", RealHand.made(start, "4k3/P7/8/8/8/2N5/8/6KR"))
        assertEquals("a7a8q", RealHand.made(start, "P3k3/8/8/8/8/2N5/8/4K2R")!!.uci)
    }
    @Test fun aWrongPieceBringsTheHelpBack() {
        val h = RealHand(); h.ask(start, null, t); h.hold(fen(start), 2000); h.hint = "c3"; assertTrue(h.lights(t)[BoardFen.index("c3")] != 0)
        h.hold("4k3/P7/8/8/8/8/8/N3K2R", 6000); assertNotNull(h.step); h.hold(fen(start), 2000); assertNull(h.step); assertTrue(h.asks); h.rest(); assertTrue(h.lights(t).all { it == 0 })
    }
}
