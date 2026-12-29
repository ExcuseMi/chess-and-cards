package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.OtbPhase
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Playing on the screen: the hand on the drawn board makes positions, the game knows no difference ([TouchHand]). */
class TouchTest {
    private class Table(two: Boolean, seed: Int = 3, fen: String? = null, white: Boolean = true) {
        val s = Sim(NewGame(two = two).with(Mode.CLASSIC).build(Rules()).copy(clock = false).let { if (white) it else it.swapped() }, FallbackEngine(Random(seed)), seed, latency = 100)
        val hand = TouchHand { s.board = it }; val slid = ArrayList<List<Pair<String, String>>>()
        init { fen?.let { s.dg.game.newGame(it) }; s.dg.game.sure = true; s.onStep = { t -> hand.follow(s.dg, t)?.let { slid += it } }; hand.start(s.dg); s.step(3000) }
        val moves get() = s.dg.game.moves.map { it.move.uci }
        fun tap(sq: String): Boolean { val r = hand.down(sq, s.dg); if (r) hand.up(sq, false, s.dg); return r }
        fun play(a: String, b: String) { assertTrue("$a $moves", tap(a)); s.step(400); tap(b); s.step(1200) }
        fun drag(a: String, b: String?) { assertTrue(a, hand.down(a, s.dg)); s.step(400); hand.up(b, true, s.dg); s.step(1200) }
        fun shown() = BoardFen.compress(hand.board)
        val at get() = s.dg.game.position.placement
    }

    @Test fun aGameStartsByItselfAndGoesOnByTouch() {
        val t = Table(two = true); assertEquals(OtbPhase.PLAYING, t.s.dg.game.phase)
        t.play("e2", "e4"); t.drag("e7", "e5"); t.play("g1", "f3"); t.drag("b8", "c6")
        assertEquals(listOf("e2e4", "e7e5", "g1f3", "b8c6"), t.moves); assertEquals(t.at, t.shown())
    }

    @Test fun whatMayNotGoesBack() {
        val t = Table(two = true)
        // The other side's piece, an empty square, a square where it cannot go, beside the board, and the same square twice.
        assertFalse(t.tap("e7")); assertFalse(t.tap("e5"))
        t.play("e2", "e5"); assertNull(t.hand.up); t.drag("g1", "g3"); t.drag("g1", null); t.play("d2", "d2"); assertNull(t.hand.up)
        assertEquals(emptyList<String>(), t.moves); assertEquals(t.at, t.shown()); assertNull(t.s.dg.game.illegal)
        // Another piece of your own: that one is in the hand now.
        t.tap("e2"); t.tap("d2"); assertEquals("d2", BoardFen.square(t.hand.up!!)); t.s.step(400); t.tap("d4"); t.s.step(1200); assertEquals(listOf("d2d4"), t.moves)
    }

    @Test fun theLiftedPieceShowsWhereItMayGo() { val t = Table(two = true); t.tap("g1"); t.s.step(800); assertEquals(setOf("f3", "h3"), t.s.dg.game.liftedPiece!!.targetSquares) }

    @Test fun castlingAndInPassing() {
        val t = Table(two = true, fen = "r3k2r/pppppppp/8/4P3/8/8/PPPP1PPP/R3K2R b KQkq - 0 1")
        t.play("d7", "d5"); t.play("e5", "d6"); t.play("e8", "g8"); t.play("e1", "c1")
        assertEquals(listOf("d7d5", "e5d6", "e8g8", "e1c1"), t.moves); assertEquals(t.at, t.shown())
    }

    @Test fun aPawnBecomesWhatIsChosen() {
        val t = Table(two = true, fen = "8/P5pp/5k2/8/8/8/6PP/K7 w - - 0 1"); t.play("a7", "a8"); t.s.step(1000)
        assertNotNull(t.s.dg.promotionNow); t.s.dg.becomes('n'); t.s.step(3000)
        assertEquals('N', t.s.dg.game.position.board[0]); assertEquals(t.at, t.shown()); t.play("f6", "f5"); assertEquals(2, t.moves.size)
    }

    /** The computer's moves are put down by themselves, and a whole game goes by without a board that is ever wrong. */
    @Test fun againstTheComputer() {
        for (white in listOf(true, false)) {
            val t = Table(two = false, seed = 5, white = white); val me = if (white) PieceColor.WHITE else PieceColor.BLACK; val rnd = Random(9); var n = 0; var still = 0
            while (t.s.dg.ended == null && n < 60) {
                val d = t.s.dg
                if (d.sideToMove != me || !t.hand.may(d)) { t.s.step(400); assertTrue("stands still after ${t.moves.size}, ${d.status.key}", ++still < 200); continue }
                still = 0; val m = d.game.options.random(rnd); val was = t.moves.size
                assertTrue(t.tap(m.from)); t.s.step(400); t.tap(m.to); t.s.step(1000); assertTrue("${m.uci} counts", t.moves.size > was || d.ended != null); assertNull(d.game.illegal); n++
                if (d.promotionNow != null) { d.closePromotion(); t.s.step(600) }
            }
            assertTrue("$n moves", n >= 12); assertTrue(t.slid.any { it.isNotEmpty() })
        }
    }

    @Test fun takingBackPutsThePiecesBack() {
        val t = Table(two = false); t.play("e2", "e4"); var k = 0; while ((t.moves.size < 2 || !t.hand.may(t.s.dg)) && k++ < 100) t.s.step(400)
        t.s.dg.takeBackButton(2); t.s.step(3000); assertEquals(0, t.moves.size); assertEquals(BoardFen.START_PLACEMENT, t.shown()); assertTrue(t.hand.may(t.s.dg)); t.play("d2", "d4"); assertEquals("d2d4", t.moves[0])
    }

    /** From the screen to a real board on which the pieces still stand as at the start: they are asked for, and nothing is called a wrong move. */
    @Test fun aRealBoardTakesOver() {
        val t = Table(two = true); t.play("e2", "e4"); t.play("e7", "e5"); val s = t.s; s.listen(); s.onStep = { assertNull(s.dg.game.illegal) }; s.dg.game.sure = false
        s.board = BoardFen.START_PLACEMENT; s.dg.otherBoard(s.time); s.step(5000); assertEquals(OtbPhase.SETUP, s.dg.game.phase); assertEquals(setOf("e2", "e4", "e7", "e5"), s.dg.game.setupDifferences)
        s.board = s.dg.game.position.placement; s.step(3000); assertEquals(OtbPhase.PLAYING, s.dg.game.phase); assertEquals(2, s.dg.game.moves.size)
        s.board = s.dg.game.option("g1f3")!!.placementAfter; s.step(3000); assertEquals(listOf("e2e4", "e7e5", "g1f3"), t.moves)
        // Stands there already: it simply goes on.
        s.dg.otherBoard(s.time); s.step(1000); assertEquals(OtbPhase.PLAYING, s.dg.game.phase)
    }

    /** From a real board to the screen in the middle of a game, also with a piece knocked over. */
    @Test fun goesOnWhereTheBoardWas() {
        val s = Sim(NewGame(two = true).with(Mode.CLASSIC).build(Rules()).copy(clock = false), FallbackEngine(Random(3)), 3, latency = 100); s.step(3000)
        s.board = s.dg.game.option("e2e4")!!.placementAfter; s.step(3000); assertEquals(1, s.dg.game.moves.size)
        s.dg.boardLost(s.time); val hand = TouchHand { s.board = it }; s.dg.game.sure = true; s.dg.boardBack(s.time); hand.start(s.dg); s.onStep = { hand.follow(s.dg, it) }; s.step(3000)
        assertTrue(hand.down("e7", s.dg)); hand.up("e7", false, s.dg); s.step(400); hand.down("e5", s.dg); hand.up("e5", false, s.dg); s.step(1500)
        assertEquals(listOf("e2e4", "e7e5"), s.dg.game.moves.map { it.move.uci })
    }

    /** Two people on one phone: each only moves his own pieces, from both sides, to the end of the game. */
    @Test fun twoPeopleOnOneScreen() {
        val t = Table(two = true); val rnd = Random(4); var n = 0
        while (t.s.dg.ended == null && n < 80) {
            val d = t.s.dg; assertTrue("${d.status.key} after ${t.moves.size}", t.hand.may(d)); val me = d.sideToMove
            // A piece of who waits stays where it is.
            val his = (0 until 64).first { t.hand.board[it].let { p -> p != ' ' && io.github.excusemi.evo.chesscore.pieceColor(p) != me } }; assertFalse(t.hand.down(BoardFen.square(his), d)); assertNull(t.hand.up)
            val m = d.game.options.random(rnd); if (n % 2 == 0) t.play(m.from, m.to) else t.drag(m.from, m.to)
            if (d.promotionNow != null) { d.closePromotion(); t.s.step(800) }
            n++; assertEquals(n, t.moves.size); assertEquals(t.at, t.shown()); if (d.ended == null) assertEquals(me.opposite, d.sideToMove)
        }
        assertTrue("$n moves", n >= 20); assertTrue("nothing is carried by itself", t.slid.none { it.isNotEmpty() })
    }

    @Test fun scholarsMateFromBothSides() {
        val t = Table(two = true); for ((a, b) in listOf("e2" to "e4", "e7" to "e5", "d1" to "h5", "b8" to "c6", "f1" to "c4", "g8" to "f6", "h5" to "f7")) t.play(a, b)
        assertNotNull(t.s.dg.ended); assertFalse(t.tap("a7")); assertFalse(t.tap("a2"))
    }
}
