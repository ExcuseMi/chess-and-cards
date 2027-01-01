package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.fire.SparkField
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot
import kotlin.random.Random

class SparksTest {
    private fun field() = SparkField(Random(3))
    @Test fun theyGoOutByThemselves() { val f = field(); f.strike(300f, 900f, 61f to 800f); assertTrue(f.alive); f.let(); repeat(80) { f.step(0.033f) }; assertFalse(f.alive) }
    @Test fun neverTooMany() { val f = field(); f.strike(0f, 0f, null); for (i in 1..500) f.drag(if (i % 2 == 0) 0f else 700f, i * 3f); assertTrue(f.sparks.size <= SparkField.MOST) }
    @Test fun theTorchAnswers() { val f = field(); f.strike(500f, 1300f, 61f to 800f); val far = f.sparks.filter { it.drawn }; assertEquals(8, far.size)
        repeat(30) { f.step(0.033f) }; assertTrue(far.all { !it.drawn || hypot(it.x - 500f, it.y - 1300f) < 150f }) }
    @Test fun aKeyGivesNone() { val f = field(); f.drag(100f, 100f); assertFalse(f.alive) }
}
