package io.github.excusemi.evo.chesscore

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Haste and Resurrect: moves that chess does not have, always to a legal position. */
class CardMovesTest {
    private fun haste(fen: String) = CardMoves.haste(ChessPosition.fromFen(fen))
    private fun raise(fen: String, lost: String) = CardMoves.raise(ChessPosition.fromFen(fen), lost)
    private fun List<ChessMove>.to(from: String) = filter { it.from == from }.map { it.uci.drop(2) }.toSet()
    private fun at(fen: String) = Hand(OtbGame(OtbConfig(startFen = fen, battle = true))).setup().also { it.settle(); it.clear() }
    private fun Hand.card(l: (ChessPosition) -> List<ChessMove>): Hand { events += game.cardMoves(l(game.position), t); return this }

    @Test fun `a pawn goes two squares over empty squares and can become a queen`() {
        val m = haste("8/4k3/P7/8/1p6/1P3P2/3P4/4K3 w - - 3 9")
        assertEquals(setOf("a8q", "a8r", "a8b", "a8n"), m.to("a6")); assertEquals(setOf("f5"), m.to("f3")); assertTrue(m.to("b3").isEmpty()); assertTrue(m.to("d2").isEmpty(), "that is a normal move")
        assertEquals("8/4k3/P7/5P2/1p6/1P6/3P4/4K3 b - - 0 9", m.first { it.uci == "f3f5" }.fenAfter, "no en passant chance")
        assertEquals("Q", "" + ChessPosition.fromFen(m.first { it.uci == "a6a8q" }.fenAfter).board[0])
        assertEquals(setOf("e4"), haste("4k3/8/4p3/8/8/8/8/4K3 b - - 0 1").to("e6"))
    }

    @Test fun `a knight jumps twice over empty squares and takes nothing`() {
        // From a1 over b3 or c2; c2 is taken by an own pawn in the second position.
        assertEquals(setOf("a5", "c5", "d2", "c1", "b4", "e3", "a3"), haste("4k3/8/8/8/3p4/8/8/N3K3 w - - 0 1").to("a1"))
        assertEquals(setOf("a5", "c5", "d2", "c1"), haste("4k3/8/8/8/3p4/8/2P5/N3K3 w - - 0 1").to("a1"))
        assertTrue(haste("3kr3/8/8/8/8/8/4N3/4K3 w - - 0 1").to("e2").all { it[0] == 'e' }, "pinned: only to a square that still guards the king")
        assertTrue(haste("4k3/8/8/8/8/8/8/4K3 w - - 0 1").isEmpty(), "not the king")
    }

    @Test fun `what comes back stands at home and gives no check`() {
        val fen = "4k3/8/8/8/8/8/PP1P1PPP/R1BQKB1R w KQ - 7 9"
        assertEquals(setOf("P@c2", "P@e2", "N@b1", "N@g1"), raise(fen, "ppnb").map { it.uci }.toSet())
        assertEquals("4k3/8/8/8/8/8/PPPP1PPP/R1BQKB1R b KQ - 0 9", raise(fen, "p").first().fenAfter); assertTrue(raise(fen, "qr").isEmpty()); assertEquals(setOf("Q@d1"), raise("7k/6pp/8/8/8/8/8/4K3 w - - 0 1", "q").map { it.uci }.toSet().filter { it != "x" }.toSet()); assertEquals(setOf("R@a1", "R@h1"), raise("6k1/6pp/8/8/8/8/8/4K3 w - - 0 1", "r").map { it.uci }.toSet())
        // A pawn on d2 or f2 would attack the king on e3.
        assertEquals(setOf("P@a2", "P@b2", "P@c2", "P@e2", "P@g2", "P@h2"), raise("8/8/8/8/8/4k3/8/K7 w - - 0 1", "p").map { it.uci }.toSet())
        assertEquals("p", "" + raise("4k3/8/8/8/8/8/8/4K3 b - - 0 1", "P").first().piece); assertEquals("P@a2", ChessPosition.fromFen("4k3/8/8/8/8/8/8/4K3 w - - 0 1").let { it.san(CardMoves.raise(it, "p")[0]) })
    }

    @Test fun `haste gives no check`() {
        assertTrue(haste("6rk/6pp/8/8/2N5/8/8/4K3 w - - 0 1").none { it.to == "f7" }); assertTrue(haste("4k3/8/P7/8/8/8/8/4K3 w - - 0 1").none { it.promotion == 'Q' || it.promotion == 'R' })
        for (x in haste("k7/8/8/1K6/8/8/8/N1Q5 w - - 0 1")) assertFalse(ChessPosition.fromFen(x.fenAfter).let { it.isStalemate || it.inCheck }, x.uci)
    }

    @Test fun `every position after a card is legal chess`() {
        val rnd = Random(5); var n = 0
        repeat(40) {
            var p = ChessPosition.START
            repeat(60) {
                if (p.legalMoves.isEmpty()) return@repeat
                for (m in CardMoves.haste(p) + CardMoves.raise(p, "pnb")) {
                    val q = ChessPosition.fromFen(m.fenAfter); n++
                    assertEquals(m.fenAfter, q.fen); assertEquals(p.sideToMove.opposite, q.sideToMove); assertFalse(q.isStalemate)
                    assertTrue(p.legalMoves.none { it.placementAfter == m.placementAfter }, "${m.uci} in ${p.fen}")
                    if (m.card == CardMoves.RAISE) assertFalse(q.inCheck)
                }
                p = p.play(p.legalMoves.random(rnd))
            }
        }
        assertTrue(n > 20_000, "$n")
    }

    @Test fun `on the board only the card's moves count, and they stand`() {
        val h = at(STANDARD_START_FEN).card(CardMoves::haste)
        h.step("-e2").step("+e4P").settle(3000); assertTrue(h.game.moves.isEmpty()); h.step("-e4").step("+e2P").settle()
        h.step("-b1"); assertEquals(setOf("a4", "b5", "c4", "d5", "e4"), h.game.liftedPiece!!.targetSquares.toSet())
        h.step("+c3N").step("-c3").step("+d5N").settle()
        assertEquals(listOf("Nb1-d5"), h.sans()); assertEquals(PieceColor.BLACK, h.game.sideToMove); assertTrue(h.game.takeBack(h.t).isEmpty())
        h.step("-d5 +b1N").settle(4000); assertEquals(1, h.game.moves.size, "not by hand either")
        h.step("-b1 +d5N").step("-e7 +e5p").settle(); assertEquals(listOf("Nb1-d5", "e5"), h.sans())
        assertTrue("-- {haste Nb1-d5, " in h.game.pgn(), h.game.pgn())
    }

    @Test fun `without the card everything is as before`() {
        val h = at(STANDARD_START_FEN).card(CardMoves::haste); h.game.cardMoves(null, h.t); h.step("-e2 +e4P").settle(); assertEquals(listOf("e4"), h.sans())
        // While a piece is chosen nothing is a move.
        val g = at(STANDARD_START_FEN); g.game.choosing = true; g.step("-e2 +e4P").settle(4000); assertTrue(g.game.moves.isEmpty()); assertNull(g.game.illegal)
        g.step("-e4 +e2P").settle(); g.game.choosing = false; g.game.cardMoves(null, g.t); g.step("-e2 +e4P").settle(); assertEquals(listOf("e4"), g.sans())
    }


    @Test fun `a piece comes back by putting it down, and slides on to another square`() {
        val h = at("4k3/8/8/8/8/8/3P4/4K3 w - - 0 1").card { CardMoves.raise(it, "pn") }
        h.step("+e2P").settle(); assertEquals(listOf("P@e2"), h.sans()); h.step("-e2 +f2P").settle(); assertEquals(listOf("P@f2"), h.sans())
        h.step("-e8 +e7k").settle(); h.step("-f2 +f4P").settle(); assertEquals(listOf("P@f2", "Ke7", "f4"), h.sans(), "a double step again")
    }

    @Test fun `a fight that was going on is taken up again`() {
        for (placement in listOf("4k3/8/8/3p4/4P3/8/8/4K3", "4k3/8/8/8/8/8/8/4K3", "4k3/8/8/3P4/8/8/8/4K3")) {
            val g = OtbGame(OtbConfig(startFen = "4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1", battle = true)); assertNotNull(g.resumeFight("e4d5"))
            val h = Hand(g, placement); h.settle(3000); assertEquals(OtbPhase.PLAYING, g.phase, placement); assertNotNull(g.fight); assertTrue(h.of<OtbEvent.FightCancelled>().isEmpty())
            h.events += g.resolveFight(false, h.t); h.raw("4k3/8/8/3p4/4P3/8/8/4K3", 1200); assertTrue(g.moves.single().missed); assertEquals(PieceColor.BLACK, g.sideToMove)
        }
    }
}
