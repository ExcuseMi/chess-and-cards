package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The reason with a hint: only what the rules prove (dungeon/LEARN-WHY.md). */
class WhyTest {
    /** After the game only what really decides: a check, a threat or a better square does not explain a big mistake. */
    @Test fun onlyStrongReasonsInReview() {
        for (w in listOf("why:mate", "why:mate_two", "why:take:q", "why:back", "why:fork", "why:pin:n", "why:save:r")) assertEquals(w, Why.strong(w))
        for (w in listOf("why:check", "why:threat:n", "why:place:n", "", null)) assertNull(w, Why.strong(w))
        assertTrue("the reason first, also without room for two lines", "if (use == null || !room && reason.isNotEmpty()) View.GONE" in java.io.File("src/main/java/io/github/excusemi/dungeonchess/ReplayActivity.kt").readText())
    }

    private fun why(fen: String, uci: String, taken: String? = null) = ChessPosition.fromFen(fen).let { p -> Why.of(p, p.move(uci)!!, taken) }

    @Test fun everyReason() {
        assertEquals("why:mate", why("6k1/5ppp/8/8/8/8/8/R3K3 w Q - 0 1", "a1a8"))
        assertEquals("why:mate_two", why("8/7k/R7/8/8/8/8/1R2K3 w - - 0 1", "b1b7"))
        assertEquals("why:take:n", why("4k3/8/8/3n4/8/8/8/3RK3 w - - 0 1", "d1d5"))
        assertEquals("only taking back", "why:back", why("4k3/8/8/3n4/8/8/8/3RK3 w - - 0 1", "d1d5", "d5"))
        assertEquals("why:fork", why("r3k3/8/8/3N4/8/8/8/4K3 w - - 0 1", "d5c7"))
        assertEquals("why:pin:n", why("4k3/8/2n5/8/8/8/8/4KB2 w - - 0 1", "f1b5"))
        assertEquals("why:save:n", why("4k3/8/8/2p5/3N4/8/8/4K3 w - - 0 1", "d4b3"))
        assertEquals("why:check", why("4k3/8/8/8/8/8/8/R3K3 w Q - 0 1", "a1a8"))
        assertEquals("why:threat:r", why("4k3/8/1r6/8/8/8/8/2B1K3 w - - 0 1", "c1e3"))
        assertEquals("why:place:n", why("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", "g1f3"))
    }
    /** Nothing to prove, or the move loses something: it says nothing. */
    @Test fun noReasonIsNoReason() {
        assertNull(why("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", "a2a3"))
        assertNull("the queen is lost", why("4k3/8/2p5/3p4/8/8/8/3QK3 w - - 0 1", "d1d5"))
    }
    @Test fun oneOfThreeWordsForHisMove() {
        fun word(fen: String, uci: String) = ChessPosition.fromFen(fen).let { p -> Why.word(p, p.move(uci)!!) }
        assertEquals("word_check", word("4k3/8/8/8/8/8/8/R3K3 w Q - 0 1", "a1a8")); assertEquals("word_take", word("4k3/8/8/3n4/8/8/8/3RK3 w - - 0 1", "d1d5"))
        assertEquals("word_threat", word("4k3/8/1r6/8/8/8/8/2B1K3 w - - 0 1", "c1e3")); assertNull(word("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", "g1f3"))
    }
    @Test fun everyReasonIsASentence() {
        for (dir in listOf("values", "values-nl")) { val r = File("src/main/res/$dir").listFiles()!!.filter { it.name.endsWith("strings.xml") }.flatMap { f -> Regex("<string name=\"([a-z0-9_]+)\"[^>]*>(.*?)</string>").findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2] } }.toMap()
            for (k in Why.KINDS) { val t = MsgText.text(Msg("why_yes", "why:$k:n")) { r[it] }; assertNotNull(t); assertTrue(t, "%" !in t && "[" !in t && "_" !in t && t.any { it in '\uE011'..'\uE017' || it == '\uE021' } && '\uE011' !in Dots.plain(t)) } }
    }
}
