package io.github.excusemi.evo.chesscore

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Battle: captures wait for a throw; a miss passes the turn with the same position. */
class BattleGameTest {
    private val open = "rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2"
    private fun at(fen: String, battle: Boolean = true) = Hand(OtbGame(OtbConfig(startFen = fen, battle = battle))).setup().also { it.settle(); it.clear() }
    private fun Hand.roll(hit: Boolean): Hand { game.holdFight(); events += game.resolveFight(hit, t); return this }
    private fun Hand.started() = of<OtbEvent.FightStarted>().map { it.move.uci }

    @Test fun `every order of the hands starts the same fight once`() {
        for (order in listOf(listOf("-e4", "-d5"), listOf("-d5", "-e4"), listOf("-e4 -d5"), listOf("-e4 -d5 +d5P"), listOf("-d5", "-e4", "+d5P"), listOf("-e4", "-d5 +d5P"))) {
            val h = at(open)
            for (e in order) h.step(e)
            h.settle(6000)
            assertEquals(listOf("e4d5"), h.started(), "$order")
            assertTrue(h.game.moves.isEmpty()); assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
        }
    }

    @Test fun `a hit is made on the board and nothing else is`() {
        val h = at(open).step("-e4").step("-d5").settle().roll(true)
        assertEquals("e4d5", h.game.landing!!.uci)
        h.step("+e4P +d5p").settle(5000)
        assertTrue(h.game.moves.isEmpty(), "putting them back is not a way out")
        h.step("-e4 +e5P").settle(5000); assertTrue(h.game.moves.isEmpty())
        h.step("-e5 -d5").step("+d5P").settle()
        assertEquals(listOf("exd5"), h.sans()); assertTrue(h.game.lastMove!!.rolled); assertNull(h.game.landing)
        assertEquals(PieceColor.BLACK, h.game.sideToMove)
    }

    @Test fun `a hit with the attacker already down counts after a moment`() {
        val h = at(open).step("-e4 -d5 +d5P").settle().roll(true).settle(1500)
        assertEquals(listOf("exd5"), h.sans())
    }

    @Test fun `a miss passes the turn when the board is right again`() {
        val h = at(open).step("-e4").step("-d5 +d5P").settle().roll(false)
        val m = h.of<OtbEvent.FightMissed>().single().move
        assertTrue(m.missed && m.rolled); assertEquals("exd5", m.san)
        assertEquals("rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 2", h.game.position.fen)
        assertEquals(setOf("e4"), h.game.setupDifferences - "d5")
        // Wrong places first, then right.
        h.step("+e4p").settle(3000); assertTrue(h.of<OtbEvent.BoardSynced>().isEmpty())
        h.step("-e4 -d5").step("+d5p").step("+e4P").settle()
        assertEquals(1, h.of<OtbEvent.BoardSynced>().size)
        h.step("-g8 +f6n").settle()
        assertEquals(listOf("exd5", "Nf6"), h.sans())
        assertTrue("2. -- {exd5 missed} Nf6" in h.game.pgn(), h.game.pgn())
        assertEquals(3, h.game.position.fullmoveNumber)
    }

    @Test fun `putting the pieces back before the throw cancels, after it not`() {
        val h = at(open).step("-e4").step("-d5").settle()
        h.step("+d5p").step("+e4P").settle()
        assertEquals(1, h.of<OtbEvent.FightCancelled>().size); assertNull(h.game.fight)
        h.step("-e4").step("-d5").settle(); assertEquals(2, h.started().size)
        h.game.holdFight(); h.step("+d5p +e4P").settle(3000)
        assertNotNull(h.game.fight); assertEquals(1, h.of<OtbEvent.FightCancelled>().size)
        h.events += h.game.resolveFight(false, h.t)
        assertEquals(1, h.of<OtbEvent.BoardSynced>().size, "already right")
    }

    @Test fun `nothing decided by a throw is taken back or changed`() {
        val h = at(open).step("-e4 -d5 +d5P").settle().roll(true).settle(1500).also { it.clear() }
        assertTrue(h.game.takeBack(h.t).isEmpty())
        h.step("-d5 +d5p +e4P").settle(4000)
        assertEquals(1, h.game.moves.size); assertTrue(h.of<OtbEvent.TakeBack>().isEmpty())
        val g = at(open).step("-e4 -d5").settle().roll(false).step("+e4P +d5p").settle()
        assertTrue(g.game.takeBack(g.t).isEmpty())
        g.step("-g1 +f3N").settle(1200)
        assertEquals(1, g.game.moves.size, "no second turn for the side that missed")
    }

    @Test fun `in check a capture needs no throw`() {
        val h = at("4k3/8/8/8/8/8/4q3/4K3 w - - 0 1").step("-e1").step("-e2 +e2K").settle()
        assertTrue(h.started().isEmpty()); assertEquals(listOf("Kxe2"), h.sans()); assertFalse(h.game.lastMove!!.rolled)
    }

    @Test fun `en passant in either order, and the chance is gone after a miss`() {
        val fen = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 2"
        for (order in listOf(listOf("-e5", "+d6P"), listOf("-d5", "-e5"), listOf("-e5", "-d5"), listOf("-e5 +d6P", "-d5"))) {
            val h = at(fen); order.forEach { h.step(it) }; h.settle(4000)
            assertEquals(listOf("e5d6"), h.started(), "$order"); assertTrue(h.of<OtbEvent.Illegal>().isEmpty())
        }
        val h = at(fen).step("-e5").step("-d5").settle().roll(false).step("+e5P +d5p").settle()
        h.step("-e8 +e7k").settle()
        assertTrue(h.game.position.legalMoves.none { it.enPassant })
        val g = at(fen).step("-e5").step("+d6P").settle().roll(true)
        g.settle(3000); assertTrue(g.game.moves.isEmpty(), "the taken pawn still stands"); g.step("-d5").settle()
        assertEquals(listOf("exd6"), g.sans())
    }

    @Test fun `promotion - throw first, then the piece`() {
        val fen = "1n2k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        val h = at(fen).step("-a7").step("-b8").settle().roll(true).step("+b8N").settle(1500)
        assertEquals(listOf("axb8=N"), h.sans())
        val p = at(fen).step("-a7").step("-b8 +b8P").settle().roll(true).settle(1500)
        assertEquals('Q', p.game.lastMove!!.move.promotion); assertTrue(p.game.lastMove!!.promotionAssumed)
        p.step("-b8 +b8R").settle()
        assertEquals('R', p.game.lastMove!!.move.promotion); assertTrue(p.game.lastMove!!.rolled)
        val m = at(fen).step("-a7 -b8").settle().roll(false).step("+a7P +b8n").settle()
        assertEquals("1n2k3/P7/8/8/8/8/8/4K3 b - - 0 1", m.game.position.fen)
    }

    @Test fun `a slide that stops halfway still has to be fought`() {
        val h = at("4k3/r7/8/8/8/8/8/R3K3 w - - 0 1").step("-a1 +a5R").settle()
        assertEquals(1, h.game.moves.size)
        h.step("-a5 -a7 +a7R").settle(2500)
        assertEquals(listOf("a1a7"), h.started()); assertTrue(h.game.moves.isEmpty())
        assertEquals(1, h.of<OtbEvent.TakeBack>().size)
    }

    @Test fun `the computer's fight does not look at the board`() {
        val h = at(open); assertTrue(h.game.startFight("e4d5"))
        h.step("-d2").step("+d2P").settle(3000)
        assertNotNull(h.game.fight); h.events += h.game.resolveFight(true, h.t)
        h.step("-e4 -d5").step("+d5P").settle(1500); assertEquals(listOf("exd5"), h.sans())
    }

    @Test fun `three misses each and no draw by repetition`() {
        val h = at("4k3/8/8/3pp3/3PP3/8/8/4K3 w - - 99 60")
        for (m in listOf("e4d5", "d5e4", "e4d5", "d5e4", "e4d5", "d5e4", "e4d5", "d5e4")) { assertTrue(h.game.startFight(m)); h.events += h.game.resolveFight(false, h.t) }
        assertEquals(OtbPhase.PLAYING, h.game.phase); assertEquals(8, h.game.moves.size); assertEquals(99, h.game.position.halfmoveClock)
        h.step("-e1 +e2K").settle(); assertEquals(GameEndReason.FIFTY_MOVE_RULE, h.game.result!!.reason)
    }

    @Test fun `a miss can leave the other side stalemated`() {
        // The queen covers every square of the king on a8; White's king tries the pawn on b2.
        val h = at("k7/2Q5/8/8/8/1p6/1P6/K7 w - - 0 1".replace("1P6/K7", "K7/8"))
        assertTrue(h.game.startFight("a2b3")); h.events += h.game.resolveFight(false, h.t)
        assertEquals(h.game.position.isStalemate, h.game.result?.reason == GameEndReason.STALEMATE)
        val s = at("k7/2Q5/8/8/p7/P1K5/8/1r6 w - - 0 1".replace("1r6", "8").replace("p7/P1K5", "pK6/P7"))
        assertTrue(s.game.startFight("b4a4")); s.events += s.game.resolveFight(false, s.t)
        assertEquals(GameEndReason.STALEMATE, s.game.result?.reason)
    }

    @Test fun `a won capture survives a restart with the board before, between or after`() {
        for (board in listOf("rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR", "rnbqkbnr/ppp1pppp/8/8/8/8/PPPP1PPP/RNBQKBNR", "rnbqkbnr/ppp1pppp/8/3P4/8/8/PPPP1PPP/RNBQKBNR")) {
            val h = Hand(OtbGame(OtbConfig(battle = true)), "8/8/8/8/8/8/8/8").hold()
            h.game.newGame(open); h.game.resumeLanding("e4d5")
            h.raw(board).settle(); assertEquals(1, h.of<OtbEvent.GameStarted>().size, board)
            h.raw("rnbqkbnr/ppp1pppp/8/3P4/8/8/PPPP1PPP/RNBQKBNR").settle()
            assertEquals(listOf("exd5"), h.sans()); assertTrue(h.started().isEmpty())
        }
    }

    @Test fun `a fast answer after a hit counts`() {
        val h = at(open).step("-e4 -d5").settle().roll(true).step("+d5P").step("-d8 -d5").settle()
        assertEquals(listOf("exd5"), h.sans()); assertEquals("d8d5", h.game.fight?.uci)
    }

    @Test fun `without battle nothing changes`() {
        val h = at(open, battle = false).step("-e4").step("-d5").step("+d5P").settle()
        assertTrue(h.started().isEmpty()); assertEquals(listOf("exd5"), h.sans()); assertFalse(h.game.lastMove!!.rolled)
    }
}
