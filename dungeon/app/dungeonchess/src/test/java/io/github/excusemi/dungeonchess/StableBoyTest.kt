package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Stable Boy on the owner's board (0.6.1): every sleeping piece shows its own squares, one piece at a time. */
class StableBoyTest {
    private val fen = "r1bqkb1r/ppp2ppp/2n2n2/3p4/3P4/2N2N2/PPP2PPP/R1BQKB1R w KQkq - 4 5"
    private fun table(fen: String): Sim {
        val s = Sim(NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1)), FallbackEngine(Random(1)), 3, latency = 100)
        s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(2500)
        s.dg.hands.getValue(PieceColor.WHITE).restore(listOf(CardType.STABLE_BOY), 5); assertTrue(s.dg.playCard(PieceColor.WHITE, 0)); s.step(1200)
        return s
    }
    private fun Sim.lit() = dg.marks.associate { it.to to it.color }

    @Test fun bothBishopsGetTheirSquares() {
        val w = CardAnswers(ChessPosition.fromFen(fen), PieceColor.WHITE).work().wakes.toMap()
        assertEquals(setOf("c1", "f1"), w.keys)
        assertTrue("$w", w.getValue("c1").containsAll(listOf("d2", "f4", "g5"))); assertTrue(w.values.flatten().none { it == "a6" || it == "h6" })
        for ((sq, to) in w) assertTrue(ChessPosition.fromFen(fen).legalMoves.map { it.from + it.to }.containsAll(to.map { sq + it }))
    }

    @Test fun oneAtATimeEachInItsOwnColour() {
        val s = table(fen); val w = CardAnswers(ChessPosition.fromFen(fen), PieceColor.WHITE).work().wakes
        assertEquals(Msg("res_stable_boy", Pieces(listOf('b' to "c1", 'b' to "f1"), dots = true)).toString(), s.dg.noteFor(PieceColor.WHITE, s.time).toString())
        val seen = LinkedHashSet<Map<String, Int>>(); repeat(50) { s.step(200); seen += s.lit() }
        assertEquals("two pictures, round and round", 2, seen.size)
        for ((i, p) in w.withIndex()) assertTrue("$p in $seen", (mapOf(p.first to Colors.sleeper(i)) + p.second.associateWith { Colors.wake(i) }) in seen)
        // In the hand: its own squares, for as long as it is up.
        for ((i, p) in w.withIndex()) {
            s.board = s.without(BoardFen.boardOnly(fen), p.first); s.step(800)
            repeat(30) { s.step(200); for (sq in p.second) assertEquals("${p.first} $sq", Colors.wake(i), s.dg.frame(s.time).colors[BoardFen.index(sq)]) }
            s.board = BoardFen.boardOnly(fen); s.step(1000)
        }
    }

    @Test fun oneSleeperStaysOn() {
        val s = table("r1bqkb1r/ppp2ppp/2n2n2/3p4/3P1B2/2NB4/PPP2PPP/R2QK1NR w KQkq - 4 5")
        assertEquals("res_stable_boy_1", s.dg.noteFor(PieceColor.WHITE, s.time)!!.key); val was = s.dg.marks; s.step(9000); assertTrue(was === s.dg.marks)
    }

    @Test fun threeColoursThatDoNotMeanDanger() {
        val all = (0..2).flatMap { listOf(Colors.sleeper(it), Colors.wake(it)) }
        assertEquals(6, all.toSet().size); assertEquals(3, Colors.DOTS.size); assertTrue(all.all { Status.of(it)!!.same == Status.SLEEPER })
        assertTrue("no red", all.none { it shr 16 > 0xF0 && (it shr 8 and 255) < 0x80 })
    }
}
