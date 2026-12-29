package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** A piece pushed off the board while somebody moves: the game says which one and where it belongs (the owner's game of 12-29, his bishop on h2). */
class GoneTest {
    private val setup = NewGame(help = HelpChoice.ALLIES, level = 2200, side = Side.WHITE, clock = false).build(Rules())
    private val dull = FallbackEngine(Random(1))
    private val queen = object : Engine { override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis =
        position.legalMoves.firstOrNull { it.uci == "d7h3" }?.let { Analysis(listOf(it to 1f), floatArrayOf(0.3f, 0.4f, 0.3f)) } ?: dull.analyze(position, elo, oppoElo) }
    private fun with(b: String, vararg x: Pair<String, Char>): String { val a = BoardFen.expand(b)!!; for ((q, p) in x) a[BoardFen.index(q)] = p; return BoardFen.compress(a) }
    private fun game(): Sim { val fen = "2k5/pp1q1p2/2pp1n2/2b1p2p/2B1P2p/2NP1P2/PPP2P1B/7K w - - 0 20"
        val s = Sim(setup, queen, 3, latency = 100); s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(1500); s.dg.hands.getValue(PieceColor.WHITE).restore(emptyList(), 1); s.step(400); return s }
    private fun asked(): Sim { val s = game(); val b = s.board; s.board = with(b, "h1" to ' '); s.step(600); s.board = with(b, "h1" to ' ', "g1" to 'K'); s.step(6000); assertTrue(s.dg.expecting); return s }
    private fun Sim.says(sq: List<String>, p: List<Char>) { step(12000) /* the first eight seconds a piece may be in the hand for the answer */
        assertEquals(DungeonGame.TroubleKind.KNOCKED, dg.trouble?.kind); assertEquals(sq, dg.trouble!!.squares); assertEquals(p, dg.trouble!!.pieces)
        val c = dg.frame(time).colors; assertEquals("blue: put it here", sq.toSet(), c.indices.filter { c[it] != 0 }.map(BoardFen::square).toSet()); for (q in sq) assertEquals(Meaning.HIS_MOVE, Meaning.of(c[BoardFen.index(q)])) }

    @Test fun goneWhileTheOpponentsMoveIsMade() {
        val s = asked(); val b = s.board; s.board = with(b, "d7" to ' '); s.step(800); s.board = with(b, "d7" to ' ', "h3" to 'q', "h2" to ' '); s.says(listOf("h2"), listOf('B'))
        s.board = with(b, "d7" to ' ', "h3" to 'q'); s.step(2500); assertNull(s.dg.trouble); assertEquals("d7h3", s.dg.game.lastMove?.move?.uci)
    }
    @Test fun goneBeforeIt() {
        val s = asked(); val b = s.board; s.board = with(b, "h2" to ' '); s.says(listOf("h2"), listOf('B'))
        // It is back: what is left is the opponent's own move, which still has to be made.
        s.board = b; s.step(2500); assertTrue(s.dg.trouble?.kind in listOf(null, DungeonGame.TroubleKind.BOT_WAIT)); assertTrue(s.dg.expecting)
    }
    @Test fun twoGoneWithTheOwnMove() {
        val s = game(); val b = s.board; s.board = with(b, "h1" to ' '); s.step(600); s.board = with(b, "h1" to ' ', "g1" to 'K', "h2" to ' ', "h4" to ' '); s.says(listOf("h4", "h2"), listOf('p', 'B'))
        s.board = with(b, "h1" to ' ', "g1" to 'K'); s.step(2500); assertNull(s.dg.trouble); assertEquals("h1g1", s.dg.game.moves.first().move.uci)
    }
    /** A piece on a wrong square is no missing piece: that stays red. */
    @Test fun aWrongSquareIsSomethingElse() {
        val s = asked(); val b = s.board; s.board = with(b, "d7" to ' '); s.step(800); s.board = with(b, "d7" to ' ', "g3" to 'q'); s.step(12000)
        assertTrue("${s.dg.trouble}", s.dg.trouble?.kind != DungeonGame.TroubleKind.KNOCKED)
    }
}
