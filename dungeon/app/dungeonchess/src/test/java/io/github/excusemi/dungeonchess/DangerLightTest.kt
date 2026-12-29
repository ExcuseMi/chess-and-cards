package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test

/** A new danger on your turn: your back row red, once. */
class DangerLightTest {
    private val help = Help(ThreatHelp.SENSE, cards = false)
    private fun table(fen: String, threats: ThreatHelp = ThreatHelp.SENSE, seat: Int = 180): Sim {
        val h = help.copy(threats = threats)
        val s = Sim(GameSetup(PlayerSetup(help = h, slot = 1), PlayerSetup(PlayerKind.HUMAN, help = h, slot = 2), blackSeat = seat), FallbackEngine(kotlin.random.Random(1)), 3, latency = 100)
        s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); return s
    }
    private fun Sim.row(rank: Int) = ('a'..'h').all { dg.frame(time).colors[BoardFen.index("$it$rank")] == Status.DANGER_ROW.color }
    private fun Sim.any() = dg.frame(time).colors.any { it == Status.DANGER_ROW.color }
    private fun Sim.purple() = dg.frame(time).colors.any { it != 0 && it and 0xFF == 0xFF && it shr 16 and 0xFF in 0x60..0x7F }
    private fun Sim.play(uci: String) {
        val m = dg.game.position.move(uci)!!
        board = without(board, m.from); step(800); board = m.placementAfter; step(200)
    }
    /** Steps [ms]; how long the row [rank] was lit, how many times it went on. */
    private fun Sim.watch(rank: Int, ms: Int): Pair<Int, Int> {
        var lit = 0; var times = 0; var was = false
        repeat(ms / 200) { step(200L); val on = row(rank); if (on) lit += 200; if (on && !was) times++; was = on; assertEquals("only a whole row", on, any()); assertFalse("no purple", purple()) }
        return lit to times
    }
    // White's knight on c3 is attacked by the pawn on d4; after 1... it is Black's knight on f6 by the pawn on e5.
    private val white = "rnbqkbnr/ppp1pppp/8/8/3p4/2N4P/PPPPPPP1/R1BQKBNR w KQkq - 0 3"
    private val black = "rnbqkb1r/pppppppp/5n2/4P3/8/8/PPPP1PPP/RNBQKBNR b KQkq - 0 2"

    @Test fun onceForTheRightSide() {
        for (seat in listOf(0, 180)) for ((fen, rank) in listOf(white to 1, black to 8)) {
            val s = table(fen, seat = seat); val (lit, times) = s.watch(rank, 8000)
            assertEquals("$fen", 1, times); assertTrue("$lit ms", lit in 400..800); assertFalse(s.any())
        }
    }

    @Test fun notAgainForTheSameDangerOrAfterATakeBack() {
        val s = table(white); assertEquals(1, s.watch(1, 4000).second)
        s.play("a2a3"); assertEquals("Black is not in danger", 0, s.watch(8, 3000).second)
        s.play("a7a6"); assertEquals("the same knight", 0, s.watch(1, 3000).second)
        s.dg.takeBackButton(1); s.board = s.dg.game.position.placement; s.watch(8, 2000)
        s.play("a7a6"); assertEquals("after a take-back", 0, s.watch(1, 3000).second)
    }

    @Test fun offWithoutThreatsAndWhileLifted() {
        assertEquals(0, table(white, ThreatHelp.OFF).watch(1, 6000).second)
        val s = table(white); while (!s.any()) s.step(200)
        val b = s.board; s.board = s.without(b, "c3"); s.step(700L); assertFalse(s.any())
        s.board = b; assertEquals("it does not come back", 0, s.watch(1, 4000).second)
    }

    @Test fun checkWins() {
        val s = table("rnb1kbnr/pppp1ppp/8/8/3p3q/2N5/PPPPP2P/R1BQKBNR w KQkq - 0 4")
        assertTrue(s.dg.game.position.inCheck); assertEquals(0, s.watch(1, 4000).second)
    }

    @Test fun oneSendOnAndOneOff() {
        val s = table(white); val g = LedGate(); val sent = mutableListOf<Pair<Long, LedFrame>>()
        repeat(240) { s.step(200); val f = LedFrame(Status.animate(s.dg.frame(s.time).colors, s.time)); (g.offer(f, s.time) ?: g.flush(s.time))?.let { sent += s.time to it } }
        val on = sent.filter { it.second.colors.any { c -> c == Status.DANGER_ROW.color } }
        assertEquals("one picture", 1, on.size)
        val off = sent.first { it.first > on[0].first }
        assertTrue("off after ${off.first - on[0].first} ms", off.first - on[0].first in 400..800); assertTrue(off.second.lit.isEmpty())
    }
}
