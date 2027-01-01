package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** Loose Pieces by Stockfish: only what can really be won or lost ([Loose]). */
class LooseTest {
    private val W = PieceColor.WHITE
    private val fork = "r3k3/8/8/3N4/8/8/8/4K3 w - - 0 1"
    private fun line(fen: String, vararg u: String): Pair<ChessPosition, List<ChessMove>> { val p = ChessPosition.fromFen(fen); var q = p; return p to u.map { q.move(it)!!.also { m -> q = q.play(m) } } }
    private fun later(fen: String, vararg u: String) = line(fen, *u).let { (p, l) -> Loose.later(p, l) }

    @Test fun whatALineWins() {
        assertEquals("a fork wins the rook two moves on", "a8", later(fork, "d5c7", "e8d7", "c7a8", "d7c6"))
        assertEquals("the piece is shown where it stands now", "a8", later("r3k3/8/8/8/8/8/8/R3K3 w - - 0 1", "e1d2", "a8a7", "a1a7", "e8d8"))
        assertNull("taken back: rook for rook", later("rk6/8/8/8/8/8/8/R3K3 w - - 0 1", "a1a8", "b8a8"))
        assertNull(later(fork, "e1e2", "e8d7"))
    }

    /** Says what the test wants: the best move and the line. */
    private class Told(val best: Map<String, List<String>>) : Judge {
        override val name = "told"; override fun close() {}
        private fun l(p: ChessPosition) = best[p.fen.split(' ').take(2).joinToString(" ")].orEmpty()
        override fun look(p: ChessPosition, nodes: Int): Judge.Look { var q = p; return Judge.Look(.6f, l(p).map { u -> q.move(u)!!.also { q = q.play(it) } }) }
        override fun each(p: ChessPosition, nodes: Int) = p.legalMoves.associate { it.uci to if (it.uci == l(p).firstOrNull()) .7f else .5f }
    }
    private fun table(fen: String, j: Judge?): Sim { val s = Sim(NewGame(two = true, help = HelpChoice.ALLIES, clock = false).build(Rules(), Random(1)), FallbackEngine(Random(1)), 5, Rules(), latency = 200)
        s.judge2 = j; s.dg.game.newGame(fen); s.board = fen.substringBefore(' '); s.step(3000); s.dg.hands.getValue(W).restore(listOf(CardType.LOOSE_PIECES, CardType.TREASURE_CHEST), 5); s.step(400); return s }
    private fun Sim.lit(st: Status) = dg.marks.filter { it.color == st.color }.map { it.to }.toSet()

    @Test fun theCardPointsAtWhatAForkWins() {
        val s = table(fork, Told(mapOf("r3k3/8/8/3N4/8/8/8/4K3 w" to listOf("d5c7", "e8d7", "c7a8", "d7c6")))); assertTrue(s.dg.playCard(W, 0)); s.step(5000)
        assertEquals(setOf("a8"), s.lit(Status.LOOSE_HIS)); assertTrue("only which piece, not how", s.dg.marks.all { it.from == null }); assertEquals("loose_black", s.dg.task()!!.msg.key)
        val old = table(fork, null); assertTrue(old.dg.playCard(W, 0)); old.step(5000); assertEquals("counting alone sees nothing", "loose_none_back", old.dg.task()!!.msg.key)
    }
    /** Nothing loose: the gem comes back, once; a move taken back gives the card and no second gem. */
    @Test fun nothingLooseCostsNothing() {
        val fen = "4k3/p7/8/8/8/8/P7/4K3 w - - 0 1"; val s = table(fen, Told(emptyMap())); val gems = s.dg.hands.getValue(W).mana; assertTrue(s.dg.playCard(W, 0)); assertEquals(gems - 1, s.dg.hands.getValue(W).mana); s.step(5000)
        assertEquals("loose_none_back", s.dg.task()!!.msg.key); assertEquals(gems, s.dg.hands.getValue(W).mana); assertFalse(CardType.LOOSE_PIECES in s.dg.hands.getValue(W).cards)
        val was = s.board; val m = s.dg.game.position.move("a2a3")!!; s.board = m.placementAfter; s.step(4000); assertEquals(1, s.dg.pliesPlayed); s.dg.takeBackButton(1); s.board = was; s.step(3000)
        assertTrue(CardType.LOOSE_PIECES in s.dg.hands.getValue(W).cards); assertEquals(gems, s.dg.hands.getValue(W).mana)
        val f = table(fork, Told(mapOf("r3k3/8/8/3N4/8/8/8/4K3 w" to listOf("d5c7", "e8d7", "c7a8", "d7c6")))); assertTrue(f.dg.playCard(W, 0)); f.step(5000); assertEquals("something to show: paid", gems - 1, f.dg.hands.getValue(W).mana)
    }
    /** A pawn that may be taken, but should not be: dark. */
    @Test fun whatIsBetterLeftAloneStaysDark() {
        val fen = "4k3/8/8/3p4/8/8/8/3QK3 w - - 0 1"; val s = table(fen, Told(mapOf("4k3/8/8/3p4/8/8/8/3QK3 w" to listOf("d1h5")))); assertTrue(s.dg.playCard(W, 0)); s.step(5000)
        assertEquals(emptySet<String>(), s.lit(Status.LOOSE_HIS)); val old = table(fen, null); assertTrue(old.dg.playCard(W, 0)); old.step(5000); assertEquals(setOf("d5"), old.lit(Status.LOOSE_HIS))
    }

    /** The Shield's grades with the real one: right, and the same every time (1.e4 e5 2.Nf3 Nc6). */
    @Test fun theGradesOfTheShield() {
        val f = File(System.getProperty("user.home"), ".cache/evo-sf11/sf/src/stockfish"); assumeTrue(f.canExecute()); val rules = Rules()
        val p = ChessPosition.fromFen("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3")
        fun grade(uci: String): Pair<Int, Float> { val (top, mine) = Judge.compare(p, p.move(uci)!!, rules.shieldNodes) { val pr = ProcessBuilder(f.path).redirectErrorStream(true).start()
            Stockfish("sf", pr.outputStream.bufferedWriter(), pr.inputStream.bufferedReader(), mapOf("Hash" to "16", "Threads" to "1"), pr::destroy) }!!; return rules.shieldGrades.count { top - mine >= it } to top - mine }
        val l = listOf("a2a4", "h2h4", "f3e5", "f1b5").associateWith(::grade); println("SHIELD $l")
        assertTrue("a4 is no mistake", l.getValue("a2a4").first <= 1); 
        // On the border: Stockfish 11 says 0.08 to 0.12 however long it looks, Stockfish 19 says 0.05.
        assertTrue("h4 is no big mistake", l.getValue("h2h4").first <= 2); assertEquals("a knight for a pawn", 3, l.getValue("f3e5").first); assertEquals("the Spanish", 0, l.getValue("f1b5").first)
        repeat(2) { for ((u, g) in l) assertEquals("$u again", g, grade(u)) }
    }

    /** The real one, where it is there. */
    @Test fun realStockfish() {
        val f = File(System.getProperty("user.home"), ".cache/evo-sf11/sf/src/stockfish"); assumeTrue(f.canExecute())
        val pr = ProcessBuilder(f.path).redirectErrorStream(true).start()
        Stockfish("sf", pr.outputStream.bufferedWriter(), pr.inputStream.bufferedReader(), mapOf("Hash" to "16", "Threads" to "1"), pr::destroy).use { j ->
            fun his(fen: String) = Loose.of(j, ChessPosition.fromFen(fen), W).his.map { it.square }
            fun yours(fen: String) = Loose.of(j, ChessPosition.fromFen(fen), W).yours.map { it.square }
            assertEquals("fork", listOf("a8"), his(fork))
            assertEquals("the other side threatens the fork", listOf("a1"), yours("4k3/8/8/8/3n4/8/8/R3K3 w - - 0 1"))
            assertEquals("a pinned knight, attacked by a pawn next", listOf("c6"), his("4k3/3p4/2n5/1B1P4/8/8/8/4K3 w - - 0 1"))
            assertEquals("nothing at the start", emptyList<String>(), his("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"))
            val t = System.nanoTime(); repeat(5) { Loose.of(j, ChessPosition.fromFen("r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"), W) }; println("LOOSE ms ${(System.nanoTime() - t) / 5_000_000}")
        }
    }
}
