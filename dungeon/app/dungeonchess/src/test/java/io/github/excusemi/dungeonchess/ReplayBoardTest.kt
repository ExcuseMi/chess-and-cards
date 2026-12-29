package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Assert.*
import org.junit.Test

/** The real board beside Look back: calm until asked (REPLAY.md). */
class ReplayBoardTest {
    private val b = ReplayBoard(); private var t = 1000L; private val moves = "e2e4 e7e5 g1f3 b8c6 f1c4 g8f6 d2d3 f8c5 c2c3 d7d6 b1d2 a7a6".split(' ')
    private val pos = moves.runningFold(ChessPosition.START) { p, u -> p.play(p.move(u)!!) }
    private fun stand(p: String) = repeat(8) { t += 200; b.read(p, t) }
    private fun lit(ms: Int = 3000): Set<String> { val s = HashSet<String>(); repeat(ms / 50) { t += 50; b.lights(t).forEachIndexed { i, c -> if (c != 0) s += BoardFen.square(i) } }; return s }
    private fun go(n: Int, from: Int) = b.shown(pos[n].fen, if (n == from + 1) pos[from].move(moves[from]) else null)

    @Test fun scrollingAndMovingPiecesLightNothing() {
        stand(SetupGuide.START); for (k in 0 until 40) { go((k + 1) % 12, k % 12); assertEquals(emptySet<String>(), lit(300)) }
        for (p in pos) { stand(p.placement); assertEquals(emptySet<String>(), lit(300)) }; assertFalse(b.on)
    }

    @Test fun onlyAfterATapThenStepByStep() {
        stand(SetupGuide.START); go(4, 3); b.help(pos[4].placement, t); assertEquals(ReplayBoard.Is.PUT, b.now); assertTrue(lit().isNotEmpty()); assertNotNull(b.step)
        stand(pos[4].placement); assertEquals(ReplayBoard.Is.RIGHT, b.now); assertNull(b.step); lit(); assertEquals("calm", emptySet<String>(), lit())
        // One step on: that move alone.
        go(5, 4); assertEquals(setOf("f1", "c4"), lit()); stand(pos[5].placement); assertEquals(ReplayBoard.Is.RIGHT, b.now); assertEquals(emptySet<String>(), lit())
        // A piece taken up while it stands right: nothing.
        stand(pos[3].placement); assertEquals(emptySet<String>(), lit())
        // Any other step, or one more while the last one is not made yet, stops it.
        go(3, 5); assertFalse(b.on); assertEquals(emptySet<String>(), lit())
        stand(pos[4].placement); b.help(pos[4].placement, t); stand(pos[4].placement); lit(); go(5, 4); go(6, 5); assertFalse(b.on); assertEquals(emptySet<String>(), lit())
        b.help(pos[8].placement, t); go(9, 8); assertFalse("while the pieces are put up", b.on); b.help(pos[8].placement, t); b.stop(); assertEquals(emptySet<String>(), lit())
        // The same position again (the plate was filled in): it goes on.
        b.help(pos[8].placement, t); b.shown(pos[8].fen, null); assertTrue(b.on)
    }
}
