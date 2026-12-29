package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Putting the pieces back, one kind at a time. */
class SetupGuideTest {
    private val start = SetupGuide.START
    private val empty = "8/8/8/8/8/8/8/8"
    private var t = 0L
    private fun SetupGuide.see(p: String, ms: Long = 1000): SetupGuide.Step { read(p, t); read(p, t + 200); t += ms; tick(t); return step }
    private fun put(p: String, vararg s: Pair<String, Char>): String { val b = BoardFen.expand(p)!!; for ((sq, c) in s) b[BoardFen.index(sq)] = c; return BoardFen.compress(b) }
    private fun SetupGuide.on(c: Int) = lights().withIndex().filter { it.value == c }.map { BoardFen.square(it.index) }.toSet()

    @Test fun fromAnEmptyBoardInOrder() {
        val g = SetupGuide(); var b = empty; val goal = BoardFen.expand(start)!!
        val kinds = StringBuilder()
        var s = g.see(b)
        assertEquals(4, s.left); assertEquals("setup_r", s.key)
        assertEquals("four blue lights", setOf("a1", "h1", "a8", "h8"), g.on(SetupGuide.MISSING))
        while (!s.done) {
            if (kinds.isEmpty() || kinds.last() != s.kind) kinds.append(s.kind)
            val i = s.put.first(); val n = s.left
            b = put(b, BoardFen.square(i) to goal[i])
            s = g.see(b)
            assertTrue("a right piece puts its light out", i !in s.put && (s.left == n - 1 || s.left > 0 || s.done))
        }
        assertEquals("rnbqkp", kinds.toString()); assertEquals("setup_ready", s.key)
        assertTrue(g.lights().all { it == 0 })
    }

    @Test fun fromAnEndPosition() {
        // Mate with few pieces: the rooks that stand elsewhere are white, a promoted extra queen goes off at the end.
        val end = "3R2k1/5ppp/8/8/8/2Q5/5PPP/Q5K1"
        val g = SetupGuide(); var s = g.see(end)
        assertEquals('r', s.kind); assertEquals(listOf("d8"), s.lift.map(BoardFen::square)); assertEquals(listOf("a1"), s.wrong.map(BoardFen::square))
        assertEquals(setOf("a1"), g.on(SetupGuide.WRONG)); assertEquals(setOf("h1", "a8", "h8"), g.on(SetupGuide.MISSING)); assertEquals(setOf("d8"), g.on(SetupGuide.LIFT)); assertEquals("setup_move", s.line(true)); assertEquals("setup_r", s.line(false))
        s = g.see(put(start, "c3" to 'Q'))
        assertNull(s.kind); assertEquals("setup_extra", s.key); assertEquals(1, s.left); assertEquals(setOf("c3"), g.on(SetupGuide.EXTRA))
        assertTrue(g.see(start).done)
    }

    @Test fun anyOrderCounts() {
        val g = SetupGuide(); g.see(empty)
        var s = g.see("8/pppppppp/8/8/8/8/PPPPPPPP/8")
        assertEquals("pawns first is fine", 'r', s.kind); assertEquals(4, s.left)
        s = g.see("r1bqkb1r/pppppppp/8/8/8/8/PPPPPPPP/R1BQKB1R")
        assertEquals("only the knights are left", 'n', s.kind); assertEquals(4, s.left)
        assertTrue(g.see(start).done)
    }

    @Test fun saysWhatIsMixedUp() {
        val g = SetupGuide()
        assertEquals("setup_royals_w", g.see("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKQBNR").key)
        assertEquals(setOf("d1", "e1"), g.on(SetupGuide.WRONG) + g.on(SetupGuide.LIFT))
        assertEquals("setup_royals_b", g.see("rnbkqbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR").key)
        assertEquals("setup_royals", g.see("rnbkqbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKQBNR").key)
        assertEquals("the armies", "setup_sides", g.see("RNBQKBNR/PPPPPPPP/8/8/8/8/pppppppp/rnbqkbnr").key)
        assertEquals("the board turned", "setup_sides", g.see("RNBKQBNR/PPPPPPPP/8/8/8/8/pppppppp/rnbkqbnr").key)
        assertTrue(g.see(start).done)
    }

    @Test fun aHandOverTheBoardDoesNotMakeItJump() {
        val g = SetupGuide(); val rooks = "r6r/8/8/8/8/8/8/R6R"
        assertEquals('n', g.see(rooks).kind)
        // Two readings without the rooks, half a second: still the knights.
        g.read("7r/8/8/8/8/8/8/7R", t); g.read("7r/8/8/8/8/8/8/7R", t + 200); g.tick(t + 500)
        assertEquals('n', g.step.kind); assertEquals(4, g.step.left)
        assertEquals('n', g.see(rooks).kind)
        // A piece lifted from the full board for a moment: never "take the others off" with nothing to take.
        val full = SetupGuide(); full.see(start); val lifted = start.replaceFirst('R', '1')
        full.read(lifted, t); full.read(lifted, t + 200); assertFalse(full.step.done); assertTrue(full.step.key != "setup_extra")
        // Really taken away: then it asks for it again.
        assertEquals('r', g.see("7r/8/8/8/8/8/8/R6R", 1500).kind)
    }

    @Test fun aContinuedGame() {
        val g = SetupGuide("r3k2r/8/8/8/8/8/8/4K3")
        assertEquals("setup_any_r", g.see(empty).key); assertEquals(2, g.step.left)
        assertEquals("setup_any_k", g.see("r6r/8/8/8/8/8/8/8").key)
        assertTrue(g.see("r3k2r/8/8/8/8/8/8/4K3").done)
    }

    private val dull = FallbackEngine(kotlin.random.Random(1))

    @Test fun afterTheEndOnlyWhenSomebodyStarts() {
        val s = Sim(GameSetup(PlayerSetup(), PlayerSetup()), dull, 1); s.step(3000)
        s.dg.resign(io.github.excusemi.evo.chesscore.PieceColor.WHITE); s.step(1000)
        val dg = s.dg
        fun see(p: String) { repeat(3) { dg.onPlacement(p, s.time); s.step(400) } }
        val result = dg.frame(s.time).colors.toList()
        assertTrue(result.any { it != 0 })
        s.board = empty; see(empty)
        assertNull("clearing the board changes nothing", dg.guide); assertEquals(result, dg.frame(s.time).colors.toList())
        see("8/8/8/8/8/8/8/R6R"); assertNull(dg.guide)
        s.board = "r7/8/8/8/8/8/8/R6R"; see(s.board)
        assertEquals("three pieces at home: help", 'r', dg.guide?.step?.kind); assertEquals(1, dg.guide!!.step.left)
        val h8 = dg.frame(s.time).colors[BoardFen.index("h8")]; assertEquals(SetupGuide.MISSING, h8)
        val over = dg.ended
        s.board = start; see(start)
        assertTrue(dg.guide!!.step.done); assertTrue("no new game by itself", dg.ended === over)
        assertEquals("one happy sound", 2, s.events.count { it.e.id == Ev.SETUP_DONE })
        s.step(2000); assertTrue("dark", dg.frame(s.time).colors.all { it == 0 })
        // Back to the result, and the button.
        dg.setPieces(s.time, on = false); assertNull(dg.guide); assertFalse(dg.frame(s.time).colors.all { it == 0 })
        dg.setPieces(s.time); assertTrue(dg.guide!!.step.done)
    }

    /** Every right piece has the soft green, whatever the order; never where nothing belongs; the other lights go before it. */
    private fun SetupGuide.check(b: String, target: String) {
        val now = BoardFen.expand(b)!!; val goal = BoardFen.expand(target)!!; val c = lights()
        if (step.done) { assertTrue(c.all { it == 0 }); return }
        for (i in 0 until 64) { val right = goal[i] != ' ' && now[i] == goal[i]
            assertEquals("${BoardFen.square(i)} in $b", right, c[i] == SetupGuide.RIGHT)
            if (i in step.put) assertTrue(c[i] == SetupGuide.MISSING || c[i] == SetupGuide.WRONG) }
    }

    @Test fun greenInAnyOrder() {
        var most = 0
        for ((n, target) in listOf(start, start, "r1bq1rk1/ppp2ppp/2np1n2/2b1p3/2B1P3/2NP1N2/PPP2PPP/R1BQ1RK1", "8/5k2/8/3KQ3/8/8/p7/8").withIndex()) {
            val g = SetupGuide(target); g.see(empty); assertTrue(g.on(SetupGuide.RIGHT).isEmpty()); val goal = BoardFen.expand(target)!!; var b = empty
            for (i in (0 until 64).filter { goal[it] != ' ' }.shuffled(kotlin.random.Random(n))) { b = put(b, BoardFen.square(i) to goal[i]); g.see(b); g.check(b, target); most = maxOf(most, g.lights().count { it != 0 }) }
            assertTrue(g.step.done)
        }
        assertTrue("$most", most <= 32); println("most LEDs while setting up: $most")
    }

    @Test fun greenWhenItComesAndDarkWhenItGoes() {
        val g = SetupGuide(); g.see(empty); val b = put(empty, "e2" to 'P'); val e2 = BoardFen.index("e2")
        g.read(b, t); g.read(b, t + 100); assertEquals(SetupGuide.RIGHT, g.lights()[e2])
        // A hand over the board: nothing changes. Really taken away: dark, no light of its own yet (the rooks are asked for).
        t += 2000; g.read(empty, t); g.read(empty, t + 100); assertEquals(SetupGuide.RIGHT, g.lights()[e2]); g.read(b, t + 500); g.read(b, t + 600); assertEquals(SetupGuide.RIGHT, g.lights()[e2])
        t += 2000; g.see(empty); assertEquals(0, g.lights()[e2])
    }

    @Test fun swappedRoyalsAreNotGreen() {
        val g = SetupGuide(); val b = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKQBNR"; g.see(b); g.check(b, start); assertEquals("setup_royals_w", g.step.key); assertEquals(30, g.on(SetupGuide.RIGHT).size)
    }
}
