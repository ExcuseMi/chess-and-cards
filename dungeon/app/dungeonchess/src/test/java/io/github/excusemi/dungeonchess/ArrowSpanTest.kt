package io.github.excusemi.dungeonchess

import org.junit.Assert.*
import org.junit.Test

/** An arrow stays beside the pieces (owner, 2027-01-01: "see how they're connecting to the pieces"). */
class ArrowSpanTest {
    @Test fun besideThePieces() {
        for (all in listOf(1f, 1.414f, 2f, 2.236f, 7f, 9.9f)) for (from in listOf(null, 0.2f, 0.3f, 0.42f)) for (to in listOf(null, 0.3f, 0.4f)) {
            val (a, b) = ArrowSpan.of(all, if (all == 1.414f || all == 9.9f) 0.707f else 1f, from, to); val s = "$all $from $to: $a $b"
            assertTrue(s, b > a); assertTrue(s, a >= (from ?: 0f)); assertTrue(s, b <= all - (to ?: 0f))
        }
    }
    @Test fun theOwnersPawn() { val (a, b) = ArrowSpan.of(2f, 1f, 0.2f, null); assertEquals("outside its square", 0.5f, a, 0.001f); assertEquals("the middle of the empty one", 2f, b, 0.001f) }
}
