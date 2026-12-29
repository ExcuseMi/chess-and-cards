package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test

/** Three moments from the owner's log of 0.11.0 (2026-12-28), where he saw the board flicker: how many pictures go to it now. That the Evo is calm with this only the Evo can show. */
class CalmBoardTest {
    /** The pictures that go to the board, offered every 100 ms as the pages do, with the pieces repeated every 200 ms as [BoardLink] does. */
    private class Sent { val g = LedGate(); val all = ArrayList<Triple<Long, Int, String>>(); fun put(f: LedFrame?, t: Long) { if (f != null) all += Triple(t, f.lit.size, g.kind) }
        val lit get() = all.count { it.second > 0 }; fun n(kind: String) = all.count { it.third == kind } }
    private fun run(ms: Long, pieces: (Long) -> String, read: (String, Long) -> Unit, lights: (Long) -> IntArray): Sent {
        val s = Sent(); var last: String? = null
        for (t in 0..ms step 10) { val p = pieces(t); if (p != last || t % 200 == 0L) { if (last != null && p != last) s.g.touched(t); last = p; read(p, t) }
            s.put(if (t % 100 == 0L) s.g.offer(LedFrame(lights(t)), t) else if (s.g.wait(t) == 0L) s.g.flush(t) else null, t) }
        return s
    }

    /** 19:10:02: from a game to the page for a new one and home again. It was 33, 32, 33 lit squares in 1.4 s. */
    @Test fun passingThePageForANewGame() {
        val e4 = "rnbqkbnr/pppp1ppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR"; val u = SetupLights()
        val s = run(60_000, { e4 }, { p, t -> u.read(p, t, true) }, u::lights); assertEquals(0, s.lit); assertNotNull("the line on the screen", u.step)
        // Pieces moved on another page do not count, nor does coming back; one that moves here does.
        u.read(SetupGuide.START, 70_000, false); u.read(SetupGuide.START, 70_200, false); u.arrive(); for (k in 1..5) u.read(SetupGuide.START, 71_000L + k * 200, true); assertFalse(u.on)
        u.read(e4, 73_000, true); assertFalse("one reading is no move", u.on); u.read(e4, 73_200, true); assertTrue(u.on); assertTrue(u.lights(75_000).any { it != 0 })
        u.arrive(); assertTrue(u.lights(76_000).all { it == 0 }); u.forget(); for (k in 0..3) u.read(e4, 77_000L + k * 200, true); assertFalse(u.on)
    }

    /** 19:07:09 to 19:07:58: the pieces back after mate, in the times they really came. It was 108 lit pictures, 31 of them only because a piece moved. */
    @Test fun puttingThePiecesBack() {
        val at = PUT.trim().lines().map { it.trim().split(' ').let { (t, p) -> t.toLong() to p } }; val g = SetupGuide()
        val s = run(60_000, { t -> at.last { it.first <= t }.second }, g::read) { t -> g.tick(t); g.lights() }
        val moved = at.size - 1; val new = s.n("change") + s.n("touched"); println("putting back: $moved piece changes, ${s.n("change")} changed, ${s.n("touched")} touched, ${s.n("again")} again; lit ${s.lit}")
        assertTrue("$new pictures for $moved changes", new <= moved + 1)
        // While nobody moves a piece: only the same one again, every two seconds.
        for ((a, b) in at.zipWithNext()) { val still = s.all.count { it.first > a.first + 1300 && it.first < b.first && it.third != "again" }; assertEquals("after ${a.first}", 0, still) }
        assertTrue(g.step.done); assertEquals(0, s.all.last().second)
    }

    /** 19:07:58 and 19:09:40: the wave ran after setting up and again at the start. Now once, when the game begins, and not in a game that goes on. */
    @Test fun theWaveRunsOnce() {
        val s = Sim(GameSetup(PlayerSetup(), PlayerSetup()), FallbackEngine(kotlin.random.Random(1)), 1); var full = 0; s.onStep = { t -> if (s.dg.frame(t).colors.any { it == Colors.BETTER }) full++ }
        s.step(4000); assertTrue("at the start", full > 0); s.dg.resign(PieceColor.WHITE); s.step(20_000); full = 0
        for (p in listOf("8/8/8/8/8/8/8/8", "r6r/8/8/8/8/8/8/R6R", SetupGuide.START)) { s.board = p; repeat(4) { s.dg.onPlacement(p, s.time); s.step(400) } }
        assertTrue(s.dg.guide!!.step.done); s.step(3000); assertEquals("after setting up", 0, full)
    }

    private companion object { const val PUT = """
        0 5R2/p1k1QR2/1pp5/8/1P4p1/P7/2P3PP/7K
        3609 5R2/p1k1QR2/1pp5/8/6p1/8/P1P3PP/7K
        3730 5R2/p1k1QR2/1pp5/8/6p1/8/PPP3PP/7K
        7581 3q1R2/p1k1QR2/1pp5/8/6p1/8/PPP3PP/7K
        8038 3q1R2/p3QR2/1pp5/8/6p1/8/PPP3PP/7K
        8649 3qkR2/p3QR2/1pp5/8/6p1/8/PPP3PP/7K
        9727 3qkR2/p4R2/1pp5/8/6p1/8/PPP3PP/7K
        9822 3qkR2/p7/1pp5/8/6p1/8/PPP3PP/7K
        10800 3qkR2/p7/1pp5/8/6p1/8/PPP3PP/4R2K
        10894 3qkR2/p7/1pp5/8/6p1/8/PPP3PP/7K
        11505 3qkR2/p7/1pp5/8/6p1/8/PPP3PP/8
        11611 3qkR2/p7/1pp5/8/6p1/8/PPP3PP/4K3
        13653 3qkR2/p7/1pp5/8/6p1/8/PPP3PP/4K2R
        15178 3qkR2/p7/1pp5/8/6p1/8/PPP3PP/3QK2R
        17929 3qk3/p7/1pp5/8/6p1/8/PPP3PP/3QK2R
        19129 3qk3/p7/1pp5/8/6p1/8/PPP3PP/R2QK2R
        20069 3qk3/p7/1pp5/8/6p1/8/PPP3PP/RN1QK2R
        23045 3qk3/p7/1pp5/8/6p1/8/PPP3PP/RNBQK2R
        23382 3qk3/p7/1pp5/8/6p1/8/PPPP2PP/RNBQK2R
        26234 3qk3/p7/1pp5/8/6p1/8/PPPPP1PP/RNBQK2R
        30881 3qk3/p7/1pp5/8/6p1/8/PPPPP1PP/RNBQK1NR
        31338 3qk3/p7/1pp5/8/6p1/8/PPPPP1PP/RNBQKBNR
        33630 3qk3/p7/1pp5/8/6p1/8/PPPPPPPP/RNBQKBNR
        34346 3qk3/p7/1pp5/8/8/8/PPPPPPPP/RNBQKBNR
        35098 3qk3/p6p/1pp5/8/8/8/PPPPPPPP/RNBQKBNR
        36183 3qk3/p1p4p/1p6/8/8/8/PPPPPPPP/RNBQKBNR
        37049 3qk3/p1p4p/8/8/8/8/PPPPPPPP/RNBQKBNR
        37150 3qk3/ppp4p/8/8/8/8/PPPPPPPP/RNBQKBNR
        40522 3qkb2/ppp4p/8/8/8/8/PPPPPPPP/RNBQKBNR
        41753 2bqkb2/ppp4p/8/8/8/8/PPPPPPPP/RNBQKBNR
        44695 2bqkb1r/ppp4p/8/8/8/8/PPPPPPPP/RNBQKBNR
        45720 2bqkb1r/ppp3pp/8/8/8/8/PPPPPPPP/RNBQKBNR
        49426 2bqkbnr/ppp3pp/8/8/8/8/PPPPPPPP/RNBQKBNR
        50289 2bqkbnr/ppp2ppp/8/8/8/8/PPPPPPPP/RNBQKBNR
        52291 2bqkbnr/ppp1pppp/8/8/8/8/PPPPPPPP/RNBQKBNR
        54445 r1bqkbnr/ppp1pppp/8/8/8/8/PPPPPPPP/RNBQKBNR
        55447 rnbqkbnr/ppp1pppp/8/8/8/8/PPPPPPPP/RNBQKBNR
        57464 rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR
""" }
}
