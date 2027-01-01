package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The words behind a reason (fork, pin, skewer, hanging piece) in the player's own position, and what to look for. */
class IdeaTest {
    private fun idea(fen: String, uci: String): Idea? = ChessPosition.fromFen(fen).let { p -> val m = p.move(uci)!!; Idea.of(p, m, Why.of(p, m)) }
    private fun Idea?.says(name: String, from: String, vararg on: String, king: Boolean = false) { assertNotNull(name, this); assertEquals(name, this!!.name); assertEquals(from, this.from); assertEquals(on.toList(), this.on); assertEquals(king, this.king); assertTrue(text in Idea.TEXTS) }

    @Test fun everyWordKnowsItsPieces() {
        idea("r3k3/8/8/3N4/8/8/8/4K3 w - - 0 1", "d5c7").says("fork", "c7", "e8", "a8", king = true)
        idea("4k3/8/2n5/8/8/8/8/4KB2 w - - 0 1", "f1b5").says("pin", "b5", "c6", "e8", king = true)
        idea("4k3/3q4/8/5n2/8/8/8/4KB2 w - - 0 1", "f1h3").says("pin", "h3", "f5", "d7")
        idea("4k3/8/8/3n4/8/8/8/3RK3 w - - 0 1", "d1d5").says("hanging_piece", "d1", "d5")
    }
    /** The king in front, or a dearer piece; only when the one behind is really won. */
    @Test fun aSkewerIsProven() {
        idea("7r/8/8/4k3/8/8/1K6/2B5 w - - 0 1", "b2b3").let { assertNull(it) }
        idea("7q/8/8/4k3/8/8/K7/2B5 w - - 0 1", "c1b2").says("skewer", "b2", "e5", "h8", king = true)
        idea("7q/pp5p/8/4k3/8/8/P4PPP/2B2RK1 w - - 0 1", "c1b2").says("skewer", "b2", "e5", "h8", king = true)
        val p = ChessPosition.fromFen("7n/6p1/8/4k3/8/8/K7/2B5 w - - 0 1"); assertNotEquals("a pawn stands between", "why:skewer", Why.of(p, p.move("c1b2")!!))
    }
    @Test fun noWordNoPage() {
        assertNull(idea("6k1/5ppp/8/8/8/8/8/R3K3 w Q - 0 1", "a1a8")); val p = ChessPosition.fromFen("4k3/8/8/3n4/8/8/8/3RK3 w - - 0 1"); assertNull(Idea.of(p, p.move("d1d5")!!, null))
        assertNull("protected: no hanging piece", idea("4k3/8/2p5/3q4/8/8/8/3RK3 w - - 0 1", "d1d5"))
    }
    /** The goal says what to look for, never the pattern or the piece. */
    @Test fun theGoalGivesNothingAway() {
        val still = object : Judge { override val name = "still"; override fun close() {}; var reply: String? = null; override fun look(p: ChessPosition, nodes: Int) = Judge.Look(.5f, listOfNotNull(reply?.let(p::move))) }
        fun goal(fen: String, played: String, best: String, reply: String? = null): String { val p = ChessPosition.fromFen(fen); still.reply = reply; return SecondTry(p, p.move(played)!!, p.move(best)!!).goal(still) }
        assertEquals("win", goal("6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1", "a1a2", "a1a8"))
        assertEquals("gain", goal("r3k3/8/8/3N4/8/8/8/4K3 w - - 0 1", "d5e3", "d5c7"))
        assertEquals("king", goal("rnbqkbnr/pppp1ppp/8/4p3/8/5P2/PPPPP1PP/RNBQKBNR w KQkq - 0 2", "g2g4", "a2a3", "d8h4"))
        assertEquals("danger", goal("4k3/8/8/2p5/3N4/8/8/4K3 w - - 0 1", "e1e2", "d4b3", "c5d4"))
        assertEquals("the move itself lost it", "gave", goal("4k3/8/8/6p1/8/5N2/8/4K3 w - - 0 1", "f3h4", "e1e2", "g5h4"))
        assertEquals("look", goal("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", "a2a3", "h2h3"))
        for (d in listOf("values", "values-nl")) { val t = File("src/main/res/$d/end_strings.xml").readText()
            for (k in Idea.TEXTS + listOf("win", "gain", "king", "danger", "gave", "look").map { "learn_goal_$it" }) { val s = Regex("name=\"$k\">(.*?)<").find(t)?.groupValues?.get(1); assertNotNull("$d $k", s); assertFalse("$d $k", '[' in Dots.icons(s!!)) } }
    }
}
