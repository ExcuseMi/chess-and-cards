package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.LedFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How often the board gets a new picture: few, and the last one always arrives. */
class LedGateTest {
    private fun one(i: Int, c: Int) = LedFrame(IntArray(64).also { it[i] = c })

    /** Send times over [ms] when somebody offers [f] every 25 ms. */
    private fun sends(ms: Long, quick: Boolean = false, f: (Long) -> LedFrame): List<Pair<Long, LedFrame>> {
        val g = LedGate(); val out = mutableListOf<Pair<Long, LedFrame>>()
        for (t in 0..ms step 25) (g.offer(f(t), t, quick))?.let { out += t to it }
        g.wait(ms)?.takeIf { it <= LedTiming.GAP_MS }?.let { w -> g.flush(ms + w)?.let { out += ms + w to it } }
        return out
    }
    private fun check(name: String, s: List<Pair<Long, LedFrame>>, gap: Long, perSecond: Int) {
        for ((a, b) in s.zipWithNext()) assertTrue("$name gap ${b.first - a.first}", b.first - a.first >= gap)
        for ((t, _) in s) assertTrue("$name: ${s.count { it.first in t until t + 1000 }} in a second", s.count { it.first in t until t + 1000 } <= perSecond)
    }

    @Test fun patterns() {
        val per = Pattern.entries.associateWith { p ->
            val s = Status.entries.first { it.pattern == p && it.onLeds }
            val out = sends(10_000) { t -> LedFrame(Status.animate(one(20, s.color).colors, t)) }
            check("$p", out, LedTiming.GAP_MS, 3); out.size / 10.0
        }
        println("sends a second: $per")
        assertTrue("$per", per[Pattern.STEADY]!! in 0.4..0.6 && per[Pattern.BLINK]!! <= 2.1)
        // All at once still share one beat.
        val all = sends(10_000) { t -> LedFrame(Status.animate(IntArray(64).also { c -> Status.entries.forEachIndexed { i, s -> c[i] = s.color } }, t)) }
        check("all", all, LedTiming.GAP_MS, 3)
    }

    /** Blinking says one thing: pick this piece up. An empty square never does, and a whole board to put up neither. */
    @Test fun onlyAPieceToPickUpBlinks() {
        assertEquals(setOf(Status.BOT_MOVE, Status.HINT_PIECE, Status.ILLEGAL, Status.SETUP_WRONG, Status.TAKE), Status.entries.filter { it.pattern == Pattern.BLINK }.toSet())
        for (st in Status.entries.filter { it.onLeds }) for (t in 0L..2000 step 50) { val f = one(20, st.color).colors
            assertEquals("$st, empty", st.color, Status.animate(f, t, CharArray(64) { ' ' })[20]); assertEquals("$st, a piece", if (st.pattern == Pattern.BLINK && t % 1000 >= 600) 0 else st.color, Status.animate(f, t, CharArray(64) { 'P' })[20]) }
        val many = IntArray(64) { if (it < 4) Status.ILLEGAL.color else 0 }; for (t in 0L..2000 step 50) assertEquals(4, Status.animate(many, t, CharArray(64) { 'P' }).count { it != 0 })
    }

    @Test fun trail() {
        for ((a, b) in listOf("a1" to "a8", "g1" to "f3", "e2" to "e4")) {
            val tr = Trail(Trail.path(a, b), false, 0)
            val s = sends(1500, quick = true) { t -> LedFrame(IntArray(64).also { c -> if (tr.running(t)) tr.lit(tr.step(t)).forEach { (i, v) -> c[i] = v } }) }
            check("$a$b", s, LedTiming.TRAIL_GAP_MS, 8)
            assertEquals("every step once, then dark", tr.steps + 1, s.size); assertTrue(s.last().second.lit.isEmpty())
        }
    }

    /** The times of the pictures when the pieces change at [at]; the screen offers [f] every 100 ms, the gate is looked at when it asks for it. */
    private fun touches(at: List<Long>, ms: Long = 1900, f: (Long) -> LedFrame): List<Long> {
        val g = LedGate(); val out = mutableListOf<Long>(); g.offer(f(0), -5)
        for (t in 0..ms step 5) {
            if (t in at) g.touched(t)
            if ((if (t % 100 == 0L || t in at) g.offer(f(t), t) else if (g.wait(t) == 0L) g.flush(t) else null) != null) out += t
        }
        return out
    }

    /** A piece that moves makes the same picture go again: at once and 250 ms later, never closer together. All-off counts too. */
    @Test fun aMovedPieceSendsThePictureAgain() {
        for (f in listOf(LedFrame(), one(20, Meaning.GOOD.led))) {
            assertEquals("nobody moves", emptyList<Long>(), touches(emptyList()) { f }); val lift = touches(listOf(500)) { f }; assertEquals("lift", listOf(500L, 750L), lift)
            assertEquals("lift and place", listOf(500L, 750L, 1400L, 1650L), touches(listOf(500, 1400)) { f })
            // A slide from a1 to a8: the board tells of seven changes in a second.
            val slide = touches((0..6).map { 500L + it * 150 }) { f }; println("slide $slide")
            assertTrue("$slide", slide.size <= 6 && slide.first() == 500L && slide.last() in 1650L..1900L && slide.zipWithNext().all { (a, b) -> b - a >= LedTiming.GAP_MS })
        }
        // The picture itself changes after the lift: that one counts as one of the two.
        assertEquals(listOf(500L, 750L), touches(listOf(500)) { t -> if (t < 700) LedFrame() else one(20, Meaning.GOOD.led) })
        // Nothing was ever sent, or another screen has the lights: nothing to repeat.
        LedGate().let { it.touched(5); assertNull(it.wait(5)); assertNull(it.flush(600)) }
    }

    /** A big picture goes again once, a second after the first piece that moved, and not at all when a new one came. */
    @Test fun aBigPictureGoesAgainOnce() {
        val f = LedFrame(IntArray(64) { if (it < 12) 5 else 0 }); val h = LedFrame(IntArray(64) { if (it < 13) 5 else 0 })
        assertEquals(listOf(1500L), touches(listOf(500), 1900) { f })
        assertEquals("three in a row", listOf(1300L), touches(listOf(300, 600, 900), 1900) { f }); assertEquals("a new one", listOf(800L), touches(listOf(500), 1900) { t -> if (t < 800) f else h })
    }

    @Test fun theLastPictureAlwaysArrives() {
        val rnd = kotlin.random.Random(4)
        repeat(200) {
            val g = LedGate(); var shown: LedFrame? = null; var last: LedFrame? = null; var t = 0L
            repeat(rnd.nextInt(1, 30)) { t += rnd.nextInt(0, 200); val f = one(rnd.nextInt(3), rnd.nextInt(1, 3)); last = f; g.offer(f, t, rnd.nextInt(4) == 0)?.let { shown = it } }
            g.wait(t)?.let { w -> if (w <= LedTiming.GAP_MS) g.flush(t + w)?.let { shown = it } }
            assertEquals(last, shown); assertNull(g.flush(t + 1000))
        }
    }

    /** A picture the board lost comes back within two seconds, also when nobody offers it again; never twice in between. */
    @Test fun theSamePictureGoesAgain() {
        val g = LedGate(); val f = one(1, 5)
        assertNull(g.wait(0)); assertEquals(f, g.offer(f, 0))
        assertEquals(2000L, g.wait(0)); assertNull(g.flush(1999)); assertEquals(f, g.flush(2000)); assertNull(g.offer(f, 2100)); assertEquals(f, g.offer(f, 4000))
        // Right after a repeat a change still waits for the gap, then goes.
        val h = one(2, 5)
        assertNull(g.offer(h, 4100)); assertEquals(150L, g.wait(4100)); assertEquals(h, g.flush(4250))
        // Darkness is a picture too.
        val dark = LedFrame(); assertEquals(dark, g.offer(dark, 5000)); assertEquals(dark, g.flush(7000))
    }

    /** Blinks and trails change more often than that: the repeat never comes between, so it cannot restart them. */
    @Test fun noRepeatInsideABlinkOrTrail() {
        val s = sends(20_000) { t -> LedFrame(Status.animate(one(20, Status.BOT_MOVE.color).colors, t)) }
        for ((a, b) in s.zipWithNext()) assertTrue(a.second != b.second)
        // A trail that starts just after a repeat still shows every step.
        for (start in 2000L..2250 step 25) {
            val tr = Trail(Trail.path("a1", "a8"), false, start); val g = LedGate(); val seen = mutableListOf<LedFrame>()
            fun on(t: Long) = t >= start && tr.running(t)
            for (t in 0L..5000 step 5) g.offer(LedFrame(IntArray(64).also { c -> if (on(t)) tr.lit(tr.step(t)).forEach { (i, v) -> c[i] = v } }), t, on(t))?.let { if (it.lit.isNotEmpty()) seen += it }
            assertEquals("start $start", tr.steps, seen.size)
        }
    }

    @Test fun afterAReconnectItGoesAgain() {
        val g = LedGate(); val f = one(1, 5)
        assertEquals(f, g.offer(f, 0)); assertNull(g.offer(f, 1000)); g.forget(); assertEquals(f, g.offer(f, 2000))
    }

    /** The technical log says what went and why, and never grows without end. */
    @Test fun theLogTellsWhatWasSent() {
        val g = LedGate(); val f = LedFrame(IntArray(64).also { it[0] = 5; it[63] = 5 }); g.offer(f, 0); assertEquals("change", g.kind); g.flush(2000); assertEquals("again", g.kind); g.offer(one(3, 1), 2300, quick = true); assertEquals("quick", g.kind)
        LedLog.add(0, f, "change", 3); assertTrue(LedLog.text(), LedLog.text().lineSequence().first().endsWith(" 3ms  2 change a8 h1"))
        LedLog.battery(1) { "41 % not charging no plug, 7600 mV, 31 C" }; LedLog.battery(2) { "9 %, 1 mV" }; LedLog.battery(70_000) { "41 % not charging no plug, 7500 mV, 31 C" }; LedLog.battery(140_000) { "40 % not charging no plug, 7500 mV, 31 C" }
        assertEquals(listOf("battery 40 % not charging no plug, 7500 mV, 31 C", "battery 41 % not charging no plug, 7600 mV, 31 C"), LedLog.text().lines().filter { it.startsWith("battery") })
        repeat(LedLog.MOST + 50) { LedLog.add(it.toLong(), LedFrame(), "change", 0) }; assertEquals(LedLog.MOST, LedLog.text().lines().size)
    }

    /** The same picture again is one line; what happens to the connection stands between the pictures. */
    @Test fun repeatsAreOneLine() {
        val f = one(9, 5); LedLog.add(1000, f, "change", 1, "Game#1"); for (i in 1..30) LedLog.add(1000 + i * 2000L, f, "again", 1, "Game#1"); LedLog.note(70_000, "Game#1 dropped"); LedLog.add(72_000, f, "again", 1, "Game#1")
        val l = LedLog.text().lines().take(4); assertTrue("$l", l[0].endsWith("Game#1 1 again b7") && "x" !in l[0].substringAfter("ms")); assertTrue("$l", l[1].endsWith("-- Game#1 dropped")); assertTrue("$l", " x30 Game#1 1 again b7" in l[2]); assertTrue("$l", l[3].endsWith("Game#1 1 change b7"))
    }

    /** A whole game: what the board really gets. */
    @Test fun aGame() {
        val r = Rules(); val s = Sim(r.apply(Preset.EQUAL, GameSetup(PlayerSetup(), PlayerSetup(PlayerKind.MAIA))), FallbackEngine(kotlin.random.Random(1)), 3, r)
        val g = LedGate(); var n = 0; val at = mutableListOf<Long>()
        s.onStep = { t -> for (k in 0..7) { val x = t + k * 25; g.offer(s.dg.frame(x), x, s.dg.trailing(x))?.let { n++; at += x } } }
        s.run(40)
        val most = at.maxOf { t -> at.count { it in t until t + 1000 } }
        println("game: $n pictures in ${s.time / 1000} s, at most $most in a second")
        assertTrue("$most", most <= 9); assertTrue(n < s.time / 1000 * 3)
    }
}
