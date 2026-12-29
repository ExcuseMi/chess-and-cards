package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Poe plays boldly and Sky calmly, both only with moves the network itself finds reasonable (strength and habits: measured outside the tests). */
class StyleTest {
    private fun likes(fen: String, uci: String) = ChessPosition.fromFen(fen).let { p -> Style.entries.map { it.likes(p, p.move(uci)!!) } }

    @Test fun whatEachLikes() {
        val italian = "r1bqk1nr/pppp1ppp/2n5/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"
        likes(italian, "e1g1").let { (bold, calm) -> assertTrue("castling $bold $calm", calm > 1f && bold <= 0f) }
        likes(italian, "b1c3").let { (bold, calm) -> assertTrue("development $bold $calm", calm > bold) }
        likes("4k3/8/8/8/8/8/3PP3/3QK3 w - - 0 1", "d1a4").let { (bold, calm) -> assertTrue("a check $bold $calm", bold > 0.9f && calm < 0f) }
        likes("rnbqkb1r/ppp1pppp/5n2/3p4/4P3/2N5/PPPP1PPP/R1BQKBNR w KQkq - 0 3", "e4e5").let { (bold, calm) -> assertTrue("a pawn goes on $bold $calm", bold > 0.8f && calm < 0f) }
    }

    @Test fun aPieceForNothingIsNoStyle() {
        // The bishop on f7 is only given away, the queen on d5 too.
        assertEquals(listOf(0f, 0f), likes("r1bqk1nr/pppp1ppp/2n5/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4", "c4f7"))
        assertEquals("mate needs no taste", listOf(0f, 0f), likes("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", "d1d8"))
    }

    @Test fun onlyAmongReasonableMoves() {
        val p = ChessPosition.fromFen("r1bqk1nr/pppp1ppp/2n5/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"); fun m(u: String) = p.move(u)!!
        fun share(s: Style, castles: Float): Float { val a = Analysis(listOf(m("d2d3") to 1f - castles, m("e1g1") to castles), floatArrayOf(0f, 1f, 0f)); val r = Random(5); return (1..4000).count { s.choose(p, a, r)!!.castle } / 4000f }
        assertTrue("Sky castles more often", share(Style.CALM, 0.3f) > 0.45f); assertTrue("Poe does not", share(Style.BOLD, 0.3f) < 0.36f)
        assertTrue("what the network hardly considers stays rare", share(Style.CALM, 0.02f) < 0.035f)
        assertNull(Style.CALM.choose(p, Analysis(emptyList(), floatArrayOf(0f, 1f, 0f)), Random(1)))
    }

    @Test fun poeIsBoldAndSkyIsCalm() {
        val set = NewGame(level = 1600).build(Rules(), Random(1)).copy(first = 0)
        assertEquals(Style.BOLD, Style.of(set.turn(1))); assertEquals(Style.CALM, Style.of(set.turn(21))); assertNull("the others play plainly", Style.of(NewGame(level = 1500).build(Rules(), Random(1)).turn(1)))
    }
}
