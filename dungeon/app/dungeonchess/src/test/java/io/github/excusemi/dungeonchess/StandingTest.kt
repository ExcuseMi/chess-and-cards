package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.ui21.Standing
import org.junit.Assert.assertEquals
import org.junit.Test

/** The words beside the score bar (V062). */
class StandingTest {
    @Test fun sevenSteps() = assertEquals(listOf(-3, -2, -1, 0, 0, 0, 1, 2, 3), listOf(0.05f, 0.25f, 0.35f, 0.45f, 0.5f, 0.55f, 0.65f, 0.75f, 0.9f).map { Standing.step(it) })
    @Test fun noFlicker() { assertEquals(0, Standing.step(0.59f, 0)); assertEquals(1, Standing.step(0.61f, 0)); assertEquals(1, Standing.step(0.57f, 1)); assertEquals(0, Standing.step(0.55f, 1)) }
}
