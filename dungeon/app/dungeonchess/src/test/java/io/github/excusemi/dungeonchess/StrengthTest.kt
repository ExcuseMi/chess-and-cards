package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** How a level is played; how strong that is was measured outside the tests (LEVELS.md). */
class StrengthTest {
    @Test fun everyLevelHasItsOwnWay() {
        val all = MaiaLevel.STEPS.map(Strength::of); assertEquals(all.size, all.toSet().size)
        for ((x, y) in all.zipWithNext()) assertTrue("$x $y", y.net >= x.net && y.care <= x.care && y.ahead >= x.ahead)
        assertEquals(Strength.of(600), Strength.of(100)); assertEquals(Strength.of(1400), Strength.of(1450)); assertEquals(Strength.of(2200), Strength.of(2600))
    }

    /** The queen can take a pawn that is covered: the network's first choice here, but not of who looks at the answer. */
    private val p = ChessPosition.fromFen("4k3/2p5/3p4/8/8/8/8/3QK3 w - - 0 1")
    private fun of(q: ChessPosition): Analysis { val l = q.legalMoves
        val m = if (q.fen == p.fen) listOf(p.move("d1d6")!! to 0.6f, p.move("e1e2")!! to 0.4f) else l.map { it to 1f / l.size }.sortedByDescending { it.first.captured != null }
        // Who has the queen expects to win.
        val white = if ('Q' in q.placement) 0.9f else 0.1f; val e = if (q.sideToMove == io.github.excusemi.evo.chesscore.PieceColor.WHITE) white else 1 - white
        return Analysis(m, floatArrayOf(1 - e, 0f, e)) }
    private val always = Strength(2200, 0f, 1f)
    private fun move(s: Strength, plies: Int = 20, late: Boolean = false) = s.choose(p, of(p), plies, Random(3), look = ::of, late = { late })!!.uci

    @Test fun theStrongestLooksAtTheAnswer() {
        assertEquals("d1d6", move(Strength(2200, 0f))); assertEquals("e1e2", move(always))
        assertEquals("no time: the first choice", "d1d6", move(always, late = true))
    }

    @Test fun theBeginningIsDrawn() {
        val s = Strength.of(2200); val r = Random(1); assertEquals(setOf("d1d6", "e1e2"), (1..50).map { s.choose(p, of(p), 0, r, look = ::of)!!.uci }.toSet())
    }

    @Test fun mateIsSeen() {
        val q = ChessPosition.fromFen("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1"); val a = Analysis(listOf(q.move("g1f1")!! to 0.9f, q.move("d1d8")!! to 0.1f), floatArrayOf(0f, 0f, 1f))
        assertEquals("d1d8", always.choose(q, a, 20, Random(1), look = { x -> Analysis(x.legalMoves.map { it to 1f / x.legalMoves.size }, floatArrayOf(0.5f, 0f, 0.5f)) })!!.uci)
    }
}
