package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.table.Deal
import org.junit.Assert.*
import org.junit.Test

/** The way of a card from the deck to the hand. */
class DealTest {
    @Test fun startsInTheDeckAndEndsInTheHand() {
        assertEquals(0f, Deal.way(0f), 0f); assertEquals(0f, Deal.way(0.1f), 0f); assertEquals(1f, Deal.way(1f), 1e-4f)
        assertEquals(0f, Deal.arc(1f), 1e-3f); assertEquals(0f, Deal.turned(0.3f), 0f); assertEquals(1f, Deal.turned(0.8f), 0f)
        assertEquals(1f, Deal.lean(0f), 0f); assertEquals(0f, Deal.lean(1f), 0f)
        var was = -1f; for (i in 0..100) { val w = Deal.way(i / 100f); assertTrue(w >= was); was = w }
    }
    @Test fun youAndMaiaInTurn() {
        val yours = (0..2).map { Deal.start(it, 0, 2) }; val hers = (0..2).map { Deal.start(it, 1, 2) }
        assertEquals(listOf(0.8f, 1.05f, 1.3f, 1.55f, 1.8f, 2.05f), (yours + hers).sorted().map { Math.round(it * 100) / 100f })
        assertEquals(listOf(0.8f, 1.05f, 1.3f), (0..2).map { Math.round(Deal.start(it, 0, 1) * 100) / 100f })
    }
}
