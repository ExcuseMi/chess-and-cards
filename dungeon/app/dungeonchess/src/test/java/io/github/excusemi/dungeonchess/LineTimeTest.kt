package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.DungeonMasterView.Companion.stays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What an opponent says goes away by itself (owner, 12-29), but not before it is read. */
class LineTimeTest {
    @Test fun shortAndLong() {
        assertEquals(3000L, stays("Hm.")); assertEquals(8000L, stays("x".repeat(300)))
        val calm = "A calm sentence of about sixty letters, as they often say it."
        assertTrue(stays(calm) in 5000L..6500L)
    }
}
