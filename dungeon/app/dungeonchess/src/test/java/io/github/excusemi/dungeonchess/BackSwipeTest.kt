package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test

class BackSwipeTest {
    private var backs = 0; private val s = BackSwipe(70f, 150f) { backs++ }
    private fun go(x0: Float, y0: Float, x1: Float, y1: Float, may: Boolean = true): Int { backs = 0; s.down(x0, y0, may); for (i in 1..10) s.move(x0 + (x1 - x0) * i / 10, y0 + (y1 - y0) * i / 10); s.up(x1); return backs }

    @Test fun fromTheEdgeToTheRight() { assertEquals(1, go(10f, 500f, 300f, 520f)); assertEquals(1, go(65f, 500f, 230f, 500f)) }
    @Test fun nothingElse() {
        assertEquals("not from the edge", 0, go(174f, 500f, 500f, 500f)); assertEquals("too short", 0, go(10f, 500f, 120f, 500f)); assertEquals("a scroll", 0, go(10f, 500f, 200f, 900f))
        assertEquals("the start page", 0, go(10f, 500f, 300f, 500f, may = false)); assertEquals("a tap", 0, go(40f, 60f, 42f, 61f))
    }
    @Test fun draggedBackItDoesNothing() { backs = 0; s.down(10f, 500f, true); s.move(200f, 500f); s.move(30f, 500f); assertTrue(s.up(30f)); assertEquals(0, backs) }
    /** Android's own swipe does nothing in a chess game with nothing open; the key on the table is the way out (owner, 2027-01-02). */
    @Test fun neverOutOfAGame() {
        val code = java.io.File("src/main/java/io/github/excusemi/dungeonchess/GameActivity.kt").readText()
        assertEquals(1, Regex("Sheets\\(this, swiped = \\{}\\) \\{ leave\\(humanSide\\(\\)\\) }").findAll(code).count()); assertFalse("onBackPressedDispatcher" in code); assertFalse("BackSwipe" in code)
    }

    /** The drawn board never asks for its pieces, and its last game is no choice in the opening book. */
    @Test fun nothingToSetUpOnTheScreen() {
        val code = java.io.File("src/main/java/io/github/excusemi/dungeonchess/SetupActivity.kt").readText()
        assertTrue("if (inGame || board is TouchBoard) return" in code); assertTrue("boardUp && board !is TouchBoard && !ng.freestyle" in code)
    }
}
