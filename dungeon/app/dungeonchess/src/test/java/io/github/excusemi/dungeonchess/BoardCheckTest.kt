package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.BoardCheck.Step
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the window says when "Chessnut board" is tapped. */
class BoardCheckTest {
    private fun step(up: Boolean = false, air: Boolean = true, allowed: Boolean = true, on: Boolean = true, located: Boolean = true, found: Boolean = false, ms: Long = 0) = BoardCheck.step(up, air, allowed, on, located, found, ms)
    @Test fun whatIsInTheWayComesFirst() {
        assertEquals(Step.NOT_ALLOWED, step(allowed = false, on = false, ms = 99_000)); assertEquals(Step.OFF, step(on = false, located = false)); assertEquals(Step.LOCATION, step(located = false, ms = 99_000))
        assertEquals(Step.LOOKING, step()); assertEquals(Step.FOUND, step(found = true)); assertEquals(Step.NONE, step(ms = BoardCheck.PATIENCE_MS)); assertEquals("found, but no answer", Step.NONE, step(found = true, ms = BoardCheck.PATIENCE_MS))
        assertEquals("late is fine", Step.READY, step(up = true, ms = 99_000)); assertEquals("no Bluetooth between", Step.LOOKING, step(air = false, allowed = false, on = false, located = false))
    }
}
