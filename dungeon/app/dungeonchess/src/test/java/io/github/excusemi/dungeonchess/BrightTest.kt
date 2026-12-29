package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.LedFrame
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The brightness of the board, up to 100 %. */
class BrightTest {
    private val all = LedFrame(IntArray(64).also { a -> Meaning.entries.forEachIndexed { i, m -> a[i] = m.led } })

    @Test fun fullIsTheColourItself() { assertEquals(all, Bright.of(all, 1.0)); assertEquals(all, Bright.of(all, 1f.toDouble())); assertEquals(0xFFFFFF, Bright.of(all, 1.0)[Meaning.YOURS.ordinal]) }

    /** What 0.9 sent, for every choice it had. */
    @Test fun theOldChoicesStayAsTheyWere() {
        for (n in 2..10) { val k = (n * 5 / 100f).toDouble(); for (m in Meaning.entries) { val old = listOf(16, 8, 0).map { ((m.led shr it and 255) * k).toInt() }; val now = Bright.of(all, k)[m.ordinal].let { c -> listOf(16, 8, 0).map { c shr it and 255 } }; assertTrue("$n $m $old $now", old.zip(now).all { (a, b) -> b - a in 0..1 }) } }
        assertEquals(0.35f, Bright.DEFAULT)
    }

    @Test fun everyMeaningStaysItself() { for (p in (10..100 step 5)) for (m in Meaning.entries) for (n in 0..4) assertEquals("$p % $m", m, Meaning.of(Bright.of(LedFrame(IntArray(64) { m.nuance(n) }), p / 100.0)[0])) }

    /** 1 to 10; what somebody had is shown as the nearest one. */
    @Test fun tenSteps() {
        for (n in 1..Bright.STEPS) assertEquals(n, Bright.step(Bright.light(n)))
        assertEquals(1f, Bright.light(10)); assertEquals(0.1f, Bright.light(1))
        for ((b, n) in listOf(0.2f to 2, 0.3f to 3, Bright.DEFAULT to 4, 0.4f to 4, 0.45f to 5, 0.5f to 5, 0.75f to 8, 1f to 10, 0.1f to 1, 0.05f to 1, 0f to 1)) assertEquals("$b", n, Bright.step(b))
    }

    /** A finger that goes from one end to the other in a second and a half is a handful of pictures. */
    @Test fun aMovingFingerSendsFewPictures() {
        val g = LedGate(); var n = 0; val at = ArrayList<Long>(); g.offer(Bright.of(all, 0.1), 0)
        for (t in 5000L..8000L step 16) { val k = 1 + ((t - 5000) * 9 / 1500).toInt().coerceAtMost(9); g.offer(Bright.of(all, Bright.light(k).toDouble()), t)?.let { n++; at += t } }
        assertTrue("$n", n in 4..8); assertTrue(at.zipWithNext().all { (a, b) -> b - a >= LedTiming.GAP_MS })
    }

    /** As [Device] keeps it with the player: a number in his file, read again after a restart. */
    @Test fun savedAndBack() { for (p in listOf(10, 20, 30, 35, 40, 50, 75, 100)) { val b = JSONObject(JSONObject().put("bright", (p / 100f).toDouble()).toString()).optDouble("bright", Bright.DEFAULT.toDouble()).toFloat(); assertEquals(p / 100f, b); if (p == 100) assertEquals(all, Bright.of(all, b.toDouble())) } }
}
