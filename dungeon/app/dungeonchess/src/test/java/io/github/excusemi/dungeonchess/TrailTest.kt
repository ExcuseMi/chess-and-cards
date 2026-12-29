package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BattleCards
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The light that runs along a move. */
class TrailTest {
    private fun path(from: String, to: String) = Trail.path(from, to).map(BoardFen::square)

    /** Nothing is put down on a piece that is jumped over. */
    @Test fun aJumpLightsOnlyFromAndTo() {
        for (card in listOf(BattleCards.TELEPORT, BattleCards.BUNNY)) {
            val m = ChessMove("$card:a8a6", "a8", "a6", 'r', null, null, castle = false, enPassant = false, fenAfter = "", card = card)
            assertEquals(card, listOf("a8", "a6"), Trail.path(m).map(BoardFen::square))
        }
    }

    @Test fun pathOfEachPiece() {
        assertEquals("rook", listOf("a1", "a2", "a3", "a4", "a5", "a6", "a7", "a8"), path("a1", "a8"))
        assertEquals("rook aside", listOf("h4", "g4", "f4"), path("h4", "f4"))
        assertEquals("bishop", listOf("c1", "d2", "e3", "f4", "g5"), path("c1", "g5"))
        assertEquals("bishop back", listOf("g5", "f4", "e3"), path("g5", "e3"))
        assertEquals("queen", listOf("d8", "e7", "f6", "g5", "h4"), path("d8", "h4"))
        assertEquals("king", listOf("e1", "e2"), path("e1", "e2"))
        assertEquals("castling: the king's way", listOf("e1", "f1", "g1"), path("e1", "g1"))
        assertEquals("castling long", listOf("e8", "d8", "c8"), path("e8", "c8"))
        assertEquals("pawn", listOf("e2", "e3", "e4"), path("e2", "e4"))
        assertEquals("pawn takes", listOf("e4", "d5"), path("e4", "d5"))
        assertEquals("knight: two up, one aside", listOf("g1", "g2", "g3", "f3"), path("g1", "f3"))
        assertEquals("knight: two aside, one down", listOf("d5", "c5", "b5", "b4"), path("d5", "b4"))
    }

    @Test fun runsOnceInFewSteps() {
        for ((a, b) in listOf("a1" to "a8", "e2" to "e4", "g1" to "f3", "e1" to "e2", "a1" to "f6")) {
            val t = Trail(Trail.path(a, b), false, 1000)
            assertTrue("$a$b ${t.lastsMs} ms", t.lastsMs <= 700 && t.steps <= 5)
            assertTrue(t.running(1000 + t.lastsMs - 1)); assertFalse(t.running(1000 + t.lastsMs))
            assertEquals("every square is lit", t.squares.toSet(), (0 until t.steps).flatMap { t.lit(it).keys }.toSet())
            assertEquals("begins", setOf(t.squares.first()), t.lit(0).keys)
            assertEquals("ends", t.squares.last(), t.lit(t.steps - 1).maxByOrNull { it.value and 0xFF }!!.key)
            assertTrue("never too dim to be whole", (0 until t.steps).all { k -> t.lit(k).values.all { it shr 16 >= 255 * 0.4 } })
        }
    }

    private val dull = FallbackEngine(kotlin.random.Random(1))
    private val none = Help(ThreatHelp.OFF, cards = false, eval = EvalMode.OFF, earning = false)
    private fun sim(white: PlayerSetup = PlayerSetup()) = Sim(GameSetup(white, PlayerSetup(help = none)), dull, 2).also { it.step(3000) }

    @Test fun onTheBoardThenAsBefore() {
        val s = sim(PlayerSetup(help = none))
        fun f(t: Long) = s.dg.frame(t).colors
        s.board = s.dg.game.position.move("a2a4")!!.placementAfter
        var seen = setOf<Int>(); var at = 0L
        for (i in 0 until 10) { s.step(200); if (s.dg.trailing(s.time)) { at = s.time; break } }
        assertTrue("started", at > 0)
        for (k in 0..16) seen = seen + f(at + k * 50L).withIndex().filter { it.value != 0 }.map { it.index }
        assertEquals(setOf("a2", "a3", "a4"), seen.map(BoardFen::square).toSet())
        assertTrue("dark again", f(at + 900).all { it == 0 })
    }

    @Test fun aLiftCutsItOff() {
        val s = sim(PlayerSetup(help = none))
        s.board = s.dg.game.position.move("a2a4")!!.placementAfter
        for (i in 0 until 10) { s.step(200); if (s.dg.trailing(s.time)) break }
        assertTrue(s.dg.trailing(s.time))
        // The answer is already in the hand.
        s.dg.game.onBoardFen(s.without(s.board, "e7"), s.time); s.dg.game.onBoardFen(s.without(s.board, "e7"), s.time + 30); s.dg.game.tick(s.time + 60)
        s.board = s.without(s.board, "e7")
        for (i in 0 until 5) { if (s.dg.game.liftedPiece != null) break; s.dg.game.onBoardFen(s.board, s.time + 100 + i * 20L) }
        if (s.dg.game.liftedPiece != null) { s.dg.frame(s.time + 200); assertFalse(s.dg.trailing(s.time + 200)) } else throw AssertionError("not lifted in time")
    }

    @Test fun aCheckIsNotHidden() {
        val s = sim(PlayerSetup(help = none))
        s.dg.game.newGame("4k3/8/8/8/8/8/8/R3K3 w - - 0 1"); s.board = "4k3/8/8/8/8/8/8/R3K3"; s.step(3000)
        s.board = s.dg.game.position.move("a1a8")!!.placementAfter; s.step(1400)
        assertEquals("no trail over a check", false, s.dg.trailing(s.time).also { s.dg.frame(s.time) } && s.dg.trailing(s.time))
    }

    /** A continued game keeps the right to take in passing, with the pawn off the board first or last. */
    @Test fun enPassantAfterContinuing() {
        for (first in listOf(true, false)) {
            val s = Sim(GameSetup(PlayerSetup(help = none), PlayerSetup(help = none)), dull, 1)
            s.dg.game.newGame("4k3/P7/8/3pP3/8/8/8/4K3 w - d6 0 1"); s.board = "4k3/P7/8/3pP3/8/8/8/4K3"; s.step(3000)
            s.board = if (first) "4k3/P7/8/4P3/8/8/8/4K3" else "4k3/P7/3P4/3p4/8/8/8/4K3"; s.step(400)
            s.board = "4k3/P7/3P4/8/8/8/8/4K3"; s.step(3000)
            assertEquals("pawn off first: $first", "4k3/P7/3P4/8/8/8/8/4K3", s.dg.game.position.placement)
        }
    }
}
