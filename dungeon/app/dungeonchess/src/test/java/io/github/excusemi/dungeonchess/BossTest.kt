package io.github.excusemi.dungeonchess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every level has its boss, with a picture and a face for every mood. */
class BossTest {
    private val res = File("src/main/res/drawable-nodpi")
    private fun there(n: String) = File(res, "$n.webp").exists()

    @Test fun oneForEveryLevel() {
        assertTrue(MaiaLevel.STEPS.containsAll(Boss.ALL.map { it.level }))
        assertEquals("goat", Boss.of(1100).id); assertEquals("rat", Boss.of(400).id); assertEquals("dragon", Boss.of(3000).id)
    }

    @Test fun pictures() {
        for (b in Boss.KNOWN) {
            val t = io.github.excusemi.dungeonchess.fx.table.Boss.of(b.id)
            assertEquals(b.id, t.id)
            assertTrue(b.id, there(t.picture) && there(b.medal) && (b.pair || there("boss_${b.id}_cut")))
            assertEquals(b.both, t.halves.map { it.id })
            for (h in t.halves) { for (m in io.github.excusemi.dungeonchess.fx.table.Half.MOODS) assertTrue("${h.id} $m", there("boss_${b.id}_${h.id}_$m")) }
            if (b.pair) { for (m in listOf("curious", "think", "sly", "happy", "laugh", "shock", "worried", "sad", "respect", "sleepy", "angry", "")) assertTrue(m, t.face(m) in io.github.excusemi.dungeonchess.fx.table.Half.MOODS); assertEquals("offended, never sad", "away", t.face("sad")); assertTrue(t.halves[0].period != t.halves[1].period); continue }
            for (m in listOf("curious", "think", "sly", "happy", "laugh", "shock", "worried", "sad", "respect", "sleepy", "angry")) t.face(m)?.let { assertTrue(it, there(it)) }
        }
        val bull = io.github.excusemi.dungeonchess.fx.table.Boss.of("bull")
        assertEquals(null, bull.face("shock")); assertEquals("boss_bull_happy", bull.face("respect")); assertEquals(null, bull.face("sleepy"))
        assertEquals("rat", io.github.excusemi.dungeonchess.fx.table.Boss.of("nobody knows").id)
    }

    /** He goes up and comes back without a jump; the hands and the table stay, no line of him passes another. */
    @Test fun breathing() {
        val B = io.github.excusemi.dungeonchess.fx.table.Breath
        for (b in Boss.KNOWN) for (asleep in listOf(false, true)) { val p = B.period(b.id, asleep); assertTrue(p in 3000..7000)
            assertEquals(0f, B.at(p * 9, p), 1e-4f); assertEquals(1f, (0 until p step 10).maxOf { B.at(it, p) }, 0.01f)
            for (t in 0..2 * p step 45) assertTrue("${b.id} jumps", kotlin.math.abs(B.at(t + 45, p) - B.at(t, p)) * B.CHEST < 0.4f) }
        for (y in 930..1920 step 10) { assertEquals(0f, B.up(y.toFloat()), 0f); assertEquals(0f, B.out(700f, y.toFloat(), 360f), 0f) }
        assertEquals(B.CHEST, B.up(690f), 0.2f); assertEquals(B.HEAD, B.up(400f), 0.01f)
        for (y in 0..1000) assertTrue(y + 1 - B.up(y + 1f) > y - B.up(y.toFloat()))
    }
}
