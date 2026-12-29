package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.table.LyingItems
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test

/** A card on the table that does something shakes; one that is used up with it leaves after that. */
class ShakeTest {
    private fun lying(c: CardType, left: Int? = null) = DungeonGame.Lying(PieceColor.WHITE, c, left)
    @Test fun usedUpAfterTheShake() {
        val r = LyingItems(); r.set(listOf(lying(CardType.MARCHING_ORDERS, 1)), 0); r.items[0].s = LyingItems.S.LIE
        // The game takes it away and says what it did in either order.
        r.set(emptyList(), 100); val i = r.work(CardType.MARCHING_ORDERS, 1, 110)!!; assertTrue(i.due && i.leaves); assertEquals(LyingItems.S.LIE, i.s)
        i.due = false; i.workAt = 120; r.set(emptyList(), 200); assertEquals(LyingItems.S.LIE, i.s)
        r.worked(i, 1000); assertEquals(LyingItems.S.OUT, i.s); assertFalse(r.tidy(1500)); assertTrue(r.tidy(1000 + LyingItems.GONE_MS)); assertTrue(r.items.isEmpty())
    }
    @Test fun oneThatStaysLiesStillAgain() {
        val r = LyingItems(); r.set(listOf(lying(CardType.SHIELD, 3)), 0); val i = r.work(CardType.SHIELD, 0, 10)!!; i.due = false; i.workAt = 10
        r.set(listOf(lying(CardType.SHIELD, 2)), 300); r.worked(i, 700); assertTrue(i.lies); assertFalse(i.works); assertFalse(r.tidy(60_000)); assertEquals(2, i.l.left)
    }
    @Test fun neverLongerThanTheLimit() {
        val r = LyingItems(); r.set(listOf(lying(CardType.TREASURE_CHEST)), 0); r.work(CardType.TREASURE_CHEST, 2, 0); r.set(emptyList(), 10)
        assertTrue("drawn or not", r.tidy(10 + LyingItems.GONE_MS)); assertNull(r.work(CardType.AMBUSH, 0, 0))
    }
}
