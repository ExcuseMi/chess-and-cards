package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** The times of chess apps: minutes + seconds back after a move, and each player his own minutes. */
class ClockTimeTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val two = NewGame(two = true, help = HelpChoice.ALLIES, clock = true, clockMinutes = 15, clockOther = 5, clockBonus = 10)

    @Test fun whatIsWritten() { assertEquals("10+5", ClockTime(10, 5).toString()); assertEquals("15+10 / 5+10", two.time.toString()); assertEquals("against the computer both the same", "15+10", two.copy(two = false).time.toString()) }

    /** The minutes go with the player, on either side, through a rematch and through what is saved. */
    @Test fun theMinutesGoWithThePlayer() {
        val w = two.build(Rules(), Random(1)); assertEquals(15 to 5, w.minutes(true) to w.minutes(false))
        val b = two.copy(side = Side.BLACK).build(Rules(), Random(1)); assertEquals(5 to 15, b.minutes(true) to b.minutes(false))
        assertEquals(5 to 15, w.swapped().let { it.minutes(true) to it.minutes(false) }); assertEquals(w.copy(random = false), w.swapped().swapped())
        for (g in listOf(w, b)) { assertEquals(g, GameSetup.parse(g.toJson().toString())); assertEquals("15+10 / 5+10", NewGame.from(g).time.toString()) }
        assertEquals(two, NewGame.parse(two.toJson().toString()))
        assertEquals("an older game", 0 to 0, GameSetup.parse(GameSetup(clock = true).toJson().toString()).let { it.clockBlack to it.clockBonus })
    }

    @Test fun secondsBackAfterAMove() {
        val s = Sim(two.build(Rules(), Random(1)), FallbackEngine(Random(1)), 3, latency = 100); s.step(3000); val start = s.dg.game.position.placement
        s.board = start; s.step(1500); fun left(c: PieceColor) = s.dg.clockMs.getValue(c)
        fun go(u: String) { val m = s.dg.game.position.move(u)!!; s.board = s.without(s.board, m.from); s.step(400); s.board = m.placementAfter; s.step(2500) }
        val w = left(W); go("e2e4"); assertEquals(1, s.dg.pliesPlayed); assertTrue("${left(W) - w}", left(W) - w in 5000L..10_000L); val b = left(B); assertTrue(b <= 300_000)
        go("e7e5"); assertTrue(left(B) - b in 5000L..10_000L)
        // Taken back: the seconds too.
        val had = left(W); val bb = left(B); s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.step(1500); assertEquals(1, s.dg.pliesPlayed); assertTrue("${left(B) - bb}", left(B) <= bb - 10_000); assertTrue(left(W) <= had)
    }

    @Test fun noHourglassInAQuickGame() {
        assertFalse(two.hourglass); assertTrue(two.copy(clockOther = 0).hourglass); assertFalse(two.copy(clockMinutes = 3, clockOther = 0).hourglass); assertFalse(two.copy(clock = false).hourglass)
        assertFalse(two.build(Rules(), Random(1)).hourglass); assertTrue(two.copy(two = false, clockMinutes = 10).build(Rules(), Random(1)).hourglass)
    }
}
